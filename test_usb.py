"""All removable drives and format dialogs in this suite are synthetic."""
import sys
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path
from unittest.mock import patch

from profiles import Profiles
from usbkey import BINDING, Drive, UsbKey
from vault import Problem, Vault, decode, fresh, generate, read

PASS = "Temporary passphrase only for testing"


class ProfileTests(unittest.TestCase):
    def test_existing_vault_stays_intact(self):
        with tempfile.TemporaryDirectory() as temp:
            home = Path(temp)
            main = Vault(home)
            main.open(PASS, PASS)
            main.put("", ("Personal", "", "dummy", "", ""))
            main.close()
            (home / BINDING).write_bytes(b"existing-pairing")
            baseline = {p: p.read_bytes() for p in home.iterdir() if p.is_file()}
            profiles = Profiles(home)
            with self.assertRaises(Problem):
                profiles.create("Main vault", PASS, PASS)
            second = generate()
            other = profiles.create("Work", second, second)
            self.assertNotEqual(main.path, other.path)
            self.assertEqual(other.entries, {})
            self.assertFalse((other.home / BINDING).exists())
            other.put("", ("Example", "", "dummy", "", ""))
            other.close()
            ids = Profiles(home)
            self.assertEqual(set(ids.names.values()), {"Main vault", "Work"})
            with self.assertRaises(Problem):
                ids.select("../../")
            with self.assertRaises(Problem):
                ids.select("main").open(second)
            original = ids.select("main")
            original.open(PASS)
            self.assertEqual(next(iter(original.entries.values())).title, "Personal")
            self.assertTrue(all(read(p) == before for p, before in baseline.items()))


@unittest.skipUnless(sys.platform == "win32", "Windows DPAPI integration")
class UsbTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.raw, cls.db = fresh(PASS)

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        home = Path(temp.name)
        self.v = Vault(home / "pc")
        self.v.adopt(self.raw, decode(self.raw, key=self.db.transformed_key))
        self.usb = UsbKey(self.v.home)
        self.drive = Drive("X", home / "fake-device", b"test-device", 111, "TEST", 16 * 2**30)
        self.drive.root.mkdir()
        self.present = {"X"}
        self.enterContext(patch("usbkey.removable_letters", side_effect=lambda: self.present.copy()))
        self.inspect = self.enterContext(patch("usbkey.inspect_drive", side_effect=lambda *_: self.drive))
        self.dialog = self.enterContext(patch("usbkey.format_dialog", side_effect=self.fake_format))

    def fake_format(self, drive, owner):
        self.assertEqual(owner, 99)
        self.drive = replace(drive, serial=222)

    def pair(self):
        item = self.usb.scan()[0]
        self.usb.enroll(self.v, item["id"], PASS, True, 99)
        self.dialog.assert_called_once()
        self.assertEqual(self.v.raw, self.raw)
        self.assertEqual(len(read(self.drive.token)), 32)
        self.assertNotIn(self.v.db.transformed_key, read(self.drive.token))
        self.assertNotIn(PASS.encode(), read(self.drive.token))
        self.assertNotIn(self.v.db.transformed_key, read(self.v.home / BINDING))

    def test_no_format_without_consent_password_or_same_device(self):
        item = self.usb.scan()[0]
        for password, ok in [(PASS, False), ("wrong", True)]:
            with self.assertRaises(Problem):
                self.usb.enroll(self.v, item["id"], password, ok, 99)
        self.drive = replace(self.drive, device=b"another")
        with self.assertRaises(Problem):
            self.usb.enroll(self.v, item["id"], PASS, True, 99)
        self.dialog.assert_not_called()
        self.assertFalse((self.v.home / BINDING).exists())

    def test_cancellation_and_swap_after_dialog(self):
        for action in ("cancel", "different", "same", "locked"):
            def outcome(*_):
                if action == "cancel":
                    raise Problem("Cancelled")
                if action == "different":
                    self.drive = replace(self.drive, serial=333, device=b"other")
                if action == "locked":
                    self.v.close()
            self.dialog.side_effect = outcome
            with self.assertRaises(Problem):
                self.usb.enroll(self.v, self.usb.scan()[0]["id"], PASS, True, 99)
            self.assertFalse((self.v.home / BINDING).exists())
            self.assertFalse(self.drive.token.exists())

    def test_cannot_format_another_vault_key(self):
        self.pair()
        other = Vault(self.v.home / "vaults" / "secondary")
        other.adopt(self.raw, decode(self.raw, key=self.db.transformed_key))
        with self.assertRaisesRegex(Problem, "already paired"):
            self.usb.enroll(other, self.usb.scan()[0]["id"], PASS, True, 99)
        self.dialog.assert_called_once()

    def test_manual_lock_removal_reinsert_and_revoke(self):
        self.pair()
        self.v.put("", ("Service", "", "fake", "", ""))
        self.usb.block()
        self.v.close()
        self.assertIsNone(self.usb.poll(self.v, True))
        self.present.clear()
        self.usb.poll(self.v, True)
        self.present.add("X")
        self.assertEqual(self.usb.poll(self.v, True), "opened")
        self.assertEqual(len(self.v.entries), 1)
        self.present.clear()
        self.assertEqual(self.usb.poll(self.v, True), "removed")
        self.usb.block()
        self.v.close()
        self.present.add("X")
        self.assertIsNone(self.usb.poll(self.v, False))
        self.assertIsNone(self.usb.poll(self.v, True))
        self.v.open(PASS)
        self.usb.revoke(self.v)
        self.v.close()
        self.assertIsNone(UsbKey(self.v.home).poll(self.v, True))
        self.v.open(PASS)

    def test_wrong_and_tampered_key(self):
        self.pair()
        token = read(self.drive.token)
        self.v.close()
        for value in (b"", bytes(32), token[:-1], token+b"extra"):
            self.drive.token.write_bytes(value)
            self.assertIsNone(UsbKey(self.v.home).poll(self.v, True))
            self.assertIsNone(self.v.db)
        self.drive.token.write_bytes(token)
        path = self.v.home / BINDING
        bad = bytearray(read(path))
        bad[-1] ^= 0x40
        path.write_bytes(bad)
        self.assertIsNone(UsbKey(self.v.home).poll(self.v, True))
        self.assertIsNone(self.v.db)
        self.v.open(PASS)

    def test_phone_refresh_and_master_rotation(self):
        self.pair()
        exchange = self.v.home / "exchange"
        self.v.sync(exchange, "", self.usb.prepare_sync)
        target = exchange / "Stillkey.kdbx"
        db = decode(read(target), PASS)
        db.password = PASS
        db.save(str(target))
        self.present.clear()
        with self.assertRaises(Problem):
            self.v.sync(exchange, PASS, self.usb.prepare_sync)
        self.assertEqual(self.v.raw, self.raw)
        self.present.add("X")
        self.v.sync(exchange, PASS, self.usb.prepare_sync)
        self.v.close()
        self.assertEqual(UsbKey(self.v.home).poll(self.v, True), "opened")
        new = generate()
        self.v.rekey(PASS, new, new)
        self.v.close()
        self.assertIsNone(UsbKey(self.v.home).poll(self.v, True))
        self.v.open(new)
