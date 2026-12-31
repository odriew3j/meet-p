#!/usr/bin/env bash
# Run Meet-P locally on a LAN (access point or hotspot)
set -e
cd "$(dirname "$0")"
if [ -x ".venv/bin/python" ]; then
    exec .venv/bin/python scripts/run_local.py "$@"
else
    exec python3 scripts/run_local.py "$@"
fi
