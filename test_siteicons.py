import io
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from PIL import Image

import siteicons
from vault import Vault

DEMO = "Autumn paper lantern meadow cedar sample"


def fixture(home):
    vault = Vault(home)
    vault.open(DEMO, DEMO)
    vault.put("", ("Demo", "demo@example.org", "synthetic-🔑", "https://example.org/path?q=1", "two\nlines"))
    buf = io.BytesIO()
    Image.new("RGBA", (96, 96), "teal").save(buf, "ICO")
    png = siteicons.normalize(buf.getvalue())
    vault.change(lambda db: siteicons.cache(db, "example.org", png))
    return vault


class SiteIcons(unittest.TestCase):
    def test_roundtrip(self):
        with tempfile.TemporaryDirectory() as home:
            vault = fixture(home)
            self.assertEqual({"vault.kdbx", "previous.kdbx"}, {p.name for p in Path(home).iterdir()})
            for path in Path(home).iterdir():
                data = path.read_bytes()
                for marker in (b"example.org", b"\x89PNG", b"Favicon", b"synthetic"):
                    self.assertNotIn(marker, data)
            vault.close()
            self.assertEqual(siteicons.icons(vault.db), {})
            vault.open(DEMO)
            self.assertIn("example.org", siteicons.icons(vault.db))
            vault.change(lambda db: siteicons.cache(db, "example.org"))
            self.assertFalse(siteicons.icons(vault.db))

    def test_no_private_targets_or_paths(self):
        self.assertEqual(siteicons.host("https://Example.org:443/token?a=b"), "example.org")
        for value in ("https://user:pass@example.org", "http://127.0.0.1", "192.168.1.1",
                      "ftp://example.com", "host.local", "example.org:8080", "localhost"):
            self.assertFalse(siteicons.host(value))
        with patch("socket.getaddrinfo", return_value=[(2, 1, 6, "", ("127.0.0.1", 443))]), \
                patch("socket.socket") as sock:
            with self.assertRaises(OSError):
                siteicons.DirectHTTPS("example.org").connect()
            sock.assert_not_called()
        self.assertIsNone(siteicons.normalize(b"<svg/>"))
        self.assertIsNone(siteicons.normalize(b"X" * 262145))
