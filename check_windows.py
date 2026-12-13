"""Exercise the windowed EXE in a clean, temporary Windows profile."""
import ctypes
import os
import secrets
import subprocess
import tempfile
import time
from pathlib import Path
from ctypes import wintypes

import pefile
from pykeepass import PyKeePass

user = ctypes.windll.user32
app = (Path(__file__).parent / "dist/Stillkey/Stillkey.exe").resolve()
with pefile.PE(str(app), fast_load=True) as pe:
    assert pe.OPTIONAL_HEADER.Subsystem == 2, "Console subsystem"
callback = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
user.PostMessageW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]


def windows(pid):
    found = []

    @callback
    def collect(hwnd, _):
        owner = wintypes.DWORD()
        user.GetWindowThreadProcessId(hwnd, ctypes.byref(owner))
        if owner.value == pid:
            title = ctypes.create_unicode_buffer(256)
            user.GetWindowTextW(hwnd, title, len(title))
            if title.value:
                found.append((title.value, hwnd))
        return True
    user.EnumWindows(collect, 0)
    return found


def enter(hwnd, text):
    # Only the disposable test window receives the synthetic passphrase.
    for ch in text:
        user.PostMessageW(hwnd, 0x102, ord(ch), 1)
    user.PostMessageW(hwnd, 0x100, 13, 0x001c0001)
    user.PostMessageW(hwnd, 0x101, 13, 0xc01c0001)
    time.sleep(0.35)


def errors():
    @callback
    def show(child, _):
        buf = ctypes.create_unicode_buffer(2048)
        user.SendMessageW(child, 0xD, len(buf), buf)
        if buf.value:
            print(buf.value)
        return True
    for title, handle in windows(proc.pid):
        if title in ("Stillkey", "Unhandled exception in script"):
            user.EnumChildWindows(handle, show, 0)


with tempfile.TemporaryDirectory() as temp:
    env = dict(os.environ, LOCALAPPDATA=temp, APPDATA=temp, QT_QPA_PLATFORM="windows")
    db = Path(temp)/"Stillkey"/"vault.kdbx"
    assert not db.exists()
    proc = subprocess.Popen([app], cwd=temp, env=env)
    try:
        for i in range(100):
            titles = dict(windows(proc.pid))
            if "Stillkey" in titles or proc.poll() is not None:
                break
            time.sleep(.15)
        assert "Stillkey" in titles, (proc.poll(), list(titles))
        hwnd = titles["Stillkey"]
        time.sleep(1)
        errors()
        password = secrets.token_hex(18)
        enter(hwnd,password)
        enter(hwnd,password)
        for i in range(60):
            if db.exists() or proc.poll() is not None or "Unhandled exception in script" in dict(windows(proc.pid)):
                break
            time.sleep(.2)
        if not db.exists():
            errors()
            raise RuntimeError(("No new database", proc.poll(), list(dict(windows(proc.pid)))))
        assert PyKeePass(str(db), password=password).kdf_algorithm == "argon2id"
        user.PostMessageW(hwnd, 0x10, 0, 0)
        assert proc.wait(timeout=10) == 0
        print("PASS: GUI subsystem, packaged Qt startup, KDBX creation, clean exit")
    finally:
        if proc.poll() is None:
            proc.terminate()
            proc.wait(timeout=10)
