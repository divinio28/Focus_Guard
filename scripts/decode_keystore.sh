#!/usr/bin/env bash
# Writes the keystore held in KEYSTORE_BASE64 to the file given. Never prints the value.
# Spaces and line endings are dropped first: a secret saved from Windows often ends
# with CRLF, which `base64` refuses.
set -euo pipefail

keystore=${1:?usage: decode_keystore.sh OUTPUT_FILE}

fail() {
  rm -f "$keystore"
  echo "::error::The secret RELEASE_KEYSTORE_BASE64 $1. See docs/release-process.md."
  exit 1
}

[ -n "${KEYSTORE_BASE64:-}" ] || fail "is not configured"
umask 077
printf '%s' "$KEYSTORE_BASE64" | tr -d '[:space:]' | base64 --decode >"$keystore" 2>/dev/null ||
  fail "is not valid base64"
[ -s "$keystore" ] || fail "decodes to an empty file"
