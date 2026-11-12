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
fi
"$VOICE_DIR/.runtime/venv/bin/python" "$VOICE_DIR/service.py" --download --prepare "$@"
