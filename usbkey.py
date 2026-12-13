"""Windows removable-volume pairing. No master password is saved."""
import ctypes as c
import os
import secrets
import stat
import struct
import sys
from dataclasses import dataclass
from pathlib import Path

from vault import Problem, decode, read, write

KEY_FILE = "Stillkey.key"
MAGIC = b"SKUSB1\0"
BINDING = "usb.dpapi"


class Blob(c.Structure):
    _fields_ = [("size", c.c_uint32), ("data", c.c_void_p)]


def dpapi(payload, entropy, *, decrypt=False):
    """Use current-user DPAPI with additional secret entropy and no prompts."""
    if sys.platform != "win32":
        raise Problem("USB keys require Windows.")
    source = c.create_string_buffer(payload)
    extra = c.create_string_buffer(entropy)
    inputs = Blob(len(payload), c.addressof(source))
    secret = Blob(len(entropy), c.addressof(extra))
    output = Blob()
    api = c.windll.crypt32
    operation = api.CryptUnprotectData if decrypt else api.CryptProtectData
    try:
        if not operation(c.byref(inputs), None, c.byref(secret), None, None, 1, c.byref(output)):
            raise Problem("Cannot verify the USB key for this Windows account.")
        return c.string_at(output.data, output.size)
    finally:
        if output.data:
            c.memset(output.data, 0, output.size)
            c.windll.kernel32.LocalFree(c.c_void_p(output.data))
        c.memset(source, 0, len(source))
        c.memset(extra, 0, len(extra))


@dataclass(frozen=True)
class Drive:
    letter: str
    root: Path
    device: bytes
    serial: int
    label: str
    size: int

    @property
    def title(self):
        return f"{self.letter}:   {self.label or 'USB drive'}   ·   {self.size / 2**30:.1f} GiB"

    @property
    def token(self):
        return self.root / KEY_FILE


def removable_letters():
    if sys.platform != "win32":
        return set()
    k = c.windll.kernel32
    mask = k.GetLogicalDrives()
    if not mask:
        raise OSError("Drive enumeration failed")
    return {chr(65+i) for i in range(26) if mask & (1 << i)
            and k.GetDriveTypeW(chr(65+i) + ":\\") == 2}


def usb_device(letter):
    """Read the STORAGE_DEVICE_DESCRIPTOR and STORAGE_DEVICE_NUMBER, no write access."""
    k = c.windll.kernel32
    create = k.CreateFileW
    create.restype = c.c_void_p
    handle = c.c_void_p(create("\\\\.\\" + letter + ":", 0, 7, None, 3, 0, None))
    if handle.value in (None, c.c_void_p(-1).value):
        raise OSError()
    try:
        count = c.c_ulong()
        desc = c.create_string_buffer(4096)
        query = c.create_string_buffer(12)
        # IOCTL_STORAGE_QUERY_PROPERTY, StorageDeviceProperty, PropertyStandardQuery.
        if not k.DeviceIoControl(handle, 0x2D1400, query, 12, desc, len(desc), c.byref(count), None):
            raise OSError()
        raw = desc.raw[:count.value]
        if len(raw) < 36 or raw[8] != 0 or struct.unpack_from("<I", raw, 28)[0] != 7:
            raise OSError()  # Direct-access disk, BusTypeUsb only.
        number = c.create_string_buffer(12)
        if not k.DeviceIoControl(handle, 0x2D1080, None, 0, number, 12, c.byref(count), None):
            raise OSError()
        if count.value != 12 or struct.unpack_from("<I", number.raw)[0] != 7:
            raise OSError()
        return number.raw + raw
    finally:
        k.CloseHandle(handle)


def inspect_drive(letter, home):
    if len(letter) != 1 or letter not in removable_letters():
        raise OSError()
    mount = letter + ":\\"
    k = c.windll.kernel32
    guid = c.create_unicode_buffer(128)
    if not k.GetVolumeNameForVolumeMountPointW(mount, guid, len(guid)):
        raise OSError()
    if not guid.value.startswith("\\\\?\\Volume{"):
        raise OSError()
    # Protect the application, the vault tree and the Windows installation.
    for path in (home, Path(sys.executable), Path(__file__), Path(os.environ["SystemRoot"])):
        if path.resolve().drive.upper() == letter + ":":
            raise OSError()
    device = usb_device(letter)
    label, serial, flags = c.create_unicode_buffer(261), c.c_uint32(), c.c_uint32()
    if not k.GetVolumeInformationW(guid.value, label, len(label), c.byref(serial), None,
                                   c.byref(flags), None, 0) or flags.value & 0x80000:
        raise OSError()
    total = c.c_uint64()
    if not k.GetDiskFreeSpaceExW(guid.value, None, c.byref(total), None) or not total.value:
        raise OSError()
    return Drive(letter, Path(guid.value), device, serial.value, label.value, total.value)


def format_dialog(drive, hwnd):
    """Open Windows' interactive Format dialog. Only its Start button can erase data."""
    if not hwnd or sys.platform != "win32":
        raise Problem("A Windows desktop window is required.")
    fn = c.windll.shell32.SHFormatDrive
    fn.restype = c.c_uint32
    result = fn(c.c_void_p(hwnd), ord(drive.letter) - 65, 0xffff, 0)
    if result == 0xfffffffe:
        raise Problem("Formatting cancelled. No key was registered.")
    if result >= 0xfffffffd:
        raise Problem("Windows could not format this drive. No key was registered.")


