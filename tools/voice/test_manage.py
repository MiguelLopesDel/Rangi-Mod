"""What gets installed for each processing choice, and how a failure is told."""
import io
import sys
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest.mock import patch
import manage


class DownloadDeviceTest(unittest.TestCase):
    def invoke(self, device, nvidia, fail_stage=None):
        stages, models = [], []

        def pip(_python, requirements, _root, stage):
            stages.append(stage)
            if stage == fail_stage:
                raise RuntimeError("sem espaço em disco: quota exceeded")

        root = Path(manage.__file__).resolve().parent
        out = io.StringIO()
        with patch.object(sys, "argv", ["manage.py", "--engine", "whisper", "--model", "base", "--device", device]), \
                patch.object(sys, "prefix", str(root / ".runtime/venv")), \
                patch.object(manage, "pip", side_effect=pip), \
                patch.object(manage, "has_nvidia", return_value=nvidia), \
                patch.object(manage, "whisper_model", side_effect=lambda m, c: models.append(m)), \
                redirect_stdout(out):
            try:
                manage.main()
                code = 0
            except SystemExit as e:
                code = e.code
        return stages, models, code, out.getvalue()

    def test_automatic_without_an_nvidia_card_installs_no_gpu_libraries(self):
        stages, models, code, out = self.invoke("auto", False)
        self.assertNotIn("gpu", stages)
        self.assertEqual(["base"], models)
        self.assertIn("@done", out)

    def test_automatic_with_an_nvidia_card_and_explicit_gpu_install_them(self):
        for device in ("auto", "cuda"):
            stages, models, code, _ = self.invoke(device, True)
            self.assertIn("gpu", stages, device)
            self.assertEqual(["base"], models)

    def test_a_failure_is_told_in_a_line_and_nothing_more_is_done(self):
        stages, models, code, out = self.invoke("cuda", True, fail_stage="gpu")
        self.assertEqual(1, code)
        self.assertEqual([], models)
        self.assertIn("@error sem espaço em disco", out)
        self.assertNotIn("@done", out)


if __name__ == "__main__":
    unittest.main()
