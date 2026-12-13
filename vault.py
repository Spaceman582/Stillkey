"""Local KDBX transactions, browser exports and explicit file synchronization."""
import csv
import hashlib
import io
import os
import re
import secrets
import string
import tempfile
import uuid
from pathlib import Path
from urllib.parse import urlsplit

from pykeepass import PyKeePass
from pykeepass.entry import Entry
from pykeepass.kdbx_parsing import KDBX, kdf_uuids
from pykeepass.pykeepass import BLANK_DATABASE_LOCATION, BLANK_DATABASE_PASSWORD

MIB = 1024 * 1024
LIMIT = 32 * MIB
FIELDS = ("title", "username", "password", "url", "notes")


class Problem(Exception):
    """Only fixed messages from this exception may reach the UI."""


def generate(length=24):
    groups = (string.ascii_lowercase, string.ascii_uppercase, string.digits, "!@#$%&*+-=?_")
    while True:
        value = "".join(secrets.choice("".join(groups)) for _ in range(max(16, min(length, 128))))
        if all(any(c in g for c in value) for g in groups):
            return value


def validate(password, repeat):
    if password != repeat:
        raise Problem("The master passwords do not match.")
    if len(password.strip()) < 16 or len(set(password)) < 6:
        raise Problem("Use at least 16 characters. Try six random words.")
    if len(password) > 1024 or any(c in password for c in "\x00\r\n"):
        raise Problem("Use a single line of up to 1,024 characters.")


def read(path, limit=LIMIT):
    with path.open("rb") as source:
        data = source.read(limit + 1)
    if len(data) > limit:
        raise Problem("File too large. Vault limit 32 MiB, CSV limit 8 MiB.")
    return data


def write(path, data, expected=None):
    """Flush a sibling file. Never silently replace a new or stale target."""
    if len(data) > LIMIT:
        raise Problem("Vault exceeds the 32 MiB limit.")
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as out:
        temp = Path(out.name)
        try:
            out.write(data)
            out.flush()
            os.fsync(out.fileno())
        except Exception:
            out.close()
            temp.unlink(missing_ok=True)
            raise
    try:
        if expected is None:
            if os.name == "nt":
                temp.rename(path)
            else:
                os.link(temp, path)
        else:
            if path.is_symlink() or read(path) != expected:
                raise Problem("File changed elsewhere. Lock and reopen before retrying.")
            os.replace(temp, path)
    finally:
        temp.unlink(missing_ok=True)


def decode(raw, password=None, key=None):
    try:
        if raw[8:12] not in (b"\x00\x00\x04\x00", b"\x01\x00\x04\x00"):
            raise ValueError()
        # Bound unauthenticated work before invoking the memory-hard KDF.
        h = KDBX.header.parse(raw[:65536]).value.dynamic_header
        p = h.kdf_parameters.data.dict
        if not (p["$UUID"].value == kdf_uuids["argon2id"]
                and 64 * MIB <= p.M.value <= 256 * MIB
                and 3 <= p.I.value <= 20 and 1 <= p.P.value <= 8
                and p.V.value == 19 and 16 <= len(p.S.value) <= 64
                and h.cipher_id.data == "aes256"):
            raise Problem("Use KDBX 4 with AES-256 and Argon2id (64–256 MiB, 3–20 passes).")
        stream = io.BytesIO(raw)
        db = PyKeePass(stream, password=password, transformed_key=key)
        if stream.tell() != len(raw):
            raise ValueError()
        db._password = None  # The session only needs the transformed key.
        return db
    except Problem:
        raise
    except Exception:
        raise Problem("Cannot unlock. Check the master password and file integrity.") from None


def encode(db, password=None):
    buf = io.BytesIO()
    key = db.transformed_key if password is None else None
    if password is not None:
        db.password = password
    try:
        db.save(buf, transformed_key=key)
    finally:
        db._password = None
    raw = buf.getvalue()
    return raw, decode(raw, password, key)


def fresh(password):
    db = PyKeePass(BLANK_DATABASE_LOCATION, BLANK_DATABASE_PASSWORD)
    db.root_group.uuid = uuid.uuid4()
    db.root_group.name = "Stillkey"
    db.root_group.touch(modify=True)
    params = db.kdbx.header.value.dynamic_header.kdf_parameters.data.dict
    params["$UUID"].value = kdf_uuids["argon2id"]
    params.M.value, params.I.value, params.P.value = 128 * MIB, 4, 2
    return encode(db, password)


def values(entry):
    return tuple(getattr(entry, name) or "" for name in FIELDS)


def active(db):
    trash = db.recyclebin_group
    excluded = set(trash._element.iter("Entry")) if trash is not None else set()
    return {entry.uuid.hex: entry for entry in db.entries if entry._element not in excluded}


def check_row(row):
    if not row[0].strip() or not row[2]:
        raise Problem("A title and password are required.")
    if any(len(x) > 32000 or re.search(r"[\x00-\x08\x0b\x0c\x0e-\x1f\ufffe\uffff]", x) for x in row):
        raise Problem("An entry contains unsupported characters or is too long.")


