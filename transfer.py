"""A single encrypted login, carried optically without a network service."""
import base64
import hashlib
import io
import json
import secrets
import time

import segno
from Cryptodome.Cipher import AES

from vault import Problem

PREFIX = "SK1."
ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"


def seal(entry):
    code = "".join(secrets.choice(ALPHABET) for _ in range(20))
    salt, nonce = secrets.token_bytes(16), secrets.token_bytes(12)
    key = hashlib.pbkdf2_hmac("sha256", code.encode(), salt, 600000, 32)
    cipher = AES.new(key, AES.MODE_GCM, nonce=nonce)
    cipher.update(PREFIX.encode())
    body = json.dumps(dict(password=entry.password, expires=int(time.time()) + 120),
                      ensure_ascii=False, separators=(",", ":")).encode()
    encrypted, tag = cipher.encrypt_and_digest(body)
    payload = PREFIX + base64.urlsafe_b64encode(salt + nonce + encrypted + tag).decode()
    if len(payload) > 950:
        raise Problem("Password too long for a reliable QR scan.")
    return payload, " ".join(code[i:i+4] for i in range(0, 20, 4))


def png(payload):
    output = io.BytesIO()
    qr = segno.make_qr(payload, error="m", boost_error=False)
    qr.save(output, kind="png", scale=6, border=4)
    return output.getvalue()
