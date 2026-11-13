#!/bin/sh
set -eu
VOICE_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
python3 -m venv "$VOICE_DIR/.runtime/venv"
"$VOICE_DIR/.runtime/venv/bin/python" -m pip install -r "$VOICE_DIR/requirements.txt"
VOICE_ENGINE=vosk
VOICE_PREVIOUS=
for VOICE_ARGUMENT in "$@"; do
    if [ "$VOICE_PREVIOUS" = --engine ]; then VOICE_ENGINE=$VOICE_ARGUMENT; fi
    case "$VOICE_ARGUMENT" in --engine=*) VOICE_ENGINE=${VOICE_ARGUMENT#--engine=} ;; esac
    VOICE_PREVIOUS=$VOICE_ARGUMENT
done
if [ "$VOICE_ENGINE" = whisper ] || [ "$VOICE_ENGINE" = hybrid ]; then
    "$VOICE_DIR/.runtime/venv/bin/python" -m pip install -r "$VOICE_DIR/requirements-whisper.txt"
    # With an NVIDIA card, the libraries Whisper needs to run on it (without them it falls back to the
    # processor, slower and with a weaker model). Downloaded through a temporary folder of the runtime itself:
    # a small temporary folder runs out of room for these packages.
    if command -v nvidia-smi >/dev/null 2>&1 && nvidia-smi -L >/dev/null 2>&1; then
        mkdir -p "$VOICE_DIR/.runtime/tmp"
        TMPDIR="$VOICE_DIR/.runtime/tmp" "$VOICE_DIR/.runtime/venv/bin/python" -m pip install --no-cache-dir -r "$VOICE_DIR/requirements-cuda.txt"
    fi
fi
"$VOICE_DIR/.runtime/venv/bin/python" "$VOICE_DIR/service.py" --download --prepare "$@"
