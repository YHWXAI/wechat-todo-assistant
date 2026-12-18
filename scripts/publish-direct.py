#!/usr/bin/env python3
"""Verify an Android release or send it directly from the release Mac to production."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import socket
import subprocess
import tempfile
import time
from urllib.request import Request, urlopen

tools = runpy.run_path(str(Path(__file__).with_name('prepare-update.py')))
delta = runpy.run_path(str(Path(__file__).with_name('apk-delta.py')))
ASSET = tools['ASSET']
ARCHIVE = Path(__file__).resolve().parents[1] / '.android-tools/candidates'
MAX_BASES = 3
HOST = 'todo-api.yhwxai1.com'
ORIGIN = 'https://' + HOST + '/updates/'
LIMIT = 64 * 1024 * 1024

KEY = Path.home() / '.ssh/hedgetodo-publish'
REMOTE = Path(__file__).with_name('receive-release.py').read_text()


def connection(target):
    check_target(target)
    if not target.startswith('hedge-publish@'):
        raise ValueError('Use the dedicated hedge-publish account')
    return ['ssh', '-F', '/dev/null', '-T', '-i', str(KEY), '-o', 'IdentitiesOnly=yes',
            '-o', 'BatchMode=yes', '-o', 'StrictHostKeyChecking=yes', '-o', 'ConnectTimeout=12',
            '-o', 'ServerAliveInterval=20', target]


def ready(target, expected):
    result = subprocess.check_output(connection(target) + ['hedge-check-v1'], text=True, timeout=25)
    if result.strip() != 'hedge-ready ' + expected['version']:
        raise ValueError('SSH receiver and public manifest are inconsistent')


def fetch(suffix, limit):
    url = ORIGIN + suffix
    request = Request(url, headers={'User-Agent': 'WeChatTodo-Android', 'Cache-Control': 'no-store'})
    with urlopen(request, timeout=25) as response:
        if response.status != 200 or response.url != url:
            raise ValueError('Unexpected response or redirect')
        data = response.read(limit + 1)
    if len(data) > limit:
        raise ValueError('Response too large')
    return data


def manifest():
    m = json.loads(fetch('updates.json?check=' + str(time.time_ns()), 4096))
    if (not re.fullmatch(r'v\d+\.\d+\.\d+', m['version']) or type(m['size']) is not int
            or not 0 < m['size'] <= LIMIT or not re.fullmatch('sha256:[0-9a-f]{64}', m['digest'])):
        raise ValueError('Invalid production manifest')
    patches = m.get('patches', [])
    if not isinstance(patches, list) or len(patches) > MAX_BASES:
        raise ValueError('Invalid update patches')
    for item in patches:
        if (not re.fullmatch(r'v\d+\.\d+\.\d+', item['from']) or type(item['size']) is not int
                or not 0 < item['size'] < m['size']
                or not all(re.fullmatch('sha256:[0-9a-f]{64}', item[k]) for k in ('digest', 'base'))):
            raise ValueError('Invalid patch metadata')
    return m


def package(apk):
    sdk = Path(os.environ['ANDROID_HOME']) / 'build-tools' / os.getenv('ANDROID_BUILD_TOOLS_VERSION', '35.0.0')
    if not 0 < apk.stat().st_size <= LIMIT:
        raise ValueError('Invalid APK size')
    tools['require_release'](sdk / 'aapt', apk)
    tools['certificate'](sdk / 'apksigner', apk)
    code, version = tools['package_info'](sdk / 'aapt', apk)
    data = apk.read_bytes()
    return code, dict(version='v' + version, size=len(data),
                      digest='sha256:' + hashlib.sha256(data).hexdigest())


def sha(data):
    return 'sha256:' + hashlib.sha256(data).hexdigest()


def full_info(m):
    return {k: m[k] for k in ('version', 'size', 'digest')}


def check_range(suffix, data):
    start = len(data) // 2
    end = min(start + 4095, len(data) - 1)
    url = ORIGIN + suffix
    request = Request(url, headers={'User-Agent': 'WeChatTodo-Android', 'Accept-Encoding': 'identity',
                                    'Range': f'bytes={start}-{end}'})
    with urlopen(request, timeout=25) as response:
        if (response.status != 206 or response.url != url
                or response.headers.get('Content-Range') != f'bytes {start}-{end}/{len(data)}'
                or response.read(end - start + 2) != data[start:end+1]):
            raise ValueError('Production server did not return the correct byte range')


def check_live(expected, folder, verify_patches=True):
    if manifest() != expected:
        raise ValueError('Production manifest differs from candidate')
    downloaded = folder / ASSET
    downloaded.write_bytes(fetch(expected['version'] + '/' + ASSET, expected['size']))
    code, actual = package(downloaded)
    if actual != full_info(expected):
        raise ValueError('Production APK differs from manifest')
    if verify_patches:
        check_range(expected['version'] + '/' + ASSET, downloaded.read_bytes())
        for item in expected.get('patches', []):
            suffix = expected['version'] + '/from-' + item['from'] + '.hdp'
            data = fetch(suffix, item['size'])
            if len(data) != item['size'] or sha(data) != item['digest']:
                raise ValueError('Production patch differs from manifest')
            check_range(suffix, data)
            base = ARCHIVE / ('HedgeTodo-' + item['from'] + '.apk')
            if base.is_file() and sha(base.read_bytes()) == item['base']:
                rebuilt = delta['rebuild'](base.read_bytes(), data, expected['size'])
                if rebuilt != downloaded.read_bytes():
                    raise ValueError('Production delta did not reproduce the signed APK')
    return code


def check_target(target):
    match = re.fullmatch(r'[a-z_][a-z0-9_-]*@(\d+\.\d+\.\d+\.\d+)', target)
    if not match or socket.gethostbyname_ex(HOST)[2] != [match[1]]:
        raise ValueError('Check SSH target against the production host and local project rules')


def bundle(apk, folder, bases):
    code, after = package(apk)
    target = apk.read_bytes()
    if sha(target) != after['digest']:
        raise ValueError('Candidate changed during packaging')
    artifacts = {ASSET: target}
    for path in bases:
        old_code, old = package(path)
        if code <= old_code or version_key(after) <= version_key(old):
            raise ValueError('Both versionCode and versionName must increase')
        name = 'from-' + old['version'] + '.hdp'
        if name in artifacts or len(artifacts) > MAX_BASES:
            raise ValueError('Supply up to three distinct older versions')
        base = path.read_bytes()
        if sha(base) != old['digest']:
            raise ValueError('Base changed during packaging')
        patch = delta['encode'](base, target)
        if patch:
            after.setdefault('patches', []).append({
                'from': old['version'], 'base': old['digest'], 'size': len(patch), 'digest': sha(patch)})
            artifacts[name] = patch
    index = json.dumps(after, separators=(',', ':')) + '\n'
    if len(index.encode()) > 4096:
        raise ValueError('Manifest too large for legacy clients')
    directory = folder / after['version']
    directory.mkdir(parents=True)
    for name, data in artifacts.items():
        (directory / name).write_bytes(data)
    with (folder / 'updates.json').open('x') as out:
        out.write(index)
    return after


def recent_bases(before, live):
    # Only reuse older local archives known to the live channel. No extra production downloads.
    result = [live]
    for item in before.get('patches', []):
        path = ARCHIVE / ('HedgeTodo-' + item['from'] + '.apk')
        if len(result) < MAX_BASES and path.is_file() and sha(path.read_bytes()) == item['base']:
            result.append(path)
    return result


def upload(target, before, after, folder):
    directory = folder / after['version']
    names = [ASSET] + ['from-' + item['from'] + '.hdp' for item in after.get('patches', [])]
    with tempfile.TemporaryFile(dir=folder) as stream:
        stream.write((json.dumps([before, after], separators=(',', ':')) + '\n').encode())
        for name in names:
            stream.write((directory / name).read_bytes())
        stream.seek(0)
        subprocess.run(connection(target) + ['hedge-publish-v1'], stdin=stream, check=True)


def publish(apk, target=None, export=None):
    code, expected = package(apk)
    before = manifest()
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        after = before
        if full_info(before) != expected:
            if not target and not export:
                raise ValueError('Production manifest differs from candidate')
            if target:
                ready(target, before)
            # Avoid a redundant 33 MB download on a slow server when the signed archive matches.
            cached = ARCHIVE / ('HedgeTodo-' + before['version'] + '.apk')
            if cached.is_file() and package(cached)[1] == full_info(before):
                (folder / ASSET).write_bytes(cached.read_bytes())
            else:
                check_live(before, folder, verify_patches=False)
            output = export or folder
            after = bundle(apk, output, recent_bases(before, folder / ASSET))
            if full_info(after) != expected:
                raise ValueError('Candidate changed before transfer')
            if export:
                print('Prepared for direct upload:', after)
                return
            upload(target, before, after, output)
        if check_live(after, folder) != code or (folder / ASSET).read_bytes() != apk.read_bytes():
            raise ValueError('Public download differs from tested APK')
        print('Verified direct production release:', code, after)


def version_key(m):
    return tuple(map(int, m['version'][1:].split('.')))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    action = parser.add_mutually_exclusive_group(required=True)
    action.add_argument('--verify-only', action='store_true', help='check the public download without writing')
    action.add_argument('--publish', metavar='USER@IP', help='upload only to the verified production server')
    action.add_argument('--bundle', type=Path, help='prepare a local directory for direct panel upload')
    parser.add_argument('--base-apk', action='append', type=Path, help='offline test base for --bundle only')
    options = parser.parse_args()
    if options.base_apk:
        if not options.bundle:
            parser.error('--base-apk is for offline --bundle tests only')
        print('Offline test bundle:', bundle(options.apk, options.bundle, options.base_apk))
    else:
        publish(options.apk, options.publish, options.bundle)
