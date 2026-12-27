#!/usr/bin/env bash
# Inject an explicitly synthetic or licensed QA fixture into an isolated debug emulator only.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-/tools/codex/android-sdk}
ADB="$SDK/platform-tools/adb"
SERIAL=${QA_SERIAL:-emulator-5560}
FIXTURE=${1:?fixture name required}
QUALITY=${2:-balanced}
EXPECT=${3:-success}
ID=${4:-$FIXTURE}
NEURAL=${5:-true}
MODEL=${6:-midas}
CAP=${7:-0}
REFINE_COLOR=${8:-true}
CANCEL_AT=${QA_CANCEL_AT:-101}
[[ "$SERIAL" =~ ^emulator-[0-9]+$ ]] || { echo "QA only accepts emulator serials"; exit 1; }
[[ "$("$ADB" -s "$SERIAL" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || { echo "Not a verified emulator"; exit 1; }
[[ "$ID" =~ ^[A-Za-z0-9_-]+$ && "$FIXTURE" =~ ^[A-Za-z0-9_-]+$ ]] || exit 1
[[ -d "tests/qa/$FIXTURE/frames" ]] || exit 1
PKG=com.samilososami.photorender
"$ADB" -s "$SERIAL" shell "run-as $PKG mkdir -p files/scans/$ID"
tar -C "tests/qa/$FIXTURE" -cf - frames project.json | "$ADB" -s "$SERIAL" shell -T "run-as $PKG tar -xf - -C files/scans/$ID"
mkdir -p "qa/$ID"
rm -f "qa/$ID/model.ply" "qa/$ID/result.json"
"$ADB" -s "$SERIAL" shell am instrument -w -e scan "$ID" -e quality "$QUALITY" -e expected "$EXPECT" -e neural "$NEURAL" -e model "$MODEL" -e cap "$CAP" -e refineColor "$REFINE_COLOR" -e cancelAt "$CANCEL_AT" "$PKG.test/com.samilososami.photorender.tests.IntegrationRunner" | tee "qa/$ID/instrument.txt"
for f in model.ply result.json; do
 if "$ADB" -s "$SERIAL" shell "run-as $PKG test -f files/scans/$ID/$f"; then
   "$ADB" -s "$SERIAL" exec-out run-as "$PKG" cat "files/scans/$ID/$f" > "qa/$ID/$f"
 fi
done
if [[ "$EXPECT" == success ]]; then
 grep -q '^SUCCESS ' "qa/$ID/instrument.txt"
 test -s "qa/$ID/model.ply" && test -s "qa/$ID/result.json"
else
 grep -q '^ERROR ' "qa/$ID/instrument.txt"
 test ! -f "qa/$ID/model.ply"
fi
