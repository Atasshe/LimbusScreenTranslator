#!/usr/bin/env bash
# Refuse to distribute APKs signed by a different certificate.
set -euo pipefail
expected=054bad8d646aebd98846e24af49fea139c46185bfb6707f3cd6dce54827ab4ca
apksigner="$(find "${ANDROID_HOME:?}/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
test -n "$apksigner"
report="$("$apksigner" verify --print-certs "$1")"
# Build Tools 37+ label certificates by signature scheme rather than signer number.
# Deduplicate the same certificate across v2/v3 and reject any additional certificate.
actual="$(printf '%s\n' "$report" | sed -nE 's/^.*certificate SHA-256 digest: ([[:xdigit:]]{64})[[:space:]]*$/\1/p' | tr '[:upper:]' '[:lower:]' | sort -u)"
if [[ "$actual" != "$expected" ]]; then
    echo "::error::APK certificate does not match the permanent distribution certificate."
    printf 'Detected certificate fingerprints: %s\n' "${actual:-none}"
    exit 1
fi
printf '%s\n' "Verified signing certificate SHA-256: $actual"
