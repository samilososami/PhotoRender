#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -d "$OUT" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureSignal.java" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureGuidance.java" "$ROOT/tests/capture/CaptureSignalTest.java" "$ROOT/tests/capture/CaptureGuidanceTest.java"
java -cp "$OUT" com.samilososami.photorender.CaptureSignalTest
java -cp "$OUT" com.samilososami.photorender.CaptureGuidanceTest
