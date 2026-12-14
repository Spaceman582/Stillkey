$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$python = '.\.venv\Scripts\python.exe'
& $python icon.py
if ($LASTEXITCODE) {throw 'Icon generation failed'}
& $python -m PyInstaller --noconfirm Stillkey.spec
if ($LASTEXITCODE) {throw 'Build failed'}
Copy-Item -LiteralPath Receive.html, README.md, LICENSE -Destination dist/Stillkey/
$screenshots = 'docs/screenshots/setup.png', 'docs/screenshots/vault-dark.png', 'docs/screenshots/vault-light.png'
New-Item -ItemType Directory -Force dist/Stillkey/docs/screenshots | Out-Null
Copy-Item -LiteralPath docs/third-party.md -Destination dist/Stillkey/docs/
Copy-Item -LiteralPath $screenshots -Destination dist/Stillkey/docs/screenshots/
Copy-Item -Path docs/screenshots/android-*.png -Destination dist/Stillkey/docs/screenshots/
New-Item -ItemType Directory -Force dist/Stillkey/android | Out-Null
Copy-Item -LiteralPath android/README.md -Destination dist/Stillkey/android/
