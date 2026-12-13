import io
import json
import subprocess
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import patch

import zxingcpp
from PIL import Image
from pykeepass import PyKeePass

import transfer
from vault import Problem, Vault, decode, fresh, generate, parse_csv, read, values

ROW = ("Personal example", "user@example.test", ' p,W"\u00e5ss! ', "https://example.test", "Line 1\nLine 2")
PASS = "Temporary passphrase for unit tests"


class VaultTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.raw, cls.db = fresh(PASS)

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        home = Path(tmp.name)
        self.shared = home / "exchange"
        self.v = Vault(home / "pc")
        self.v.adopt(self.raw, decode(self.raw, key=self.db.transformed_key))

    def test_password_policy(self):
        for bad in ["short", "A"*32, " " * 22]:
            with self.assertRaises(Problem):
                Vault(self.shared).open(bad, bad)
        with self.assertRaises(Problem):
            Vault(self.shared).open(PASS, PASS+"X")
        self.assertFalse(self.shared.exists())

    def test_encrypted_roundtrip(self):
        u = self.v.put("", ROW)
        first = self.v.raw
        for s in ROW:
            self.assertNotIn(s.encode(), first)
        other = PyKeePass(io.BytesIO(first), password=PASS)
        self.assertEqual(other.encryption_algorithm, "aes256")
        self.assertEqual(other.kdf_algorithm, "argon2id")
        self.assertEqual(values(other.entries[0]), ROW)
        self.v.put(u, ROW)
        self.assertNotEqual(first, self.v.raw)
        self.assertEqual(self.v.backup.read_bytes(), first)
        self.v.remove(u)
        self.v.close()
        self.v.open(PASS)
        self.assertFalse(self.v.entries)
        self.assertEqual(self.v.db.recyclebin_group.entries[0].password, ROW[2])

    def test_wrong_password_tamper_and_truncation(self):
        raw = self.v.raw
        with self.assertRaises(Problem):
            decode(raw, generate())
        for at in [0, 60, -57, -8]:
            bad = bytearray(raw)
            bad[at] ^= 0x04
            with self.assertRaises(Problem):
                decode(bytes(bad), key=self.db.transformed_key)
        with self.assertRaises(Problem):
            decode(raw[:-37], PASS)
        with self.assertRaises(Problem):
            decode(raw+b"X", PASS)

    def test_transaction(self):
        with patch("vault.os.replace", side_effect=OSError):
            with self.assertRaises(OSError):
                self.v.put("", ROW)
        self.assertFalse(self.v.entries)
        self.assertEqual(self.raw, read(self.v.path))
        self.v.path.write_bytes(b"external")
        with self.assertRaises(Problem):
            self.v.put("", ROW)
        self.assertEqual(read(self.v.path), b"external")

    def test_csv(self):
        raw = ('\ufeffname,url,username,password,note\r\n'
               'Personal example,https://example.test,user@example.test," p,W""\u00e5ss! ","Line 1\nLine 2"\r\n'
               'a,b,c,,\r\nbroken,row\r\n').encode()
        batch, dup, skip = parse_csv(raw, [])
        self.assertEqual((batch,dup,skip),([ROW],0,2))
        self.v.import_batch(batch)
        self.assertEqual(parse_csv(raw, map(values,self.v.entries.values())),([],1,2))
        for header, line in [
            ("url,username,password,httpRealm","https://example.test,abc,changed,"),
            ("Title,URL,Username,Password,Notes,OTPAuth","Example,https://example.test,abc,changed,,"),
            ("name;url;username;password","Example;https://example.test;abc;changed")
        ]:
            rows, _, _ = parse_csv((header + "\n" + line).encode(), [])
            self.assertEqual(rows[0][1:3], ("abc","changed"))
        with self.assertRaises(Problem):
            parse_csv(b"unknown,user\nabc,xyz", [])

    def test_rekey_and_restore(self):
        self.v.put("", ROW)
        new = generate()
        with self.assertRaises(Problem):
            self.v.rekey("bad", new, new)
        self.v.rekey(PASS, new, new)
        with self.assertRaises(Problem):
            decode(read(self.v.backup), PASS)
        v2 = Vault(self.shared)
        v2.open(new, restore=self.v.path)
        self.assertEqual(values(next(iter(v2.entries.values()))), ROW)
        with self.assertRaises(FileExistsError):
            Vault(self.shared).open(PASS, PASS)

    def test_sync(self):
        self.v.sync(self.shared, "")
        target = self.shared / "Stillkey.kdbx"
        uid = self.v.put("", ROW)
        self.v.sync(self.shared, "")
        self.assertEqual(read(target), self.v.raw)
        phone = PyKeePass(str(target), password=PASS)
        phone.entries[0].password = "phone-only"
        phone.save()
        with self.assertRaises(Problem):
            self.v.sync(self.shared, "")
        self.v.sync(self.shared, PASS)
        self.assertEqual(self.v.entries[uid].password, "phone-only")
        self.v.put(uid,ROW)
        phone.entries[0].password = "diverged"
        phone.save()
        before = (read(target),read(self.v.path))
        with self.assertRaises(Problem):
            self.v.sync(self.shared,PASS)
        self.assertEqual(before,(read(target),read(self.v.path)))

    def test_qr_webcrypto(self):
        uid = self.v.put("", ROW)
        packet, code = transfer.seal(self.v.entries[uid])
        decoded = zxingcpp.read_barcode(Image.open(io.BytesIO(transfer.png(packet)))).text
        self.assertEqual(packet,decoded)
        for secret in (*ROW,code,code.replace(" ", "")):
            self.assertNotIn(secret,packet)
        script = Path("Receive.html").read_text(encoding="utf-8").split('<script id="protocol">')[1].split('</script>')[0]
        script += """
const [packet,code,now,expected] = JSON.parse(require("fs").readFileSync(0,"utf8"))
;(async ()=>{
    if (await unseal(packet,code,now) !== expected) throw Error()
    const bad = packet.slice(0,55) + (packet[55] === "B" ? "A" : "B") + packet.slice(56)
    for (let args of [[packet,"bad",now],[packet,code,now+130],[bad,code,now]]) {
        try {await unseal(...args)} catch {continue}
        throw Error("Unexpected acceptance")
    }
})().catch(()=>process.exit(1))
"""
        result = subprocess.run(["node","-e",script],input=json.dumps([packet,code,time.time(),ROW[2]]),text=True)
        self.assertEqual(result.returncode,0)
