#!/usr/bin/env python3
"""Exercise the production upload checks in a disposable local directory, without SSH."""
import hashlib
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
before = {'version': 'v1.0.0'}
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

    def send(self, data, ok=False):
        program = release['REMOTE'].replace("Path('/srv/hedgetodo-updates')", f"Path({str(self.root)!r})")
        self.assertNotIn('/srv/hedgetodo-updates', program)
        result = subprocess.run([sys.executable, '-c', program, json.dumps([before, after, asset])],
                                cwd=self.root, input=data, capture_output=True)
        self.assertEqual(result.returncode == 0, ok, result.stderr)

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
