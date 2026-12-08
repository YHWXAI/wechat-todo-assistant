"""Check both build variants locally without loading signing secrets or publishing."""
import os
from pathlib import Path
import runpy

root = Path(__file__).resolve().parents[1]
guard = runpy.run_path(str(root / 'scripts/prepare-update.py'))['require_release']
aapt = Path(os.environ['ANDROID_HOME']) / 'build-tools/35.0.0/aapt'
build = root / 'app/build/outputs/apk'
guard(aapt, build / 'release/app-release-unsigned.apk')
try:
    guard(aapt, build / 'debug/app-debug.apk')
except ValueError as error:
    if 'debuggable' not in str(error):
        raise
else:
    raise AssertionError('Debug APK accepted')
print('PASS: Release accepted and Debug rejected by manifest gate')
