#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -d "$OUT" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureSignal.java" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureGuidance.java" "$ROOT/app/src/main/java/com/samilososami/photorender/FrameSources.java" "$ROOT/app/src/main/java/com/samilososami/photorender/ReconSelection.java" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureAdmission.java" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureStartup.java" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureNames.java" "$ROOT/app/src/main/java/com/samilososami/photorender/CaptureAutoState.java" "$ROOT/tests/capture/CaptureSignalTest.java" "$ROOT/tests/capture/CaptureGuidanceTest.java" "$ROOT/tests/capture/CaptureAdmissionTest.java" "$ROOT/tests/capture/CaptureStartupTest.java" "$ROOT/tests/capture/CaptureAutoStateTest.java"
java -cp "$OUT" com.samilososami.photorender.CaptureSignalTest
java -cp "$OUT" com.samilososami.photorender.CaptureGuidanceTest
java -cp "$OUT" com.samilososami.photorender.CaptureAdmissionTest
java -cp "$OUT" com.samilososami.photorender.CaptureStartupTest
java -cp "$OUT" com.samilososami.photorender.CaptureAutoStateTest
