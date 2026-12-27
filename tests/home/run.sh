#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/../.."
classes=$(mktemp -d)
trap 'rm -rf -- "$classes"' EXIT
javac --release 17 -d "$classes" app/src/main/java/com/samilososami/photorender/{RenderFiles,SelectedFrames}.java tests/home/{PublicationTest,SelectionTest}.java
java -cp "$classes" com.samilososami.photorender.PublicationTest
java -cp "$classes" com.samilososami.photorender.SelectionTest
