#!/bin/bash
# Signs an APK with the app's private key, in place. Usage: sign-android.sh <apk>
# Gradle signs with keystore/sideload.keystore, which is public. The app moves from that key to the private one:
# keystore/lineage, made with both keys, tells Android 9 and later to accept the new key as an update. After that
# update a phone refuses anything signed with the public key alone.
# SIGNING_KEYSTORE is the private key's PKCS12 file in base64, SIGNING_PASSWORD its password.
set -euo pipefail
apk="$1"
root="$(cd "$(dirname "$0")/../.." && pwd)"
[ -n "${SIGNING_KEYSTORE:-}" ] && [ -n "${SIGNING_PASSWORD:-}" ] || { echo "The private signing key is missing." >&2; exit 1; }
export SIGNING_PASSWORD
apksigner="${ANDROID_HOME:?}/build-tools/35.0.0/apksigner"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
(umask 077; base64 -d <<< "$SIGNING_KEYSTORE" > "$tmp/key.p12")
"$apksigner" sign --lineage "$root/keystore/lineage" --rotation-min-sdk-version 28 \
  --ks "$root/keystore/sideload.keystore" --ks-key-alias sideload --ks-pass pass:android \
  --next-signer --ks "$tmp/key.p12" --ks-key-alias kjv --ks-pass env:SIGNING_PASSWORD "$apk"
rm -f "$apk.idsig"
# Only the app's own private key counts.
"$apksigner" verify --print-certs "$apk" > "$tmp/certs"
signer="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$tmp/certs")"
echo "Signed with $signer"
[ "$signer" = 566b617b00749eb06700ced977872982b4cdde990f08ce4526e2a6943db9c6a2 ]
