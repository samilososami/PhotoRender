#!/usr/bin/env bash
# Requires explicit exclusive access to PhotoRenderQA. No real device, no overwrite.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
source tests/capture/qa_helpers.sh
qa_guard
qa_device shell run-as "$PKG" mkdir -p files/scans
fixtures="${1:?Use a prepared synthetic fixture directory}"
mapfile -t ids < <(python3 - "$fixtures/manifest.json" <<'PY'
import json,sys
for p in json.load(open(sys.argv[1])).values():print(p['id'])
PY
)
for id in "${ids[@]}"; do
    [[ "$id" =~ ^[0-9a-f-]{36}$ && -f "$fixtures/$id/project.json" ]] || { echo "Invalid fixture id" >&2; exit 1; }
    if qa_device shell run-as "$PKG" test -e "files/scans/$id"; then
        echo "Fixture exists: $id; refusing overwrite" >&2; exit 1
    fi
done
# Only these exact four synthetic fixture projects; no other app files or settings.
tar -C "$fixtures" -cf - "${ids[@]}" | qa_device shell -T run-as "$PKG" tar -C files/scans -xf -
for id in "${ids[@]}"; do
    qa_device shell run-as "$PKG" test -f "files/scans/$id/project.json"
done
printf 'Injected %s isolated synthetic fixture projects\n' "${#ids[@]}"
