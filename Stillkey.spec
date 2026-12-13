# -*- mode: python ; coding: utf-8 -*-
from PyInstaller.utils.hooks import collect_data_files
from PyInstaller.utils.hooks import copy_metadata
from importlib.metadata import distribution
from pathlib import Path
import sys

datas = [('Stillkey.ico', '.'), ('*.qml', '.')]
datas += collect_data_files('pykeepass')
datas += copy_metadata('pykeepass')
for dep in ('pykeepass','modernqt','segno','pycryptodomex','argon2-cffi','argon2-cffi-bindings',
            'lxml','construct','cffi','pycparser','pyotp','setuptools','importlib-metadata','zipp',
            'PySide6-Essentials','shiboken6'):
    pkg = distribution(dep)
    for path in pkg.files or []:
        if '.dist-info' in str(path) and path.name.lower().startswith(('license','copying','notice')):
            # Vendored packages can all have a file named LICENSE.
            dest = Path('licenses') / dep
            if '_vendor' in path.parts:
                dest /= path.parent
            datas.append((str(pkg.locate_file(path)), str(dest)))
datas.append((str(Path(sys.base_prefix) / 'LICENSE.txt'), 'licenses/Python'))


a = Analysis(
    ['main.py'],
    pathex=[],
    binaries=[],
    datas=datas,
    hiddenimports=['PySide6.QtQuickControls2', 'PySide6.QtQuick'],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=['tkinter', 'numpy', 'matplotlib', 'IPython', 'PIL', 'cryptography'],
    noarchive=False,
    optimize=0,
)
# PyInstaller follows every installed QML plugin, including Chromium. Keep
# the desktop controls, dialogs and dependencies used by this application.
def desktop(entry):
    dest = entry[0].replace(chr(92), '/')
    if not dest.startswith('PySide6/'):
        return True
    if dest.startswith('PySide6/qml/'):
        rel = dest[len('PySide6/qml/'):]
        if rel.endswith('.qmltypes') or '/designer/' in rel:
            return False
        if rel.startswith('QtQuick/'):
            parts = rel.split('/')
            return len(parts) == 2 or parts[1] in {
                'Controls', 'Dialogs', 'Effects', 'Layouts', 'Templates',
                'NativeStyle', 'Shapes', 'Window'
            }
        return rel.startswith(('QtQml/', 'QtCore/', 'Qt/labs/folderlistmodel/'))
    if dest.startswith('PySide6/plugins/'):
        return dest.startswith(('PySide6/plugins/platforms/', 'PySide6/plugins/imageformats/',
                                'PySide6/plugins/iconengines/')) and not dest.endswith('qpdf.dll')
    if dest.startswith('PySide6/Qt6'):
        mod = dest[len('PySide6/Qt6'):-4]
        return mod.startswith(('Qml','QuickControls2','QuickDialogs2')) or mod in {
            'Core','Gui','Network','OpenGL','OpenGLWidgets','Quick','QuickEffects',
            'QuickLayouts','QuickShapes','QuickTemplates2','Svg','Widgets','LabsFolderListModel',
            'Sql','ShaderTools','Concurrent'
        }
    return True

a.binaries = list(filter(desktop, a.binaries))
a.datas = list(filter(desktop, a.datas))
pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name='Stillkey',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    console=False,
    disable_windowed_traceback=True,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=['Stillkey.ico'],
)
coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=True,
    upx_exclude=[],
    name='Stillkey',
)
