"""Model and device selection without downloads or model weights."""
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import patch
from recognizers import WhisperBackend

class ModelChoicesTest(unittest.TestCase):
    def create(self, device, gpu_count):
        calls = []
        fw = types.SimpleNamespace(WhisperModel=lambda *a, **kw: calls.append(kw) or types.SimpleNamespace(feature_extractor=types.SimpleNamespace(feature_size=80), encode=lambda _features: None))
        ct = types.SimpleNamespace(get_cuda_device_count=lambda: gpu_count)
        ort = types.SimpleNamespace(disable_telemetry_events=lambda: None)
        with patch.dict(sys.modules, {"faster_whisper": fw, "ctranslate2": ct, "onnxruntime": ort, "numpy": types.SimpleNamespace(zeros=lambda *_a, **_kw: None, float32=float)}):
            backend = WhisperBackend("base", Path("unused"), 2, False, 3, device)
        return backend, calls[0]
    def test_cpu_stays_cpu_with_a_gpu_available(self):
        b, args = self.create("cpu", 1)
        self.assertEqual("cpu", b.device)
        self.assertEqual("int8", args["compute_type"])
        self.assertTrue(args["local_files_only"])
    def test_auto_uses_cuda_when_available(self):
        b, args = self.create("auto", 1)
        self.assertEqual("cuda", b.device)
        self.assertEqual("float16", args["compute_type"])
    def test_auto_falls_back_to_cpu_without_gpu(self):
        b, _ = self.create("auto", 0)
        self.assertEqual("cpu", b.device)
    def test_auto_recovers_from_gpu_load_failure(self):
        calls = []
        def load(*_args, **kwargs):
            calls.append(kwargs["device"])
            if kwargs["device"] == "cuda": raise RuntimeError("GPU unavailable")
            return object()
        with patch.dict(sys.modules, {
            "faster_whisper": types.SimpleNamespace(WhisperModel=load),
            "ctranslate2": types.SimpleNamespace(get_cuda_device_count=lambda: 1),
            "onnxruntime": types.SimpleNamespace(disable_telemetry_events=lambda: None),
        }):
            backend = WhisperBackend("base", Path("unused"), 2, False, 3, "auto")
        self.assertEqual(["cuda", "cpu"], calls)
        self.assertEqual("cpu", backend.device)

    def test_auto_recovers_when_cuda_libraries_fail_during_warmup(self):
        calls=[]
        def load(*_args, **kwargs):
            calls.append(kwargs["device"])
            def encode(_features): raise RuntimeError("CUDA library missing")
            return types.SimpleNamespace(feature_extractor=types.SimpleNamespace(feature_size=80), encode=encode)
        with patch.dict(sys.modules, {
            "faster_whisper": types.SimpleNamespace(WhisperModel=load),
            "ctranslate2": types.SimpleNamespace(get_cuda_device_count=lambda: 1),
            "onnxruntime": types.SimpleNamespace(disable_telemetry_events=lambda: None),
            "numpy": types.SimpleNamespace(zeros=lambda *_a, **_kw: None, float32=float),
        }):
            backend=WhisperBackend("base",Path("unused"),2,False,3,"auto")
        self.assertEqual(["cuda","cpu"],calls)
        self.assertEqual("cpu",backend.device)

    def test_explicit_cuda_is_not_silently_ignored(self):
        b, args = self.create("cuda", 0)
        self.assertEqual("cuda", b.device)
        self.assertEqual("cuda", args["device"])

if __name__ == "__main__": unittest.main()
