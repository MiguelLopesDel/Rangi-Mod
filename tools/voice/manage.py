#!/usr/bin/env python3
"""Explicit model download; normal client startup remains offline.

Tells whoever runs it how it is going, one line at a time, for a screen to show:
  @stage <name>               a new step began (venv, packages, gpu, vosk-model, whisper-model)
  @progress <done> <total>    so far through the step, in bytes (total 0: not known)
  @error <text>               what went wrong (the last thing said before it ends)
  @done                       all ready
Everything else it prints is the steps' own output, for the log.
"""
import argparse
import os
from pathlib import Path
import subprocess
import sys
import threading
import time

MODELS = ("tiny", "base", "small", "medium", "large-v3", "turbo")


def say(*words):
    print("@" + " ".join(str(w) for w in words), flush=True)


def has_nvidia():
    """Whether an NVIDIA card is there to run on."""
    import shutil
    if not shutil.which("nvidia-smi"):
        return False
    try:
        return subprocess.run(["nvidia-smi", "-L"], capture_output=True, timeout=10).returncode == 0
    except (OSError, subprocess.SubprocessError):
        return False


def pip(python, requirements, root, stage):
    """Installs a requirements file, telling how far its downloads are; on failure, why (its last words)."""
    say("stage", stage)
    tmp = root / ".runtime/tmp"
    tmp.mkdir(parents=True, exist_ok=True)
    # (downloaded through a temporary folder of the runtime itself: a small system one runs out of room)
    process = subprocess.Popen([str(python), "-m", "pip", "install", "--no-cache-dir", "--progress-bar", "raw",
                                "--retries", "5", "--timeout", "60", "-r", str(requirements)],
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                               env={**os.environ, "TMPDIR": str(tmp)})
    last = []
    for line in process.stdout:
        line = line.rstrip()
        if line.startswith("Progress "):
            parts = line.split()
            if len(parts) >= 4 and parts[1].isdigit() and parts[3].isdigit():
                say("progress", parts[1], parts[3])
            continue
        print(line, flush=True)
        if line.strip():
            last = (last + [line.strip()])[-6:]
    if process.wait() != 0:
        reason = next((l for l in reversed(last) if "error" in l.lower()), last[-1] if last else "pip failed")
        if "quota" in reason.lower() or "no space" in reason.lower():
            reason = "sem espaço em disco: " + reason
        raise RuntimeError(reason)


def whisper_model(model, cache):
    """A Whisper model, downloaded, telling how far by how much of it is on disk."""
    say("stage", "whisper-model")
    import huggingface_hub
    from faster_whisper import utils
    repo = utils._MODELS.get(model, model)
    patterns = ["config.json", "preprocessor_config.json", "model.bin", "tokenizer.json", "vocabulary.*"]
    total = 0
    try:
        import fnmatch
        info = huggingface_hub.HfApi().model_info(repo, files_metadata=True)
        total = sum(s.size or 0 for s in info.siblings if any(fnmatch.fnmatch(s.rfilename, p) for p in patterns))
    except Exception:
        pass  # (how big is not known: shown as going, not how far)
    folder = Path(cache) / ("models--" + repo.replace("/", "--"))
    done = threading.Event()

    def watch():
        while not done.wait(0.5):
            size = sum(f.stat().st_size for f in folder.rglob("*") if f.is_file() and not f.is_symlink()) if folder.exists() else 0
            say("progress", size, total)
    watcher = threading.Thread(target=watch, daemon=True)
    watcher.start()
    try:
        huggingface_hub.snapshot_download(repo, cache_dir=str(cache), allow_patterns=patterns)
    finally:
        done.set()
        watcher.join(1)
    say("progress", total, total)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--engine", choices=("vosk", "whisper", "hybrid"), required=True)
    parser.add_argument("--model", choices=MODELS, default="turbo")
    parser.add_argument("--device", choices=("auto", "cpu", "cuda"), default="auto")
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    python = root / ".runtime/venv/bin/python"
    if not python.exists():
        say("stage", "venv")
        subprocess.run([sys.executable, "-m", "venv", str(python.parent.parent)], check=True)
    if Path(sys.prefix).resolve() != python.parent.parent.resolve():
        os.execv(str(python), [str(python), str(Path(__file__).resolve()), *sys.argv[1:]])
    try:
        pip(python, root / ("requirements.txt" if args.engine == "vosk" else "requirements-whisper.txt"), root, "packages")
        cache = root / ".runtime/models"
        if args.engine in ("vosk", "hybrid"):
            pip(python, root / "requirements.txt", root, "packages")
            from service import download_vosk
            if not (cache / "vosk-model-small-pt-0.3/final.mdl").exists():
                say("stage", "vosk-model")
                download_vosk(cache, lambda got, size: say("progress", got, size))
        if args.engine in ("whisper", "hybrid"):
            # The GPU's libraries: for an explicit GPU choice, and for automatic too when there is an NVIDIA card to
            # use (without them automatic always ends up on the processor, slower and fit only for small models).
            if args.device == "cuda" or args.device == "auto" and has_nvidia():
                pip(python, root / "requirements-cuda.txt", root, "gpu")
            whisper_model(args.model, cache)
    except KeyboardInterrupt:
        raise
    except BaseException as e:  # (told to the screen, in a line)
        say("error", (str(e) or type(e).__name__).replace("\n", " ")[:300])
        sys.exit(1)
    say("done")
    print("Download concluído; modelo disponível para uso offline.", flush=True)


if __name__ == "__main__":
    main()
