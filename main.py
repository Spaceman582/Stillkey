import base64
import ctypes
import gc
import os
import secrets
import sys
import time
import threading
from pathlib import Path

import modernqt
from PySide6.QtCore import (QAbstractNativeEventFilter, QEvent, QLockFile, QMimeData,
                            QObject, Property, QSettings, QTimer, QUrl, Signal, Slot)
from PySide6.QtGui import QGuiApplication, QIcon
from PySide6.QtQml import QQmlApplicationEngine
from PySide6.QtQuick import QQuickWindow

import siteicons
import transfer
from profiles import Profiles
from usbkey import BINDING, UsbKey
from vault import Problem, Vault, generate, parse_csv, read, values, write

ROOT = Path(__file__).resolve().parent
CLIP_TAG = "application/x-stillkey-copy"


class Monitor(QAbstractNativeEventFilter):
    def __init__(self, bridge):
        super().__init__()
        self.bridge = bridge

    def nativeEventFilter(self, kind, message):
        if sys.platform == "win32" and bytes(kind) == b"windows_generic_MSG":
            from ctypes.wintypes import MSG
            m = MSG.from_address(int(message))
            if m.message == 0x02B1 and m.wParam in (2, 4, 7):
                self.bridge.session_locked = True
                self.bridge.lock()
            elif m.message == 0x02B1 and m.wParam in (1, 3, 8):
                self.bridge.usb.block()
                self.bridge.session_locked = False
            elif m.message == 0x218 and m.wParam == 4:
                self.bridge.lock()
        return False


