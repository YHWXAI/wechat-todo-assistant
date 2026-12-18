#!/usr/bin/env python3
"""Exercise the production upload checks in a disposable local directory, without SSH."""
import hashlib
import io
import os
import zipfile
import json
from pathlib import Path
import runpy
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch


release = runpy.run_path(str(Path(__file__).with_name('publish-direct.py')))
asset = release['ASSET']
payload = b'test package'
before = {'version': 'v1.0.0', 'size': 4, 'digest': release['sha'](b'base')}
after = {'version': 'v1.0.1', 'size': len(payload),
         'digest': 'sha256:' + hashlib.sha256(payload).hexdigest()}


class DirectPublishTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.index = self.root / 'updates.json'
        self.index.write_text(json.dumps(before))
        self.target = self.root / after['version'] / asset

    def send(self, data, ok=False, info=after, action='hedge-publish-v1'):
        program = release['REMOTE'].replace("Path('/srv/hedgetodo-updates')", f"Path({str(self.root)!r})")
        self.assertNotIn('/srv/hedgetodo-updates', program)
        header = (json.dumps([before, info]) + '\n').encode()
        result = subprocess.run([sys.executable, '-I', '-c', program],
                                env=dict(os.environ, SSH_ORIGINAL_COMMAND=action),
                                cwd=self.root, input=header+data, capture_output=True)
        self.assertEqual(result.returncode == 0, ok, result.stderr)

    def test_restricted_receiver(self):
        self.send(b'', ok=True, action='hedge-check-v1')
        for command in ('', 'shell', 'other'):
            self.send(payload, action=command)
        for version in ('../other', 'v1.0.0', 'v0.9.9', 'v1.0.1/other'):
            self.send(payload, info=dict(after, version=version))
        self.send(payload, info=dict(after, size=1 << 30))
        self.send(payload, info=dict(after, patches=[{'from':'v0.9.0','base':before['digest'],
                                                    'size':1,'digest':release['sha'](b'1')}]))
        self.assertEqual(list(self.root.iterdir()), [self.index])
        self.assertEqual(json.loads(self.index.read_bytes()), before)

    def test_incomplete_corrupt_or_overlong_transfer(self):
        for data in (payload[:-1], payload[:-1] + b'X', payload + b'X'):
            self.send(data)
            self.assertEqual(json.loads(self.index.read_bytes()), before)
            self.assertFalse(self.target.exists())

    def test_publish_and_stale_retry(self):
        self.send(payload, ok=True)
        self.send(payload)
        self.assertEqual(self.target.read_bytes(), payload)
        self.assertEqual(json.loads(self.index.read_bytes()), after)

    def test_resume_only_identical_file(self):
        self.target.parent.mkdir()
        self.target.write_bytes(b'other')
        self.send(payload)
        self.assertEqual(self.target.read_bytes(), b'other')
        self.assertEqual(json.loads(self.index.read_bytes()), before)
        self.target.write_bytes(payload)
        self.send(payload, ok=True)
        self.assertEqual(json.loads(self.index.read_bytes()), after)

    def test_manifest_waits_for_deltas(self):
        delta = b'patch'
        info = dict(after, patches=[{'from': 'v1.0.0', 'size': len(delta),
                                     'base': release['sha'](b'base'), 'digest': release['sha'](delta)}])
        patch_file = self.target.parent / 'from-v1.0.0.hdp'
        for bad in (b'', delta[:-1], b'other', delta+b'X'):
            self.send(payload+bad, info=info)
            self.assertFalse(patch_file.exists())
            self.assertEqual(json.loads(self.index.read_bytes()), before)
        self.send(payload+delta, ok=True, info=info)
        self.assertEqual(json.loads(self.index.read_bytes()), info)
        self.assertEqual(patch_file.read_bytes(), delta)
        self.assertEqual(self.target.read_bytes(), payload)
        self.assertEqual(release['full_info'](info), after)

    def test_compressed_entries_and_signing_bytes(self):
        def apk(suffix):
            buffer = io.BytesIO()
            with zipfile.ZipFile(buffer, 'w', compression=zipfile.ZIP_DEFLATED) as z:
                z.writestr('classes.dex', suffix)
                z.writestr('assets/dictation/model', bytes(range(256))*5000, compress_type=zipfile.ZIP_STORED)
            return buffer.getvalue() + suffix

        old = apk(b'old')
        new = apk(b'new signing data')
        codec = release['delta']
        data = codec['encode'](old, new)
        self.assertLess(len(data), len(new) // 10)
        self.assertEqual(codec['rebuild'](old, data, len(new)), new)
        self.assertRaises(ValueError, codec['rebuild'], old, data, len(new)-1)
        self.assertEqual(data, codec['encode'](old, new))

    def test_newer_version_preserved(self):
        newer = {'version': 'v2.0.0'}
        self.index.write_text(json.dumps(newer))
        self.send(payload)
        self.assertEqual(json.loads(self.index.read_bytes()), newer)
        self.assertFalse(self.target.exists())

    @patch('socket.gethostbyname_ex', return_value=('host', [], ['192.0.2.2']))
    def test_target_must_match(self, lookup):
        release['check_target']('user@192.0.2.2')
        for wrong in ('user@192.0.2.3', '-proxy@192.0.2.2', 'user@192.0.2.2;exit'):
            with self.assertRaises(ValueError):
                release['check_target'](wrong)


if __name__ == '__main__':
    unittest.main()
