"""Exercise the actual QML forms using a disposable profile and fake credentials."""
import os
import tempfile
import time
from pathlib import Path
from unittest.mock import patch

os.environ["QT_QPA_PLATFORM"] = "offscreen"
os.environ["QT_QUICK_BACKEND"] = "software"
from PySide6.QtCore import QObject, QPoint, Qt, QUrl
from PySide6.QtGui import QGuiApplication
from PySide6.QtTest import QTest
from main import setup
from usbkey import Drive
from dataclasses import replace

from PySide6.QtGui import QFontDatabase
app = QGuiApplication([])
for font in ("segoeui", "seguisb", "segoeuib", "consola"):
    QFontDatabase.addApplicationFont("C:/Windows/Fonts/" + font + ".ttf")
folder = tempfile.TemporaryDirectory()
home = Path(folder.name)
with patch("main.animations_enabled", return_value=True):
    engine, bridge = setup(app, home)
window = engine.rootObjects()[0]
window.resize(1080,740)
dest = Path("build/visual")
dest.mkdir(parents=True, exist_ok=True)


def snap(label):
    QTest.qWait(260)
    assert window.grabWindow().save(str(dest / (label + ".png")))


def find(name):
    def lookup(item):
        if item.objectName() == name:
            return item
        for child in item.childItems():
            match = lookup(child)
            if match:
                return match
    found = lookup(window.contentItem())
    assert found, name
    return found


def click(name):
    target = find(name)
    point = target.mapToScene(target.boundingRect().center())
    QTest.mouseClick(window, Qt.LeftButton, Qt.NoModifier, point.toPoint())
    QTest.qWait(220)


def fill(name, text):
    find(name).setProperty("text", text)
    QTest.qWait(60)


def check_intro():
    dial = find("lockDial")
    QTest.qWait(120)
    assert 0 < dial.property("elapsed") < dial.property("duration")
    assert dial.property("turn") < 0
    QTest.keyClick(window, Qt.Key_X)
    assert find("master").property("length") == 1
    QTest.keyClick(window, Qt.Key_Backspace)
    assert find("master").property("length") == 0
    deadline = time.monotonic() + 3
    for label, target in (("entrance", 210), ("turn", 670), ("latch", 1090)):
        while dial.property("elapsed") < target:
            assert time.monotonic() < deadline, "Title animation stalled"
            QTest.qWait(8)
        assert window.grabWindow().save(str(dest / (label + ".png")))
        if label == "turn":
            assert dial.property("turn") > 25 and dial.property("lift") == 1
        if label == "latch":
            assert 0 < dial.property("pulse") < 1 and dial.property("lift") == 0
    QTest.qWait(380)
    assert dial.property("elapsed") == dial.property("duration")
    assert dial.property("turn") == 0


check_intro()
snap("create")
assert window.property("dark") and bridge.themeMode == "dark"
assert hasattr(window, "darkChanged")
window.resize(840,610)
fill("master", "sample")
click("theme-light")
assert not window.property("dark") and bridge.themeMode == "light"
assert find("master").property("text") == "sample"
snap("light-create")
click("theme-system")
assert bridge.themeMode == "system"
click("theme-dark")
assert window.property("dark")
window.resize(1080,740)
p = "Six words are better when randomly selected!"
fill("master", p)
fill("confirm", p)
click("submit")
assert bridge.opened
snap("empty")
click("add")
fill("title", "Personal email")
fill("user", "emma@example.com")
fill("secret", "temporary-secret")
snap("editor")
click("save")
assert len(bridge.rows) == 1
ident = bridge.rows[0]["uid"]
csv = home / "example.csv"
csv.write_text("name,url,username,password\n" + "".join(
    f"{name},https://example.com,emma@example.com,test-{i}\n" for i, name in enumerate(
        ["Figma", "Cloud storage", "GitLab", "Design studio", "Home server", "Travel", "Steam", "Calendar"])))
preview = bridge.run("preview", {"path":QUrl.fromLocalFile(str(csv)).toString()})
assert preview["count"] == 8
window.setProperty("preview", preview)
window.setProperty("page", "import")
snap("review")
assert bridge.run("import", {})["ok"]
window.setProperty("page", "view")
example = next(r for r in bridge.rows if r["site"] == "example.com")
window.setProperty("uid", example["uid"])
QTest.qWait(220)
from PySide6.QtCore import QBuffer, QIODevice
from PySide6.QtGui import QImage
sample = QImage(32, 32, QImage.Format_RGBA8888)
sample.fill(Qt.green)
buf = QBuffer()
buf.open(QIODevice.WriteOnly)
assert sample.save(buf, "PNG")
with patch("siteicons.download", return_value=bytes(buf.data())) as download:
    click("getIcon")
    click("downloadIcon")
    for _ in range(50):
        if not bridge.iconBusy:
            break
        QTest.qWait(50)
    download.assert_called_once_with("example.com")
    assert sum(bool(row["icon"]) for row in bridge.rows) == 8
