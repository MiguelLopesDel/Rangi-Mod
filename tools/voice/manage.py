#!/usr/bin/env python3
"""Explicit model download; normal client startup remains offline."""
import argparse
import os
from pathlib import Path
import subprocess
import sys

MODELS = ("tiny", "base", "small", "medium", "large-v3", "turbo")


def has_nvidia():
    """Whether an NVIDIA card is there to run on."""
    import shutil
    if not shutil.which("nvidia-smi"):
        return False
    try:
        return subprocess.run(["nvidia-smi", "-L"], capture_output=True, timeout=10).returncode == 0
    except (OSError, subprocess.SubprocessError):
        return False


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--engine", choices=("vosk", "whisper", "hybrid"), required=True)
    parser.add_argument("--model", choices=MODELS, default="turbo")
    parser.add_argument("--device", choices=("auto", "cpu", "cuda"), default="auto")
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    python = root / ".runtime/venv/bin/python"
    if not python.exists():
        subprocess.run([sys.executable, "-m", "venv", str(python.parent.parent)], check=True)
    if Path(sys.prefix).resolve() != python.parent.parent.resolve():
        os.execv(str(python), [str(python), str(Path(__file__).resolve()), *sys.argv[1:]])
    requirements = root / ("requirements.txt" if args.engine == "vosk" else "requirements-whisper.txt")
    subprocess.run([str(python), "-m", "pip", "install", "-r", str(requirements)], check=True)
    cache = root / ".runtime/models"
    if args.engine in ("vosk", "hybrid"):
        subprocess.run([str(python), "-m", "pip", "install", "-r", str(root / "requirements.txt")], check=True)
        from service import download_vosk
        if not (cache / "vosk-model-small-pt-0.3/final.mdl").exists():
            download_vosk(cache)
    if args.engine in ("whisper", "hybrid"):
        # The GPU's libraries: for an explicit GPU choice, and for automatic too when there is an NVIDIA card to
        # use (without them automatic always ends up on the processor, slower and fit only for small models).
        # Downloaded through a temporary folder of the runtime itself: a small system one runs out of room.
        if args.device == "cuda" or args.device == "auto" and has_nvidia():
            tmp = root / ".runtime/tmp"
            tmp.mkdir(parents=True, exist_ok=True)
            subprocess.run([str(python), "-m", "pip", "install", "--no-cache-dir", "--retries", "5", "--timeout", "60",
                            "-r", str(root / "requirements-cuda.txt")], check=True, env={**os.environ, "TMPDIR": str(tmp)})
        from faster_whisper.utils import download_model
        # The runtime's own fixed model map selects its published conversion repository.
        download_model(args.model, cache_dir=str(cache))
    print("Download concluído; modelo disponível para uso offline.", flush=True)


if __name__ == "__main__":
    main()