def read_token(drive):
    info = drive.token.lstat()
    if (not stat.S_ISREG(info.st_mode) or info.st_size != 32 or
            getattr(info, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT):
        raise Problem("Invalid key file.")
    token = read(drive.token, 32)
    if len(token) != 32:
        raise Problem("Incomplete key file.")
    return token


def sealed(db, drive, token):
    header = MAGIC + struct.pack("<I", drive.serial)
    data = db.root_group.uuid.bytes + db.transformed_key
    return header + dpapi(data, header + token)


def unseal(binding, drive):
    header = MAGIC + struct.pack("<I", drive.serial)
    if not binding.startswith(header):
        raise Problem("Different USB volume.")
    token = read_token(drive)
    data = dpapi(binding[len(header):], header + token, decrypt=True)
    if len(data) != 48:
        raise Problem("Invalid local pairing.")
    return data[:16], data[16:], token


class UsbKey:
    def __init__(self, home):
        self.home = home
        self.choices = {}
        self.seen = set()
        self.session = None
        self.busy = False

    def check_unpaired(self, drive):
        # Refuse to erase the current recovery key for any other local vault.
        files = [self.home / BINDING, *(self.home / "vaults").glob("*/" + BINDING)]
        header = MAGIC + struct.pack("<I", drive.serial)
        for path in files:
            if path.is_file() and read(path, 8192).startswith(header):
                raise Problem("This drive is already paired. Choose another USB drive.")

    def scan(self):
        self.choices.clear()
        for letter in sorted(removable_letters()):
            try:
                drive = inspect_drive(letter, self.home)
            except OSError:
                continue
            self.choices[secrets.token_hex(12)] = drive
        return [dict(id=key, title=d.title, letter=d.letter) for key, d in self.choices.items()]

    def enroll(self, vault, choice, password, confirmed, hwnd):
        drive = self.choices.get(choice)
        path = vault.home / BINDING
        if not drive or not confirmed or self.busy or path.exists() or not vault.db:
            raise Problem("Choose a USB drive and confirm erasure.")
        self.check_unpaired(drive)
        if read(vault.path) != vault.raw:
            raise Problem("Vault changed. Lock and reopen.")
        verified = decode(vault.raw, password)
        if verified.transformed_key != vault.db.transformed_key:
            raise Problem("Verify your master password.")
        token = secrets.token_bytes(32)
        # Check DPAPI availability before showing a destructive operation.
        if dpapi(dpapi(token, MAGIC), MAGIC, decrypt=True) != token:
            raise Problem("Windows key protection unavailable.")
        self.busy = True
        self.choices.clear()
        try:
            if inspect_drive(drive.letter, self.home) != drive:
                raise Problem("Drive changed. Refresh the list and choose again.")
            session = vault.db
            format_dialog(drive, hwnd)
            if vault.db is not session or read(vault.path) != vault.raw:
                raise Problem("Vault locked or changed. No key was registered.")
            after = inspect_drive(drive.letter, self.home)
            if after.device != drive.device or after.serial == drive.serial:
                raise Problem("Could not verify the formatted device. No key was registered.")
            data = sealed(vault.db, after, token)
            # Write via the volume GUID so a reassigned drive letter cannot redirect the key.
            with after.token.open("xb") as target:
                target.write(token)
                target.flush()
                os.fsync(target.fileno())
            if inspect_drive(after.letter, self.home) != after:
                raise Problem("Device disconnected. No key was registered.")
            vault_id, key, check = unseal(data, after)
            if (check != token or key != vault.db.transformed_key or
                    vault_id != vault.db.root_group.uuid.bytes):
                raise Problem("USB verification failed. No key was registered.")
            write(path, data)
            self.session = after
            self.seen.add(after.letter)
        finally:
            self.busy = False

    def revoke(self, vault):
        if not vault.db:
            raise Problem("Unlock the vault first.")
        (vault.home / BINDING).unlink(missing_ok=True)
        self.session = None

    def block(self):
        self.choices.clear()
        self.session = None
        try:
            self.seen.update(removable_letters())
        except OSError:
            self.seen = set("ABCDEFGHIJKLMNOPQRSTUVWXYZ")

    def poll(self, vault, allow):
        """One unlock attempt per insertion. A manual lock always wins."""
        binding = vault.home / BINDING
        if self.busy or (not self.session and not binding.is_file()):
            return
        try:
            present = removable_letters()
        except OSError:
            return "removed" if self.session else None
        self.seen.intersection_update(present)
        if self.session:
            try:
                if (self.session.letter not in present or
                        inspect_drive(self.session.letter, self.home) != self.session or
                        not binding.is_file() or not self.session.token.is_file()):
                    return "removed"
            except OSError:
                return "removed"
            return
        if vault.db or not allow:
            self.seen.update(present)
            return
        for letter in sorted(present - self.seen):
            try:
                drive = inspect_drive(letter, self.home)
            except OSError:
                continue  # The device may still be mounting.
            self.seen.add(letter)
            try:
                vault_id, key, _ = unseal(read(binding, 8192), drive)
                vault.open_key(key, vault_id)
                self.session = drive
                return "opened"
            except (OSError, Problem):
                continue

    def prepare_sync(self, vault, incoming):
        """Rewrap a changed KDF key before committing an incoming phone database."""
        path = vault.home / BINDING
        if not path.exists() or incoming.transformed_key == vault.db.transformed_key:
            return None
        old = read(path, 8192)
        for letter in removable_letters():
            try:
                drive = inspect_drive(letter, self.home)
                uid, key, token = unseal(old, drive)
                if uid == vault.db.root_group.uuid.bytes and key == vault.db.transformed_key:
                    return path, sealed(incoming, drive, token), old
            except (Problem, OSError):
                continue
        raise Problem("Connect the paired USB key or remove its pairing before receiving changes.")