snap("icon")
assert bridge.run("removeIcon", {"uid": example["uid"], "site": example["site"]})["ok"]
assert all(not row["icon"] for row in bridge.rows)
window.setProperty("uid", ident)
snap("detail")
before_theme = bridge.v.path.read_bytes()
click("settings")
click("theme-light")
assert not window.property("dark")
snap("light-settings")
window.setProperty("page", "view")
snap("light-detail")
click("settings")
click("theme-dark")
assert window.property("dark") and bridge.v.path.read_bytes() == before_theme
for page in ("settings", "sync", "delete", "edit", "share"):
    if page == "share":
        payload = bridge.run("share", {"uid": ident})
        assert payload["ok"]
        window.setProperty("share", payload)
    window.setProperty("page", page)
    snap(page)
window.resize(840,610)
snap("small")
bridge.qr_until = 1
bridge.tick()
assert window.property("page") == "view"
bridge.run("copy",{"uid":ident,"password":True})
assert app.clipboard().text() == "temporary-secret"
bridge.clip_until = 1
bridge.tick()
assert not app.clipboard().text()
bridge.run("copy",{"uid":ident,"password":True})
app.clipboard().setText("another app")
bridge.last = 0
bridge.tick()
assert not bridge.opened and not bridge.rows and not bridge.batch
assert app.clipboard().text() == "another app"
snap("locked")
assert find("lockDial").property("turn") < 0
fill("master", p)
click("submit")
assert len(bridge.rows) == 9
QTest.keyClick(window, Qt.Key_L, Qt.ControlModifier)
assert not bridge.opened
QTest.qWait(120)
click("theme-light")
assert (home / "appearance.ini").read_text().splitlines() == ["[General]", "theme=light"]
old = (home / "vault.kdbx").read_bytes()
click("newVault")
assert bridge.addingVault and not bridge.opened
snap("extra")
fill("newName", "Travel")
fill("master", "A different temporary passphrase!")
fill("confirm", "A different temporary passphrase!")
click("submit")
assert bridge.opened and not bridge.rows and bridge.vaultName == "Travel"
assert (home / "vault.kdbx").read_bytes() == old
bridge.lock()
QTest.qWait(150)
assert find("vaultSelector").property("currentIndex") == 1
find("vaultSelector").forceActiveFocus()
QTest.keyClick(window, Qt.Key_Up)
QTest.qWait(180)
assert bridge.vaultName == "Main vault" and not bridge.opened
fill("master", p)
click("submit")
assert len(bridge.rows) == 9
window.resize(1080,740)
QTest.qWait(150)
click("settings")
snap("usb-settings")
drive = Drive("X", home / "fake-device", b"test-device", 111, "TEST", 16 * 2**30)
drive.root.mkdir()
present = {"X"}
def fake_format(*_):
    global drive
    drive = replace(drive, serial=222)
with patch("usbkey.removable_letters", side_effect=lambda: present.copy()), \
        patch("usbkey.inspect_drive", side_effect=lambda *_: drive), \
        patch("usbkey.format_dialog", side_effect=fake_format) as dialog:
    click("physical")
    assert not find("formatKey").isEnabled()
    find("drives").forceActiveFocus()
    QTest.keyClick(window, Qt.Key_Down)
    QTest.qWait(220)
    assert find("confirmErase").isEnabled()
    click("confirmErase")
    fill("authorize", p)
    assert find("formatKey").isEnabled()
    snap("usb-confirm")
    click("formatKey")
    dialog.assert_called_once()
    assert bridge.paired and bridge.opened
    present.clear()
    bridge.tick()
    assert not bridge.opened
    QTest.qWait(1450)
    snap("usb-sign-in")
    present.add("X")
    bridge.tick()
    assert bridge.opened and len(bridge.rows) == 9
    QTest.qWait(200)
    click("settings")
    click("physical")
    click("confirmRemove")
    click("removeKey")
    assert not bridge.paired and bridge.opened
    bridge.lock()
assert (home / "vault.kdbx").read_bytes() == old
app.removeEventFilter(bridge)
window.close()
del window, engine
with patch("main.animations_enabled", return_value=False):
    engine, bridge = setup(app, home)
window = engine.rootObjects()[0]
QTest.qWait(100)
assert bridge.themeMode == "light" and not window.property("dark")
assert find("lockDial").property("elapsed") == find("lockDial").property("duration")
assert find("lockDial").property("lift") == 0
app.removeEventFilter(bridge)
window.close()
del window, engine
folder.cleanup()
print("QML smoke passed")
