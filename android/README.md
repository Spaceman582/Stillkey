# Stillkey Android checks

Run tests on a disposable Android 11+ test profile. The debug test suite creates synthetic vaults, draws its own test views into the debug cache and may uninstall the debug application. Keep personal data out of the debug package. No signing key is required for debug builds.

With a configured desktop Python environment, run from the project root in PowerShell.

```powershell
New-Item -ItemType Directory -Force android/build/interop
.venv/Scripts/python.exe -c "import test_siteicons as t, tempfile, pathlib; d=tempfile.TemporaryDirectory(); v=t.fixture(d.name); pathlib.Path('android/build/interop/desktop.kdbx').write_bytes(v.raw)"
android/gradlew.bat -p android connectedDebugAndroidTest
```

The desktop fixture is optional and contains only generated data. The exchange test skips if it is absent. The instrumentation suite also checks user flows, both palettes, dial timing, portrait mode, screen protection, password verification, stale writes, CSV handling and QR encryption.

For an interactive check, build and install both debug APKs manually. Only use the network test with permission to contact github.com for its public favicon. The biometric test requests two physical touches, verifies the decrypted synthetic entry and revokes its temporary pairing.

```powershell
android/gradlew.bat -p android assembleDebug assembleDebugAndroidTest
adb install -r -t android/build/outputs/apk/debug/Stillkey-debug.apk
adb install -r -t android/build/outputs/apk/androidTest/debug/Stillkey-debug-androidTest.apk
adb shell am instrument -w -e network yes -e class io.stillkey.VaultTest io.stillkey.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e touch yes -e class io.stillkey.TouchTest io.stillkey.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The debug app cache contains the synthetic new.kdbx, return.kdbx and optional icon.kdbx outputs. Use the fixture passphrase from test_siteicons.py to verify these with the desktop client. No real vault is required.
