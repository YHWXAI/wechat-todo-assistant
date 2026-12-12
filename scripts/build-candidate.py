"""Build one signed Android candidate for device testing and later publication."""
import fcntl
import hashlib
import os
from pathlib import Path
import re
import runpy
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[1]
release = runpy.run_path(str(root / 'scripts/prepare-update.py'))
tools = Path(os.environ['ANDROID_HOME']) / 'build-tools' / os.getenv('ANDROID_BUILD_TOOLS_VERSION', '35.0.0')
archive = root / '.android-tools/candidates'
archive.mkdir(parents=True, exist_ok=True)
config = root / 'app/build.gradle'


def build():
    original = config.read_text()
    code_match = re.search(r'(?m)^        versionCode (\d+)$', original)
    name_match = re.search(r"(?m)^        versionName '(\d+\.\d+\.\d+)'$", original)
    code = int(code_match[1]) + 1
    major, minor, patch = map(int, name_match[1].split('.'))
    version = f'{major}.{minor}.{patch + 1}'
    if len(sys.argv) > 1:
        version = sys.argv[1]
        if len(sys.argv) != 2 or not re.fullmatch(r'\d+\.\d+\.\d+', version) or tuple(map(int, version.split('.'))) <= (major, minor, patch):
            sys.exit('Supply one higher major.minor.patch version')
    target = archive / f'HedgeTodo-v{version}.apk'
    if target.exists():
        sys.exit(f'Already archived: {target}')
    updated = original.replace(code_match[0], f'        versionCode {code}').replace(
        name_match[0], f"        versionName '{version}'")
    key = Path(os.getenv('HEDGE_KEYSTORE', Path.home() / '.android/debug.keystore'))
    env = os.environ.copy()
    if 'HEDGE_KEYSTORE' not in env:
        env.setdefault('HEDGE_STORE_PASSWORD', 'android')
    env.setdefault('HEDGE_KEY_PASSWORD', env.get('HEDGE_STORE_PASSWORD', ''))
    config.write_text(updated)
    try:
        subprocess.run(['bash', 'gradlew', ':app:assembleRelease'], cwd=root, check=True)
        with tempfile.TemporaryDirectory(dir=archive) as tmp:
            apk = Path(tmp) / 'candidate.apk'
            subprocess.run([tools / 'apksigner', 'sign', '--ks', key,
                            '--ks-key-alias', env.get('HEDGE_KEY_ALIAS', 'androiddebugkey'),
                            '--ks-pass', 'env:HEDGE_STORE_PASSWORD', '--key-pass', 'env:HEDGE_KEY_PASSWORD',
                            '--out', apk, root / 'app/build/outputs/apk/release/app-release-unsigned.apk'],
                           env=env, check=True)
            release['certificate'](tools / 'apksigner', apk)
            release['require_release'](tools / 'aapt', apk)
            if release['package_info'](tools / 'aapt', apk) != (code, version):
                raise ValueError('Incorrect APK version')
            digest = hashlib.sha256(apk.read_bytes()).hexdigest()
            os.link(apk, target)
    except BaseException:
        if not target.exists() and config.read_text() == updated:
            config.write_text(original)
        raise
    print(f'{target}  versionCode={code}  sha256={digest}')


with (archive / 'build.lock').open('a') as lock:
    fcntl.flock(lock, fcntl.LOCK_EX)
    build()
