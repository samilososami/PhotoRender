#!/usr/bin/env bash
# Build a signed APK from source with the owner's local release key.
# A separate signing key is needed to reproduce a new signed build; never commit key/password.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/tools/codex/android-sdk}}
BT="$SDK/build-tools/36.0.0"
KEY_DIR=${PHOTORENDER_KEY_DIR:-"$HOME/.local/share/PhotoRender/signing"}
ABIS=${1:-arm64-v8a}
VERSION=$(sed -nE 's/.*versionName "([^"]+)".*/\1/p' app/build.gradle | head -1)
if [[ "$ABIS" != arm64-v8a && "$ABIS" != arm64-v8a,x86_64 ]]; then echo "Use arm64-v8a or arm64-v8a,x86_64"; exit 1; fi
test -f "$KEY_DIR/photorender.p12" && test -f "$KEY_DIR/store.pass"
./scripts/fetch-model.sh
./gradlew --no-daemon -PphotoAbis="$ABIS" :app:assembleRelease
mkdir -p qa/release
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
aligned=qa/release/aligned.apk
suffix=arm64
[[ "$ABIS" == arm64-v8a,x86_64 ]] && suffix=universal
out="qa/release/PhotoRender-v$VERSION-$suffix.apk"
"$BT/zipalign" -P 16 -f 4 "$unsigned" "$aligned"
"$BT/apksigner" sign --ks "$KEY_DIR/photorender.p12" --ks-type PKCS12 --ks-key-alias photorender --ks-pass "file:$KEY_DIR/store.pass" --key-pass "file:$KEY_DIR/store.pass" --out "$out" "$aligned"
"$BT/apksigner" verify --verbose --print-certs "$out"
"$BT/zipalign" -c -P 16 -v 4 "$out" >/dev/null
sha256sum "$out"
printf 'Signed APK: %s\n' "$out"
