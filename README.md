<div align="center">
  <img src="docs/screenshots/setup.png" width="700" alt="Stillkey vault setup with the dark theme and animated lock dial">

  <h1>Stillkey</h1>
  <p><strong>An offline password vault for Windows.</strong></p>
  <p>KeePass-compatible storage, separate vaults, and encrypted QR handoff.</p>
  <p><a href="https://github.com/Spaceman582/Stillkey/releases/tag/v0.1.0"><strong>Download for Windows</strong></a> · <a href="#build-from-source">Build from source</a> · <a href="#security-and-limitations">Security and limitations</a></p>
</div>

## Screenshots

| Dark theme | Light theme |
| --- | --- |
| ![Open demo vault in the dark theme](docs/screenshots/vault-dark.png) | ![Open demo vault in the light theme](docs/screenshots/vault-light.png) |

The screenshots use fictional accounts in a disposable vault.

## Download and run

1. Download **Stillkey-Windows-x64.zip** from [Releases](https://github.com/Spaceman582/Stillkey/releases).
2. Extract the entire archive and open **Stillkey.exe**. Keep the **_internal** folder beside it. The portable Windows x64 build includes Python and Qt.
3. Create a vault with a unique master passphrase. Keep a recovery copy of the passphrase and a separate encrypted backup. Stillkey cannot reset a forgotten passphrase.

The first release is an unsigned preview. Start with disposable credentials. Choose **Light**, **Dark**, or **System** from the sign-in screen or under **Vault settings → Appearance**.

## What you can do

| Feature | How it works |
| --- | --- |
| Keep logins offline | Entries live in a local KDBX 4 vault encrypted with AES-256 and Argon2id. |
| Organize separate vaults | Each vault has its own passphrase, backup, sync history, and optional USB pairing. |
| Import browser passwords | Review CSV imports from Chrome, Edge, Brave, Firefox, or Safari. The importer supports logins and notes. |
| Lock the vault | Press **Ctrl+L**, minimize the window, or leave it idle for three minutes. **Ctrl+F** opens search. |
| Exchange a vault with Android | Sync manually through a shared folder and a compatible KDBX 4 client such as [Keepass2Android](https://github.com/PhilippC/keepass2android). |
| Share one password via QR | Open the bundled **Receive.html** in a compatible phone browser and supply the separate code shown in Stillkey. |
| Unlock with a paired USB drive | Enroll a dedicated removable drive and insert it when prompted. Windows DPAPI binds the pairing to the current Windows user and vault. |

## Using Stillkey

<details>
<summary>Back up, restore, or create a separate vault</summary>

Use **Vault settings** to save an encrypted copy and verify it in a compatible KDBX client. The main database is at <code>%LOCALAPPDATA%\Stillkey\vault.kdbx</code>. Additional vaults are stored under <code>vaults</code> in the same data directory. Each vault keeps one previous transaction. Deleted entries can be recovered from the KDBX recycle bin with a compatible client.

To restore, close Stillkey, preserve its current data directory separately, then start with an empty data directory and choose **Restore from a backup**. Stillkey checks the selected backup before copying it. Keep older copies encrypted. After a password change they retain the old password.

Choose **Create new vault** on the locked screen to start fresh. The existing vault remains accessible through the vault selector with its original passphrase or a previously paired key. Vault names are visible on the locked screen.

</details>

<details>
<summary>Import CSV or exchange KDBX with Android</summary>

Preview a browser CSV with **Import CSV** and verify the imported entries. Exports contain plaintext passwords. Keep the export private, then remove it when finished.

For Android, use **Android sync** and choose an empty exchange folder for each vault. Open the exchanged <code>Stillkey.kdbx</code> in a compatible KDBX 4 client. Keep the same passphrase, AES-256, and Argon2id settings. Close the phone database and wait for any file transport to finish before syncing on Windows. The app preserves both files if both devices changed them. Back them up before merging offline. Stillkey has no built-in network transport.

</details>

<details>
<summary>Transfer a password by QR</summary>

Copy **Receive.html** to the phone through a trusted channel and open it in a browser with Web Crypto support. Use its photo input where supported, or paste the complete <code>SK1.</code> packet from a trusted offline QR reader. Keep the separate five-group code out of the scan, and enter it manually. The supplied reader checks a 120-second expiry and clears the displayed password after 20 seconds. A captured packet and code can still be decrypted outside that reader.

</details>

<details>
<summary>Enroll or remove a USB key</summary>

Unlock the intended vault and choose **Vault settings → Create physical key**. Use a spare drive and back up its files first. Enrollment opens the native Windows Format dialog and formatting erases the selected volume. Recheck the drive letter, label, and size before confirming in Windows.

At sign-in, choose the vault and insert its paired drive. Reinsert it if already connected. Removing the key locks a USB-unlocked session. Remove a pairing from **Vault settings** or change the master passphrase. Keep the passphrase for recovery. The drive provides an alternative way to unlock the vault and can be copied by someone with access to the token and matching volume metadata.

</details>

## Build from source

Use Windows x64, Python 3.13, and the ModernQt wheel attached to the [first release](https://github.com/Spaceman582/Stillkey/releases/tag/v0.1.0). Run the following in PowerShell from the checkout.

```powershell
py -3.13 -m venv .venv
.\.venv\Scripts\python.exe -m pip install "https://github.com/Spaceman582/Stillkey/releases/download/v0.1.0/modernqt-0.1.0-py3-none-win_amd64.whl"
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m unittest -v
.\.venv\Scripts\python.exe check_ui.py
.\build.ps1
.\.venv\Scripts\python.exe check_windows.py
```

The build produces <code>dist/Stillkey/Stillkey.exe</code>. The QR interoperability test uses Node.js for Web Crypto. The UI and packaged-app checks create temporary profiles with synthetic credentials.

## Security and limitations

Stillkey is designed to protect a locked vault file copied off disk. An unlocked vault exposes decrypted information to the running app and potentially to other privileged software. Clipboard and screen-capture protections depend on Windows and other software. Use a trusted device and keep an independent encrypted backup.

This preview has had no independent security review. USB enrollment was tested with simulated removable drives and real Windows DPAPI. Native USB formatting and Android round trips still need disposable-hardware testing.

## License

Stillkey is licensed under [GPL-3.0-only](LICENSE). The release includes [dependency notices](docs/third-party.md) and a companion dependency-source archive. Third-party components retain their own licenses.
