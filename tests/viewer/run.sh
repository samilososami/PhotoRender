#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
d="$(mktemp -d)"
trap 'rm -rf -- "$d"' EXIT
p="app/src/main/java/com/samilososami/photorender"
javac --release 17 -d "$d" "$p/ViewerMesh.java" "$p/ViewerExport.java" "$p/ViewerCrop.java" "$p/ViewerDetails.java" tests/viewer/ViewerMeshTest.java
java -cp "$d" com.samilososami.photorender.ViewerMeshTest "$d/data"
python3 tests/viewer/verify_glb.py "$d/data"
if command -v blender >/dev/null; then
  blender --background --factory-startup --threads 1 --python-exit-code 1 --python tests/viewer/blender_import.py -- "$d/data"
else echo 'SKIP actual Blender import (binary absent)'; fi
if command -v pkg-config >/dev/null && pkg-config --exists egl glesv2; then
  python3 tests/viewer/shaders.py "$d"
  c++ -std=c++17 tests/viewer/gl_smoke.cpp -o "$d/egl-smoke" $(pkg-config --cflags --libs egl glesv2)
  env EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 "$d/egl-smoke" "$d/VS" "$d/FS"
else echo 'SKIP actual shader test (host EGL/GLES development files missing)'; fi
