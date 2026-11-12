#!/bin/sh
set -eu
VOICE_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if [ ! -x "$VOICE_DIR/.runtime/venv/bin/python" ]; then
    echo 'Execute tools/voice/setup.sh primeiro.' >&2
    exit 1
fi
exec "$VOICE_DIR/.runtime/venv/bin/python" "$VOICE_DIR/service.py" "$@"