class Bridge(QObject):
    iconReady = Signal(int, str, str, object)
    iconBusyChanged = Signal()
    changed = Signal()
    themeChanged = Signal()
    notice = Signal(str, bool)
    reset = Signal()
    expired = Signal()
    inactive = Signal()

    def __init__(self, home):
        super().__init__()
        self.profiles = Profiles(home)
        self.usb = UsbKey(self.profiles.root)
        self.window = None
        self.session_locked = False
        self.creating_extra = False
        self.settings = QSettings(str(self.profiles.root / "appearance.ini"), QSettings.IniFormat)
        last = self.settings.value("vault", "")
        selected = last if last in self.profiles.names else self.profiles.selected
        self.v = self.profiles.select(selected) if self.profiles.names else Vault(home)
        if (self.v.home / BINDING).exists():
            self.usb.block()
        self._theme = self.settings.value("theme", "dark")
        if self._theme not in ("light", "dark", "system"):
            self._theme = "dark"
        self.batch = []
        self.icon_request = 0
        self.fetching = False
        self.iconReady.connect(self.finish_icon)
        self.tag = None
        self.last = time.monotonic()
        self.clip_until = self.qr_until = self.clip_sequence = 0
        self.clock = QTimer(self)
        self.clock.timeout.connect(self.tick)
        self.clock.start(500)

    @Property(str, notify=themeChanged)
    def themeMode(self):
        return self._theme

    @themeMode.setter
    def themeMode(self, mode):
        if mode not in ("light", "dark", "system") or mode == self._theme:
            return
        self._theme = mode
        self.themeChanged.emit()
        self.settings.setValue("theme", mode)
        self.settings.sync()
        if self.settings.status() != QSettings.NoError:
            self.notice.emit("Theme applied for this session. Could not save your preference.", True)

    def eventFilter(self, obj, event):
        if event.type() in (QEvent.KeyPress, QEvent.MouseButtonPress, QEvent.Wheel, QEvent.TouchBegin):
            if time.monotonic() - self.last >= 180 and self.opened:
                self.lock()
            self.last = time.monotonic()
        elif event.type() == QEvent.ApplicationDeactivate:
            self.inactive.emit()
        return False

    def tick(self):
        now = time.monotonic()
        if self.tag and now >= self.clip_until:
            self.clear_clip()
        if self.qr_until and now >= self.qr_until:
            self.qr_until = 0
            self.expired.emit()
        if now - self.last >= 180 and self.opened:
            self.lock()
            return
        allow = (not self.session_locked and not self.creating_extra and self.window is not None
                 and self.window.isVisible() and self.window.visibility() != QQuickWindow.Minimized)
        event = self.usb.poll(self.v, allow)
        if event == "removed":
            self.lock()
            self.notice.emit("Physical key disconnected. Vault locked.", False)
        elif event == "opened":
            self.last = now
            self.changed.emit()
            self.notice.emit("Unlocked with your physical key.", False)

    @Property(bool, notify=changed)
    def opened(self):
        return self.v.db is not None

    @Property(bool, notify=changed)
    def exists(self):
        return self.v.path.exists()

    @Property(str, notify=changed)
    def location(self):
        return str(self.v.path)

    @Property("QStringList", notify=changed)
    def vaultNames(self):
        return list(self.profiles.names.values())

    @Property(int, notify=changed)
    def vaultIndex(self):
        return list(self.profiles.names).index(self.profiles.selected) if self.profiles.names else -1

    @Property(str, notify=changed)
    def vaultName(self):
        return self.profiles.names.get(self.profiles.selected, "Main vault")

    @Property(bool, notify=changed)
    def paired(self):
        return (self.v.home / BINDING).is_file()

    @Property(bool, notify=changed)
    def addingVault(self):
        return self.creating_extra

    def remember(self):
        self.settings.setValue("vault", self.profiles.selected)
        self.settings.sync()

    @Property("QVariantList", notify=changed)
    def rows(self):
        icons = siteicons.icons(self.v.db)
        items = [dict(uid=uid, title=e.title or "Untitled", user=e.username or "", url=e.url or "",
                      site=(name := siteicons.host(e.url or "")), icon=icons.get(name, ""))
                 for uid, e in self.v.entries.items()]
        return sorted(items, key=lambda x: (x["title"].casefold(), x["user"].casefold()))

    @Property(bool, notify=iconBusyChanged)
    def iconBusy(self):
        return self.fetching

    def fetch_icon(self, uid, name):
        self.icon_request += 1
        token = self.icon_request
        self.fetching = True
        self.iconBusyChanged.emit()

        def worker():
            try:
                data = siteicons.download(name)
            except Exception:
                data = None
            self.iconReady.emit(token, uid, name, data)
        threading.Thread(target=worker, daemon=True).start()

    @Slot(int, str, str, object)
    def finish_icon(self, token, uid, name, data):
        if token != self.icon_request:
            return
        self.fetching = False
        self.iconBusyChanged.emit()
        item = self.v.entries.get(uid)
        if item is None or siteicons.host(item.url or "") != name:
            return
        if not data:
            self.notice.emit("No supported icon found. Existing icon kept.", True)
            return
        try:
            self.v.change(lambda db: siteicons.cache(db, name, data))
        except Exception:
            self.notice.emit("Could not save icon. Check the vault file.", True)
            return
        self.changed.emit()
        self.notice.emit("Icon saved in the encrypted vault.", False)

    @Slot()
    def lock(self):
        self.icon_request += 1
        self.fetching = False
        self.iconBusyChanged.emit()
        self.usb.block()
        self.creating_extra = False
        self.clear_clip()
        self.batch = []
        self.qr_until = 0
        self.v.close()
        self.reset.emit()
        self.changed.emit()
        gc.collect()

    def clear_clip(self):
        if self.tag:
            clip = QGuiApplication.clipboard()
            mime = clip.mimeData()
            own_sequence = (self.clip_sequence and sys.platform == "win32" and
                            self.clip_sequence == ctypes.windll.user32.GetClipboardSequenceNumber())
            if own_sequence or (mime and bytes(mime.data(CLIP_TAG)) == self.tag):
                clip.clear()
            self.tag = None
            self.clip_sequence = 0

    def copy(self, value):
        mime = QMimeData()
        mime.setText(value)
        self.tag = secrets.token_bytes(16)
        mime.setData(CLIP_TAG, self.tag)
        for key in ("CanIncludeInClipboardHistory", "CanUploadToCloudClipboard",
                    "ExcludeClipboardContentFromMonitorProcessing"):
            mime.setData('application/x-qt-windows-mime;value="' + key + '"', bytes(4))
        QGuiApplication.clipboard().setMimeData(mime)
        if sys.platform == "win32" and QGuiApplication.platformName() == "windows":
            self.clip_sequence = ctypes.windll.user32.GetClipboardSequenceNumber()
        self.clip_until = time.monotonic() + 20
        self.notice.emit("Copied. Stillkey clears its copy after 20 seconds.", False)

    @Slot(int, result=str)
    def randomPassword(self, length):
        return generate(length) if self.opened else ""

    @Slot(str, str, result=str)
    def field(self, uid, name):
        if uid not in self.v.entries or name not in ("password", "notes"):
            return ""
        return getattr(self.v.entries[uid], name) or ""

    @Slot(str, "QVariantMap", result="QVariantMap")
    def run(self, action, arg):
        try:
            return self.execute(action, arg)
        except Problem as exc:
            self.notice.emit(str(exc), True)
        except OSError:
            self.notice.emit("File unavailable. Check access, free space and the selected folder.", True)
        except Exception:
            self.notice.emit("Operation failed. Check the file and reopen your vault.", True)
        return {}

    def execute(self, action, arg):
        v = self.v
        uid = arg.get("uid", "")
        result = dict(ok=True)
        if action == "chooseVault" and not self.opened and not self.creating_extra:
            index = arg["index"]
            if not isinstance(index, int) or not 0 <= index < len(self.profiles.names):
                return {}
            self.v = self.profiles.select(list(self.profiles.names)[index])
            self.usb.block()
            self.remember()
            self.reset.emit()
        elif action == "newVault" and not self.opened and self.profiles.names:
            self.usb.block()
            self.creating_extra = not self.creating_extra
            self.reset.emit()
        elif action == "create" and self.creating_extra and not self.opened:
            self.v = self.profiles.create(arg["name"], arg["password"], arg["repeat"])
            self.remember()
            self.creating_extra = False
            self.last = time.monotonic()
        elif action in ("create", "unlock", "restore"):
            if self.opened:
                return {}
            if self.creating_extra or (action != "unlock" and self.profiles.names):
                raise Problem("Use Create new vault to keep your existing vaults.")
            restore = local(arg) if action == "restore" else None
            v.open(arg["password"], arg["repeat"] if action == "create" else None, restore)
            if action != "unlock":
                self.profiles.names["main"] = "Main vault"
            self.last = time.monotonic()
        elif not self.opened:
            return {}
        elif action == "scanUsb":
            return dict(ok=True, drives=self.usb.scan())
        elif action == "pairUsb":
            if not self.window or self.paired or self.session_locked:
                return {}
            self.usb.enroll(v, arg["choice"], arg["password"], arg.get("confirmed") is True,
                            int(self.window.winId()))
            self.last = time.monotonic()
            self.notice.emit("Physical key ready. Removing it will lock this vault.", False)
        elif action == "revokeUsb":
            self.usb.revoke(v)
            self.notice.emit("Physical key removed. Your master password still works.", False)
        elif action == "save":
            result["uid"] = v.put(uid, (arg["title"].strip(), arg["user"], arg["password"],
                                       arg["url"], arg["notes"]))
            self.notice.emit("Login saved.", False)
        elif action in ("fetchIcon", "removeIcon"):
            name = siteicons.host(v.entries[uid].url or "")
            if not name or self.fetching or arg.get("site") != name:
                return {}
            if action == "fetchIcon":
                self.fetch_icon(uid, name)
                return result
            v.change(lambda db: siteicons.cache(db, name))
        elif action == "delete":
            v.remove(uid)
            self.notice.emit("Moved to the KDBX recycle bin.", False)
        elif action == "preview":
            self.batch = []
            self.batch, dup, skipped = parse_csv(read(local(arg), 8 * 1024**2),
                                                  (values(e) for e in v.entries.values()))
            return dict(ok=True, count=len(self.batch), duplicate=dup, skipped=skipped)
        elif action == "import" and self.batch:
            v.import_batch(self.batch)
            self.notice.emit(f"Imported {len(self.batch)} logins. Remove the unencrypted CSV.", False)
            self.batch = []
        elif action == "discard":
            self.batch = []
            return result
        elif action == "copy":
            item = v.entries[uid]
            self.copy(item.password if arg["password"] else item.username)
            return result
        elif action == "share":
            payload, code = transfer.seal(v.entries[uid])
            image = base64.b64encode(transfer.png(payload)).decode()
            self.qr_until = time.monotonic() + 120
            return dict(ok=True, image="data:image/png;base64," + image, code=code)
        elif action == "sync":
            outcome = v.sync(local(arg), arg["password"], self.usb.prepare_sync)
            self.notice.emit(outcome, False)
        elif action == "backup":
            path = local(arg)
            if path.suffix.casefold() != ".kdbx" or path.exists():
                raise Problem("Choose a new .kdbx filename. Existing backups are never overwritten.")
            write(path, v.raw)
            self.notice.emit("Encrypted backup saved.", False)
        elif action == "rekey":
            retired = v.rekey(arg["current"], arg["password"], arg["repeat"])
            was_paired = self.paired
            if was_paired:
                try:
                    self.usb.revoke(v)
                except OSError:
                    self.lock()
                    self.notice.emit("Password changed. Old USB key invalid. Remove its pairing in settings.", True)
                    return result
            self.lock()
            if retired:
                self.notice.emit("Password changed. " + ("USB key revoked. " if was_paired else "") +
                                 "Update your external backups.", False)
            else:
                self.notice.emit("Password changed. Remove previous.kdbx manually. It still uses the old password.", True)
            return result
        else:
            return {}
        self.changed.emit()
        return result


