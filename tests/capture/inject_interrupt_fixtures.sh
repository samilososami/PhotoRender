#!/usr/bin/env bash
# Explicitly granted exclusive QA slot only. Never touches a personal phone or overwrites projects.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
source tests/capture/qa_helpers.sh
qa_guard
[[ "$(qa_device shell getprop ro.kernel.qemu | tr -d '\r')" == "1" ]] || exit 1
fixture="${1:?Prepared synthetic interruption fixture directory}"
mapfile -t ids < <(python3 - "$fixture/manifest.json" <<'PY'
import hashlib,json,pathlib,re,sys
m=pathlib.Path(sys.argv[1]);data=json.loads(m.read_text())
for c in data['cases'].values():
    id=c['id'];assert re.fullmatch(r'[0-9a-f-]{36}',id)
    assert all(hashlib.sha256((m.parent/id/f).read_bytes()).hexdigest()==h for f,h in data['originalHashes'].items())
    print(id)
PY
)
[[ "${#ids[@]}" == 2 ]] || exit 1
qa_device shell run-as "$PKG" mkdir -p files/scans
for id in "${ids[@]}"; do
    [[ "$id" =~ ^[0-9a-f-]{36}$ && -f "$fixture/$id/project.json" ]] || exit 1
    if qa_device shell run-as "$PKG" test -e "files/scans/$id"; then
        echo "Fixture exists: $id; refusing overwrite" >&2; exit 1
    fi
done
for id in "${ids[@]}"; do
    qa_device shell run-as "$PKG" mkdir "files/scans/$id"
    tar -C "$fixture/$id" -cf - project.json frames model.ply result.json | qa_device shell -T run-as "$PKG" tar -C "files/scans/$id" -xf -
done
printf 'Injected two isolated completed synthetic recovery fixtures\n'
