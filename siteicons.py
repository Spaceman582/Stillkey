"""Opt-in favicon requests. Only normalized PNGs enter encrypted KDBX Meta."""
import base64
import http.client
import ipaddress
import re
import socket
import ssl
from urllib.parse import urlsplit

from lxml import etree
from PySide6.QtCore import QByteArray, QBuffer, QIODevice, Qt
from PySide6.QtGui import QImageReader

PREFIX = "Stillkey.Favicon.v1."
MAX_DOWNLOAD = 256 * 1024
MAX_PNG = 32 * 1024


def host(url):
    try:
        parts = urlsplit(url.strip() if "://" in url else "https://" + url.strip())
        name = (parts.hostname or "").rstrip(".").encode("idna").decode("ascii").lower()
        if (parts.scheme not in ("http", "https") or parts.username is not None
                or parts.port not in (None, 80, 443) or len(name) > 253
                or not re.fullmatch(r"(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}", name)
                or name.endswith((".local", ".lan", ".internal", ".localhost", ".onion", ".home.arpa"))):
            return ""
        return name
    except (ValueError, UnicodeError):
        return ""


class DirectHTTPS(http.client.HTTPSConnection):
    def connect(self):
        # Pin the checked address for this connection, retaining TLS hostname validation.
        addresses = socket.getaddrinfo(self.host, 443, type=socket.SOCK_STREAM)
        for family, kind, proto, _, addr in addresses:
            ip = ipaddress.ip_address(addr[0])
            if not ip.is_global or ip.is_multicast or ip.is_reserved:
                continue
            sock = socket.socket(family, kind, proto)
            try:
                sock.settimeout(self.timeout)
                sock.connect(addr)
                self.sock = self._context.wrap_socket(sock, server_hostname=self.host)
                return
            except OSError:
                sock.close()
        raise OSError("No reachable public address")


def normalize(data):
    if not data or len(data) > MAX_DOWNLOAD:
        return None
    fmt = b"png" if data.startswith(b"\x89PNG\r\n\x1a\n") else b"ico" if data.startswith(b"\0\0\1\0") else None
    if not fmt:
        return None
    buf = QBuffer()
    buf.setData(QByteArray(data))
    buf.open(QIODevice.ReadOnly)
    reader = QImageReader(buf, fmt)
    reader.setAutoDetectImageFormat(False)
    size = reader.size()
    if not (1 <= size.width() <= 512 and 1 <= size.height() <= 512):
        return None
    image = reader.read()
    if image.isNull():
        return None
    image = image.scaled(64, 64, Qt.KeepAspectRatio, Qt.SmoothTransformation)
    # Copy pixels into a clean image, stripping any embedded text or profiles.
    from PySide6.QtGui import QImage
    clean = QImage(image.size(), QImage.Format_RGBA8888)
    clean.fill(Qt.transparent)
    from PySide6.QtGui import QPainter
    painter = QPainter(clean)
    painter.drawImage(0, 0, image)
    painter.end()
    out = QBuffer()
    out.open(QIODevice.WriteOnly)
    if clean.save(out, "PNG") and out.size() <= MAX_PNG:
        return bytes(out.data())


def download(name):
    if not name or host(name) != name:
        return None
    connection = DirectHTTPS(name, timeout=5, context=ssl.create_default_context())
    try:
        connection.request("GET", "/favicon.ico", headers={"Connection": "close"})
        response = connection.getresponse()
        if response.status == 200:
            return normalize(response.read(MAX_DOWNLOAD + 1))
    finally:
        connection.close()


def cache(db, name, png=None):
    if not name or name != host(name):
        raise ValueError()
    meta = db.tree.getroot().find("Meta")
    data = meta.find("CustomData")
    if data is None:
        data = etree.SubElement(meta, "CustomData")
    key = PREFIX + name
    for item in list(data.findall("Item")):
        if item.findtext("Key") == key:
            data.remove(item)
    if png:
        if len(png) > MAX_PNG:
            raise ValueError()
        item = etree.SubElement(data, "Item")
        etree.SubElement(item, "Key").text = key
        etree.SubElement(item, "Value").text = base64.b64encode(png).decode("ascii")


def icons(db):
    result = {}
    if db is not None:
        for item in db.tree.getroot().iterfind("Meta/CustomData/Item"):
            key = item.findtext("Key") or ""
            value = item.findtext("Value") or ""
            if key.startswith(PREFIX) and len(value) <= 44000:
                try:
                    raw = base64.b64decode(value, validate=True)
                    if (len(raw) <= MAX_PNG and raw.startswith(b"\x89PNG\r\n\x1a\n")
                            and 0 < int.from_bytes(raw[16:20], "big") <= 64
                            and 0 < int.from_bytes(raw[20:24], "big") <= 64):
                        result[key[len(PREFIX):]] = "data:image/png;base64," + value
                except ValueError:
                    pass
    return result
