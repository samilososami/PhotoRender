#!/usr/bin/env bash
# Exact production final registration regression. Requires desktop OpenCV Java jar.
set -euo pipefail
cd "$(dirname "$0")/../.."
JAR=${OPENCV_JAR:?Set OPENCV_JAR to an installed OpenCV 4.x Java jar}
d=$(mktemp -d)
trap 'rm -rf -- "$d"' EXIT
p=app/src/main/java/com/samilososami/photorender
javac --release 17 -cp "$JAR" -d "$d" "$p/ReconScene.java" "$p/ReconSfm.java" tests/reconstruction/SfmClosureTest.java
java -XX:ActiveProcessorCount=1 -cp "$d:$JAR" com.samilososami.photorender.SfmClosureTest
