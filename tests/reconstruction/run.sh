#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
SRC=$ROOT/app/src/main/java/com/samilososami/photorender
DIR=$(mktemp -d)
trap 'rm -rf "$DIR"' EXIT
javac -encoding UTF-8 -d "$DIR" "$SRC/ReconScene.java" "$SRC/ReconVolume.java" "$SRC/ReconPrior.java" "$SRC/ReconSelection.java" "$SRC/ReconColor.java" "$SRC/ReconStereo.java" "$SRC/ReconStereoChallenge.java" "$ROOT/tests/reconstruction/CoreTests.java" "$ROOT/tests/reconstruction/RegionColour.java" "$ROOT/tests/reconstruction/StereoChallengeTest.java"
java -cp "$DIR" com.samilososami.photorender.CoreTests
java -cp "$DIR" com.samilososami.photorender.RegionColour
java -cp "$DIR" com.samilososami.photorender.StereoChallengeTest
