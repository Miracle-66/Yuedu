#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
KW="$(cygpath -m "$HOME/.cache/yuedu-kotlin")"
URL="$(cat build-logs/tunnel-url.txt)"
TOKEN="$(cat build-logs/test-token.txt)"
DIR="$(cygpath -m "$HOME/.yuedu-lab")"
TXT="$(cygpath -m "$PWD/fixtures/p0-sample.txt")"
DEVICE="${P0_DEVICE:-desktop}"
java -cp "$KW/p0driver.jar;$KW/verify.jar;$KW/kotlin-stdlib-2.1.21.jar;$KW/gson-2.11.0.jar;$KW/re2j-1.8.jar" \
  yuedu.P0DriverKt "$DIR" "$URL" "$TOKEN" "$DEVICE" "$TXT" "$@"
