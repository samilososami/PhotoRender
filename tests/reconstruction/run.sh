#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
SRC=$ROOT/app/src/main/java/com/samilososami/photorender
DIR=$(mktemp -d)
trap 'rm -rf "$DIR"' EXIT
javac -encoding UTF-8 -d "$DIR" "$SRC/ReconScene.java" "$SRC/ReconVolume.java" "$SRC/ReconPrior.java" "$ROOT/tests/reconstruction/CoreTests.java"
java -cp "$DIR" com.samilososami.photorender.CoreTests