def parse_csv(raw, existing):
    try:
        text = raw.decode("utf-16" if raw.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig")
        first = text.split("\n", 1)[0]
        sep = max(",;\t", key=first.count)
        rows = csv.reader(io.StringIO(text, newline=""), delimiter=sep, strict=True)
        headers = [x.strip().casefold() for x in next(rows)]
        if len(set(headers)) != len(headers):
            raise ValueError()

        def column(*options):
            return next((headers.index(opt) for opt in options if opt in headers), None)

        indices = [column("name", "title"), column("username", "user name", "login", "user"),
                   column("password"), column("url", "website", "origin"), column("note", "notes")]
        if None in indices[1:4]:
            raise ValueError()
        seen = set(existing)
        batch, duplicate, skipped = [], 0, 0
        for line in rows:
            if len(line) != len(headers):
                skipped += 1
                continue
            title, user, secret, url, notes = (line[i] if i is not None else "" for i in indices)
            try:
                title = title.strip() or urlsplit(url).hostname or url
                row = (title, user, secret, url, notes)
                check_row(row)
            except (ValueError, Problem):
                skipped += 1
                continue
            if row in seen:
                duplicate += 1
            else:
                batch.append(row)
                seen.add(row)
            if len(batch) > 10000:
                raise Problem("Import up to 10,000 entries at a time.")
        return batch, duplicate, skipped
    except (ValueError, StopIteration, csv.Error):
        raise Problem("Choose a browser CSV with URL, username and password columns.") from None


def insert(db, row):
    check_row(row)
    item = Entry(**dict(zip(FIELDS, row)), kp=db)
    item.uuid = uuid.uuid4()
    db.root_group.append(item)
    return item.uuid.hex


class Vault:
    def __init__(self, directory):
        self.home = Path(directory)
        self.path = self.home / "vault.kdbx"
        self.backup = self.home / "previous.kdbx"
        self.close()

    def close(self):
        self.db = self.raw = None
        self.entries = {}

    def adopt(self, raw, db):
        entries = active(db)
        if self.raw is not None:
            if read(self.path) != self.raw:
                raise Problem("Local file changed. Lock and reopen.")
            old = read(self.backup) if self.backup.exists() else None
            write(self.backup, self.raw, old)
        write(self.path, raw, self.raw)
        self.db, self.raw, self.entries = db, raw, entries

    def open(self, password, repeat=None, restore=None):
        if self.db is not None:
            raise Problem("Lock the vault first.")
        if restore:
            raw = read(restore)
            self.adopt(raw, decode(raw, password))
        elif repeat is not None:
            validate(password, repeat)
            self.adopt(*fresh(password))
        else:
            raw = read(self.path)
            db = decode(raw, password)
            self.entries = active(db)
            self.db, self.raw = db, raw

    def open_key(self, key, vault_id):
        if self.db is not None or len(key) != 32:
            raise Problem("Invalid vault state.")
        raw = read(self.path)
        db = decode(raw, key=key)
        if db.root_group.uuid.bytes != vault_id:
            raise Problem("This key belongs to a different vault.")
        self.entries = active(db)
        self.db, self.raw = db, raw

    def change(self, operation, password=None):
        # A failed edit or failed disk commit cannot leak into a later save.
        draft = decode(self.raw, key=self.db.transformed_key)
        result = operation(draft)
        self.adopt(*encode(draft, password))
        return result

    def put(self, uid, row):
        check_row(row)

        def edit(db):
            if not uid:
                return insert(db, row)
            item = active(db)[uid]
            for field, value in zip(FIELDS, row):
                setattr(item, field, value)
            item.touch(modify=True)
            return uid
        return self.change(edit)

    def remove(self, uid):
        self.change(lambda db: db.trash_entry(active(db)[uid]))

    def import_batch(self, batch):
        return self.change(lambda db: [insert(db, row) for row in batch])

    def rekey(self, current, password, repeat):
        validate(password, repeat)
        decode(self.raw, current)
        self.change(lambda db: None, password)
        # Retire the old-password rollback copy after a successful rekey.
        try:
            write(self.backup, self.raw, read(self.backup))
            return True
        except (Problem, OSError):
            return False

    def sync(self, folder, password, prepare_pairing=None):
        """One explicit exchange per folder. Refuse divergent histories."""
        if read(self.path) != self.raw:
            raise Problem("Local file changed. Lock and reopen.")
        target = folder.resolve() / "Stillkey.kdbx"
        if target.is_symlink() or target.resolve() in (self.path.resolve(), self.backup.resolve()):
            raise Problem("Select a different exchange folder.")
        identity = hashlib.sha256(os.fsencode(os.path.normcase(target))).hexdigest()
        state = self.home / "sync" / identity
        base = read(state, 32) if state.exists() else None
        remote = read(target) if target.exists() else None
        here = hashlib.sha256(self.raw).digest()
        there = hashlib.sha256(remote).digest() if remote is not None else None
        if here == there:
            outcome = "Both copies already match."
        elif remote is None or (base is not None and there == base):
            write(target, self.raw, remote)
            outcome = "Encrypted vault sent to the exchange folder."
        elif here == base:
            if not password:
                raise Problem("Enter the master password to verify the phone copy.")
            # Accept only a copy using the current password and the same database ID.
            decode(self.raw, password)
            db = decode(remote, password)
            if db.root_group.uuid != self.db.root_group.uuid:
                raise Problem("This is a different vault. Both files were preserved.")
            pairing = prepare_pairing(self, db) if prepare_pairing else None
            if read(target) != remote:
                raise Problem("Exchange file changed. Try again.")
            self.adopt(remote, db)
            if pairing:
                try:
                    write(*pairing)
                except (OSError, Problem):
                    raise Problem("Phone changes saved. Pairing update failed. Sign in with your password.") from None
            here = there
            outcome = "Phone changes applied. Previous local copy saved."
        else:
            raise Problem("Copies diverged or folder unknown. Both preserved. Merge in KeePassXC first.")
        write(state, here, base)
        return outcome
