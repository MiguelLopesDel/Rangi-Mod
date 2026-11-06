#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
case "${1:-client}" in
    client) task=runClient ;;
    client2) task=runClient2 ;;
    server) task=runServer ;;
    *) echo 'Usage: tools/run-dev.sh [client|client2|server] [Gradle arguments...]' >&2; exit 2 ;;
esac
if (( $# )); then shift; fi
# The project's JavaExec toolchain selects JBR; these switches keep full structural hotswap on.
exec ./gradlew "$@" -Photswap_enabled=true -Photswap_agent_enabled=true "$task"
