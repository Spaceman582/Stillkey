"""Discover independent vault directories without moving legacy files."""
import re
import uuid
from pathlib import Path

from vault import Problem, Vault, read, validate, write


class Profiles:
    def __init__(self, root):
        self.root = Path(root)
        self.directory = self.root / "vaults"
        self.names = {}
        if (self.root / "vault.kdbx").is_file():
            self.names["main"] = "Main vault"
        if self.directory.is_dir() and not self.directory.is_symlink() and not self.directory.is_junction():
            for child in sorted(self.directory.iterdir()):
                if (not re.fullmatch("[0-9a-f]{32}", child.name) or child.is_symlink()
                        or child.is_junction() or not (child / "vault.kdbx").is_file()):
                    continue
                try:
                    name = read(child / "name.txt", 256).decode("utf-8").strip()
                except (OSError, UnicodeError, Problem):
                    name = ""
                if not name or len(name) > 40 or not name.isprintable() or name in self.names.values():
                    name = "Vault " + child.name[:8]
                self.names[child.name] = name
        self.selected = next(iter(self.names), "main")

    def select(self, identity):
        if identity not in self.names:
            raise Problem("Select an existing vault.")
        path = self.root if identity == "main" else self.directory / identity
        if not (path / "vault.kdbx").is_file():
            raise Problem("This vault is unavailable.")
        self.selected = identity
        return Vault(path)

    def create(self, name, password, repeat):
        validate(password, repeat)
        name = name.strip()
        if not name or not name.isprintable() or len(name) > 40:
            raise Problem("Enter a vault name of up to 40 characters.")
        if name.casefold() in {n.casefold() for n in self.names.values()} | {"main vault"}:
            raise Problem("Choose a different vault name.")
        if self.directory.is_symlink() or self.directory.is_junction():
            raise Problem("The vault folder cannot be a shortcut.")
        identity = uuid.uuid4().hex
        path = self.directory / identity
        path.mkdir(mode=0o700, parents=True, exist_ok=False)
        write(path / "name.txt", name.encode("utf-8"))
        vault = Vault(path)
        vault.open(password, repeat)
        self.names[identity] = name
        self.selected = identity
        return vault
