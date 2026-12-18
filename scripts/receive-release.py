"""Fixed SSH receiver. Run as the unprivileged Android publisher only."""
from pathlib import Path
import fcntl, hashlib, json, os, re, sys, tempfile

site = Path('/srv/hedgetodo-updates')
asset = 'WeChatTodo-debug.apk'
index = site / 'updates.json'


def tag(value):
    if not isinstance(value, str) or not re.fullmatch(r'v[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}', value):
        raise SystemExit('Invalid version')
    return tuple(map(int, value[1:].split('.')))


def size_digest(info, limit):
    if (type(info['size']) is not int or not 0 < info['size'] <= limit
            or not re.fullmatch('sha256:[0-9a-f]{64}', info['digest'])):
        raise SystemExit('Invalid length or digest')


def read_header():
    action = os.getenv('SSH_ORIGINAL_COMMAND')
    if action == 'hedge-check-v1':
        if not index.is_file() or index.is_symlink() or not os.access(site, os.W_OK | os.X_OK):
            raise SystemExit('Missing update directory permissions')
        print('hedge-ready', json.loads(index.read_bytes())['version'])
        sys.exit(0)
    if action != 'hedge-publish-v1':
        raise SystemExit('Only Android release uploads are supported')
    line = sys.stdin.buffer.readline(8193)
    if len(line) > 8192 or not line.endswith(b'\n'):
        raise SystemExit('Invalid publication header')
    before, after = json.loads(line)
    if (set(after) - {'version','size','digest','patches'} or tag(after['version']) <= tag(before['version'])
            or len(json.dumps(after).encode()) >= 4096):
        raise SystemExit('Invalid or non-increasing release')
    size_digest(after, 64 * 1024 * 1024)
    bases = {before['version']: before['digest']}
    for item in before.get('patches', []):
        bases[item['from']] = item['base']
    patches = after.get('patches', [])
    if not isinstance(patches, list) or len(patches) > 3:
        raise SystemExit('Invalid patch list')
    for item in patches:
        if (set(item) != {'from','base','size','digest'} or tag(item['from']) >= tag(after['version'])
                or bases.pop(item['from'], None) != item['base'] or not item['base']):
            raise SystemExit('Invalid or duplicate patch source')
        size_digest(item, after['size'] - 1)
    return before, after


before, after = read_header()
os.umask(0o022)
lock = os.open(site, os.O_RDONLY | os.O_DIRECTORY)
fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)


def check():
    if index.is_symlink() or json.loads(index.read_bytes()) != before:
        raise SystemExit('Live manifest changed. Recheck before retrying.')

def verify(path, info):
    if path.is_symlink() or not path.is_file() or path.stat().st_size != info['size']:
        raise SystemExit('Invalid APK size or path')
    if 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest() != info['digest']:
        raise SystemExit('APK digest mismatch')

check()
directory = site / after['version']
if directory.is_symlink():
    raise SystemExit('Unexpected version symlink')
directory.mkdir(mode=0o755, exist_ok=True)
artifacts = [(asset, after)] + [('from-' + p['from'] + '.hdp', p) for p in after.get('patches', [])]
for number, (name, info) in enumerate(artifacts):
    if Path(name).name != name:
        raise SystemExit('Unexpected path')
    target = directory / name
    with tempfile.NamedTemporaryFile(dir=directory, prefix='.direct-') as staged:
        left = info['size']
        while left:
            block = sys.stdin.buffer.read(min(131072, left))
            if not block:
                raise SystemExit('Incomplete transfer')
            staged.write(block)
            left -= len(block)
        if number == len(artifacts) - 1 and sys.stdin.buffer.read(1):
            raise SystemExit('Extra data')
        staged.flush()
        os.fsync(staged.fileno())
        verify(Path(staged.name), info)
        check()
        os.fchmod(staged.fileno(), 0o644)
        try:
            os.link(staged.name, target)
        except FileExistsError:
            pass  # Only accept a byte-identical retry.
        verify(target, info)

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