def local(arg):
    url = QUrl(arg["path"])
    if not url.isLocalFile() or url.host() or not url.toLocalFile():
        raise Problem("Choose a local file or folder.")
    return Path(url.toLocalFile())


def animations_enabled():
    if sys.platform != "win32":
        return True
    enabled = ctypes.c_int()
    # SPI_GETCLIENTAREAANIMATION reads the Windows visual effects preference.
    ok = ctypes.windll.user32.SystemParametersInfoW(0x1042, 0, ctypes.byref(enabled), 0)
    return not ok or bool(enabled.value)


def setup(app, home):
    bridge = Bridge(home)
    engine = QQmlApplicationEngine()
    modernqt.register(engine)
    engine.rootContext().setContextProperty("systemMotion", animations_enabled())
    engine.rootContext().setContextProperty("store", bridge)
    engine.load(QUrl.fromLocalFile(str(ROOT / "Main.qml")))
    if not engine.rootObjects() or not isinstance(engine.rootObjects()[0], QQuickWindow):
        raise RuntimeError("Cannot load Stillkey")
    bridge.window = engine.rootObjects()[0]
    app.installEventFilter(bridge)
    app.aboutToQuit.connect(bridge.lock)
    return engine, bridge


def alert(text):
    if sys.platform == "win32":
        ctypes.windll.user32.MessageBoxW(None, text, "Stillkey", 0x30)


