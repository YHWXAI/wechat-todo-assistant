#!/usr/bin/env python3
"""One-time provisioning on the designated production server. No APK is uploaded here."""
from pathlib import Path
import base64
import re
import runpy
import subprocess
import sys

release = runpy.run_path(str(Path(__file__).with_name('publish-direct.py')))
install = r"""
set -eu
account=hedge-publish
home=/home/hedge-publish
site=/srv/hedgetodo-updates
test "$(id -u)" = 0
test -d "$site" && test ! -L "$site" && test -f "$site/updates.json" || exit 1
command -v setfacl >/dev/null || { echo 'Missing setfacl. No changes made.'; exit 1; }
test -x /usr/bin/python3
if id "$account" >/dev/null 2>&1 || test -e "$home" || test -L "$home"; then
    echo 'Publisher account or home already exists. Inspect it before provisioning.'
    exit 1
fi
umask 022
useradd --system --no-create-home --home-dir "$home" --shell /bin/sh --user-group "$account"
install -d -o root -g root -m 755 "$home" "$home/.ssh"
base64 -d > "$home/receive.py" <<'RECEIVER'
__RECEIVER__
RECEIVER
chmod 644 "$home/receive.py"
setfacl -m "u:$account:rwx" "$site"
runuser -u "$account" -- env SSH_ORIGINAL_COMMAND=hedge-check-v1 /usr/bin/python3 -I "$home/receive.py"
printf '%s\n' 'restrict,command="/usr/bin/python3 -I /home/hedge-publish/receive.py" __PUBLIC_KEY__' > "$home/.ssh/authorized_keys"
chmod 644 "$home/.ssh/authorized_keys"
if command -v restorecon >/dev/null; then restorecon -R "$home"; fi
echo 'Publisher provisioned.'
"""


def setup(admin):
    release['check_target'](admin)
    if not admin.startswith('root@'):
        raise ValueError('This one-time setup requires a server administrator')
    before = release['manifest']()
    key = release['KEY']
    key.parent.mkdir(mode=0o700, exist_ok=True)
    if not key.exists():
        subprocess.run(['ssh-keygen', '-q', '-t', 'ed25519', '-N', '', '-C', 'hedgetodo-publish',
                        '-f', str(key)], check=True)
    if key.is_symlink() or key.stat().st_mode & 0o077:
        raise ValueError('Publisher key must be private to this local user')
    public = subprocess.check_output(['ssh-keygen', '-y', '-f', str(key)], text=True).split()
    if public[0] != 'ssh-ed25519' or not re.fullmatch('[a-zA-Z0-9+/=]+', public[1]):
        raise ValueError('Invalid publisher public key')
    script = install.replace('__RECEIVER__', base64.b64encode(release['REMOTE'].encode()).decode())
    script = script.replace('__PUBLIC_KEY__', ' '.join(public[:2]) + ' hedgetodo-publish')
    print('首次配置刺猬待办专用发布账号。请在下方输入一次 SSH 密码并回车，输入时不会显示字符。', flush=True)
    subprocess.run(['ssh', '-F', '/dev/null', '-T', '-o', 'StrictHostKeyChecking=yes',
                    '-o', 'ConnectTimeout=12', admin, 'sh -se'], input=script.encode(), check=True)
    release['ready']('hedge-publish@' + admin.split('@')[1], before)
    print('已验证专用发布连接，以后发布无需输入管理员密码。')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit('Usage: setup-publisher.py root@PRODUCTION_IP')
    setup(sys.argv[1])
