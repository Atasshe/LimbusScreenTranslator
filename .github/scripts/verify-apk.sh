#!/usr/bin/env bash
# Refuse to distribute APKs signed by a different certificate.
set -euo pipefail
expected=054bad8d646aebd98846e24af49fea139c46185bfb6707f3cd6dce54827ab4ca
apksigner="$(find "${ANDROID_HOME:?}/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
test -n "$apksigner"
report="$("$apksigner" verify --print-certs "$1")"
actual="$(printf '%s\n' "$report" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')"
if [[ "$actual" != "$expected" ]]; then
    echo "::error::APK certificate does not match the permanent distribution certificate."
    exit 1
fi
printf '%s\n' "Verified signing certificate SHA-256: $actual"
