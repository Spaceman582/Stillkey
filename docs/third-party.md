# Third-party components

The Stillkey Windows preview uses the dependencies listed below. License texts supplied by the Python distributions are collected under `_internal/licenses` in the Windows ZIP.

| Component | Version | License and provenance |
| --- | --- | --- |
| Qt runtime, Qt for Python (PySide6 Essentials and Shiboken) | 6.11.1 | LGPL-3.0-only. See the [Qt 6.11 licensing documentation](https://doc.qt.io/qt-6.11/licensing.html) and the license texts in the Windows ZIP. |
| ModernQt | 0.1.0 | MIT. The release includes the Windows wheel and its runtime and build source. |
| PyKeePass | 4.2.0 | GPL-3.0. See the [PyKeePass distribution](https://pypi.org/project/pykeepass/4.2.0/). The bundled `blank_database.kdbx` comes from this dependency and is an empty template. |
| PyInstaller | 6.22.3 | GPL with a bootloader exception. See the [PyInstaller license](https://pyinstaller.org/en/v6.22.3/license.html). |

Find the application source in the [v0.1.0 tag](https://github.com/Spaceman582/Stillkey/tree/v0.1.0) and the corresponding dependency source in `Stillkey-Dependency-Sources.zip` on the [same release](https://github.com/Spaceman582/Stillkey/releases/tag/v0.1.0). Both downloads are available through GitHub Releases. Other bundled packages retain their upstream licenses. For Qt's software OpenGL driver, see the [Mesa llvmpipe attribution](https://doc.qt.io/qt-6.11/qt-attribution-llvmpipe.html).

Qt DLLs, PySide6 modules, Shiboken, and the ModernQt module are loaded from `_internal`. To use an ABI-compatible modified build, extract a fresh copy of the Windows archive and replace the matching DLLs, extension modules, or QML plug-ins in that copy, keeping their directory layout. Start `Stillkey.exe` from that directory. The source archive includes the Qt and PySide build instructions and the scripts needed to rebuild the ModernQt wheel. The [Stillkey build instructions](../README.md#build-from-source) show how to rebuild the whole application with a replacement wheel.

## Android source build

The Android module uses Kotpass 0.13.0 (MIT), Argon2Kt 1.6.0 (MIT), OkHttp 4.12.0, ZXing Core 3.5.3 and Apache Commons CSV 1.10.0 (Apache-2.0). See the [dependency declarations](../android/build.gradle.kts) and the resolved Gradle dependency report for transitive packages. The Gradle wrapper is distributed under Apache-2.0. The independent Android build is outside the Windows v0.1.0 release archive.
