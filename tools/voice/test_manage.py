"""Explicit GPU dependencies must not prevent automatic mode from preparing a model."""
import subprocess
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import patch, Mock
import manage

class DownloadDeviceTest(unittest.TestCase):
    def invoke(self, device, fail_gpu=False):
        calls=[]; download=Mock()
        def run(args, **_kwargs):
            calls.append(args)
            if fail_gpu and str(args[-1]).endswith('requirements-cuda.txt'):
                raise subprocess.CalledProcessError(1,args)
        root=Path(manage.__file__).resolve().parent
        with patch.object(sys,'argv',['manage.py','--engine','whisper','--model','base','--device',device]), \
             patch.object(sys,'prefix',str(root/'.runtime/venv')), \
             patch.object(manage.subprocess,'run',side_effect=run), \
             patch.dict(sys.modules,{'faster_whisper.utils':types.SimpleNamespace(download_model=download)}):
            if fail_gpu:
                with self.assertRaises(subprocess.CalledProcessError):manage.main()
            else:manage.main()
        return calls,download
    def test_auto_download_does_not_require_large_cuda_packages(self):
        calls,download=self.invoke('auto')
        self.assertFalse(any(str(c[-1]).endswith('requirements-cuda.txt')for c in calls))
        download.assert_called_once()
    def test_explicit_gpu_prepares_cuda_dependencies(self):
        calls,download=self.invoke('cuda')
        self.assertTrue(any(str(c[-1]).endswith('requirements-cuda.txt')for c in calls))
        download.assert_called_once()
    def test_explicit_gpu_failure_is_reported(self):
        _,download=self.invoke('cuda',True)
        download.assert_not_called()
