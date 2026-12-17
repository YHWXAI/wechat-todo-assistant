#!/usr/bin/env python3
"""Verify an Android release or send it directly from the release Mac to production."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import shlex
import socket
import subprocess
import tempfile
import time
from urllib.request import Request, urlopen

tools = runpy.run_path(str(Path(__file__).with_name('prepare-update.py')))
ASSET = tools['ASSET']
HOST = 'todo-api.yhwxai1.com'
ORIGIN = 'https://' + HOST + '/updates/'
LIMIT = 64 * 1024 * 1024

# The only payload on stdin is the already signed APK. SSH handles authentication.
REMOTE = r"""
from pathlib import Path
import fcntl, hashlib, json, os, sys, tempfile
site = Path('/srv/hedgetodo-updates')
before, after, asset = json.loads(sys.argv[1])
index = site / 'updates.json'
lock = os.open(site, os.O_RDONLY | os.O_DIRECTORY)
fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
def check():
    if index.is_symlink() or json.loads(index.read_bytes()) != before:
        raise SystemExit('Live manifest changed. Recheck before retrying.')

def verify(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size != after['size']:
        raise SystemExit('Invalid APK size or path')
    if 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest() != after['digest']:
        raise SystemExit('APK digest mismatch')

check()
directory = site / after['version']
if directory.is_symlink():
    raise SystemExit('Unexpected version symlink')
directory.mkdir(mode=0o755, exist_ok=True)
target = directory / asset
with tempfile.NamedTemporaryFile(dir=directory, prefix='.direct-') as staged:
    left = after['size']
    while left:
        block = sys.stdin.buffer.read(min(131072, left))
        if not block:
            raise SystemExit('Incomplete transfer')
        staged.write(block)
        left -= len(block)
    if sys.stdin.buffer.read(1):
        raise SystemExit('Extra data')
    staged.flush()
    os.fsync(staged.fileno())
    verify(Path(staged.name))
    check()
    os.fchmod(staged.fileno(), 0o644)
    try:
        os.link(staged.name, target)
    except FileExistsError:
        pass  # A previous interrupted release may already have the identical APK.
    verify(target)

with tempfile.NamedTemporaryFile(dir=site, prefix='.manifest-', delete=False) as out:
    p = Path(out.name)
    try:
        out.write((json.dumps(after, separators=(',', ':')) + '\n').encode())
        out.flush()
        os.fsync(out.fileno())
        os.fchmod(out.fileno(), 0o644)
        check()
        os.replace(p, index)
    finally:
        if p.exists():
            p.unlink()
"""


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


def check_live(expected, folder):
    if manifest() != expected:
        raise ValueError('Production manifest differs from candidate')
    downloaded = folder / ASSET
    downloaded.write_bytes(fetch(expected['version'] + '/' + ASSET, expected['size']))
    code, actual = package(downloaded)
    if actual != expected:
        raise ValueError('Production APK differs from manifest')
    return code


def check_target(target):
    match = re.fullmatch(r'[a-z_][a-z0-9_-]*@(\d+\.\d+\.\d+\.\d+)', target)
    if not match or socket.gethostbyname_ex(HOST)[2] != [match[1]]:
        raise ValueError('Check SSH target against the production host and local project rules')


def publish(apk, target=None):
    code, after = package(apk)
    before = manifest()
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        if target and before != after:
            check_target(target)
            old_code = check_live(before, folder)
            if code <= old_code or version_key(after) <= version_key(before):
                raise ValueError('Both versionCode and versionName must increase')
            args = json.dumps([before, after, ASSET])
            cmd = 'python3 -c ' + shlex.quote(REMOTE) + ' ' + shlex.quote(args)
            with apk.open('rb') as stream:
                subprocess.run(['ssh', '-T', '-o', 'StrictHostKeyChecking=yes', '-o', 'ConnectTimeout=12',
                                '-o', 'ServerAliveInterval=20', target, cmd], stdin=stream, check=True)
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
    options = parser.parse_args()
    publish(options.apk, options.publish)
