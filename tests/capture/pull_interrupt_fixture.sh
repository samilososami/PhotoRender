#!/usr/bin/env bash
# Only reads exact isolated QA fixture manifest project, no overwrites or physical device.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
source tests/capture/qa_helpers.sh
qa_guard
[[ "$(qa_device shell getprop ro.kernel.qemu | tr -d '\r')" == "1" ]] || exit 1
fixture="${1:?Prepared fixture dir}"
case_name="${2:?noappend or append}"
phase="${3:?initial, opened, committed, recovered}"
dest="${4:?Fresh local output directory}"
id="$(python3 - "$fixture/manifest.json" "$case_name" <<'PY'
import json,re,sys
id=json.load(open(sys.argv[1]))['cases'][sys.argv[2]]['id']
assert re.fullmatch(r'[0-9a-f-]{36}',id)
print(id)
PY
)"
mkdir -p "$(dirname "$dest")"
mkdir "$dest" || { echo "Output already exists; refusing overwrite" >&2; exit 1; }
qa_device exec-out run-as "$PKG" tar -C "files/scans/$id" -cf - project.json frames model.ply result.json | tar -xf - -C "$dest"
python3 tests/capture/check_interrupt_fixture.py "$fixture" "$dest" --case "$case_name" --phase "$phase" | tee "$dest/check.json"