def main():
    for key in ("MODERNQT_QML_PATH", "QML_IMPORT_PATH", "QML2_IMPORT_PATH", "QT_QUICK_CONTROLS_CONF"):
        os.environ.pop(key, None)
    app = QGuiApplication([sys.argv[0]])
    app.setApplicationName("Stillkey")
    app.setWindowIcon(QIcon(str(ROOT / "Stillkey.ico")))
    home = Path(os.environ["LOCALAPPDATA"]) / "Stillkey" if sys.platform == "win32" else Path.home() / ".stillkey"
    home.mkdir(mode=0o700, parents=True, exist_ok=True)
    guard = QLockFile(str(home / "app.lock"))
    guard.setStaleLockTime(0)
    if not guard.tryLock(0):
        alert("Stillkey is already running or its data folder is unavailable.")
        return 1
    engine, bridge = setup(app, home)
    listener = Monitor(bridge)
    if sys.platform == "win32" and app.platformName() == "windows":
        window = engine.rootObjects()[0]
        hwnd = ctypes.c_void_p(int(window.winId()))

        def style_caption():
            # DWMWA_USE_IMMERSIVE_DARK_MODE is ignored on older Windows versions.
            dark = ctypes.c_int(window.property("dark"))
            ctypes.windll.dwmapi.DwmSetWindowAttribute(hwnd, 20, ctypes.byref(dark), ctypes.sizeof(dark))

        window.darkChanged.connect(style_caption)
        style_caption()
        ctypes.windll.wtsapi32.WTSRegisterSessionNotification(hwnd, 0)
        ctypes.windll.user32.SetWindowDisplayAffinity(hwnd, 0x11)
        app.installNativeEventFilter(listener)
    status = app.exec()
    app.removeEventFilter(bridge)
    del engine
    return status


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception:
        alert("Stillkey could not start. Check the application files and local data folder.")
        raise
