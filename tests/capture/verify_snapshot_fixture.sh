#!/usr/bin/env bash
# Explicitly granted exclusive QA slot only. Reads only the exact synthetic fixture.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
source tests/capture/qa_helpers.sh
qa_guard
[[ "$(qa_device shell getprop ro.kernel.qemu | tr -d '\r')" == "1" ]] || { echo "Not an emulator" >&2; exit 1; }
fixture="${1:?Prepared fixture directory}"
out="${2:?Fresh local hash output directory}"
mkdir -p "$(dirname "$out")"
mkdir "$out" || { echo "Output exists; refusing overwrite" >&2; exit 1; }
id="$(python3 - "$fixture/snapshot.json" <<'PY'
import json,re,sys
id=json.load(open(sys.argv[1]))['id']
assert re.fullmatch(r'[0-9a-f-]{36}',id)
print(id)
PY
)"
# Remote shell expands globs only inside run-as, not in the host or ordinary shell account.
qa_device shell "run-as $PKG sh -c 'cd files/scans/$id/frames && sha256sum *.jpg *.json'" | tr -d '\r' > "$out/device-hashes.txt"
python3 tests/capture/check_snapshot_hashes.py "$fixture" --device-hashes "$out/device-hashes.txt" | tee "$out/hash-result.json"
qa_device exec-out run-as "$PKG" cat "files/scans/$id/project.json" > "$out/project.json"
