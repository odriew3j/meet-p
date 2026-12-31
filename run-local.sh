#!/usr/bin/env bash
# اجرای لوکال Meet-P روی شبکهٔ محلی (اکسس‌پوینت یا هات‌اسپات)
set -e
cd "$(dirname "$0")"
if [ -x ".venv/bin/python" ]; then
    exec .venv/bin/python scripts/run_local.py "$@"
else
    exec python3 scripts/run_local.py "$@"
fi
