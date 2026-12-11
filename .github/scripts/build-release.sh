#!/usr/bin/env bash
# assembleRelease, signed with the common key when KEYSTORE_BASE64 and
# KEYSTORE_PASSWORD are set (GitHub secrets), unsigned otherwise. The key is
# written outside the checkout, so the tree stays clean and the version has no
# -dirty, and removed afterwards.
set -euo pipefail

if [[ -z "${KEYSTORE_BASE64:-}" ]]; then
  exec ./gradlew assembleRelease
fi

keystore="$RUNNER_TEMP/studysuite.jks"
trap 'rm -f "$keystore"' EXIT
echo "$KEYSTORE_BASE64" | base64 -d > "$keystore"
./gradlew assembleRelease \
  -Pstudysuite.keystore.path="$keystore" \
  -Pstudysuite.keystore.alias=studysuite \
  -Pstudysuite.keystore.password="$KEYSTORE_PASSWORD"
