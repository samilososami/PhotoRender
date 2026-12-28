#!/usr/bin/env bash
# Explicitly granted exclusive QA slot only. Refuses any physical device or existing scan.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
source tests/capture/qa_helpers.sh
qa_guard
[[ "$(qa_device shell getprop ro.kernel.qemu | tr -d '\r')" == "1" ]] || { echo "Not an emulator" >&2; exit 1; }
fixture="${1:?Prepared synthetic fixture directory}"
python3 tests/capture/check_snapshot_hashes.py "$fixture"
id="$(python3 - "$fixture/snapshot.json" <<'PY'
import json,re,sys
id=json.load(open(sys.argv[1]))['id']
assert re.fullmatch(r'[0-9a-f-]{36}',id)
print(id)
PY
)"
[[ -f "$fixture/$id/project.json" ]] || exit 1
qa_device shell run-as "$PKG" mkdir -p files/scans
if qa_device shell run-as "$PKG" test -e "files/scans/$id"; then
    echo "Fixture exists: $id; refusing overwrite" >&2; exit 1
fi
# Reserve a unique empty project directory; extraction is limited to this one project.
qa_device shell run-as "$PKG" mkdir "files/scans/$id"
tar -C "$fixture/$id" -cf - project.json frames | qa_device shell -T run-as "$PKG" tar -C "files/scans/$id" -xf -
qa_device shell run-as "$PKG" test -f "files/scans/$id/project.json"
printf 'Injected one synthetic snapshot fixture: %s\n' "$id"
