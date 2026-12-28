#!/usr/bin/env bash
# Read-only screenshot sampling of the dedicated PhotoRenderQA AVD during a known UI transition.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
source tests/capture/qa_helpers.sh
qa_guard
[[ "$(qa_device shell getprop ro.kernel.qemu | tr -d '\r')" == "1" ]] || exit 1
out="${1:?Fresh local burst directory}"
count="${2:-6}"
[[ "$count" =~ ^[1-8]$ ]] || exit 1
mkdir -p "$(dirname "$out")"
mkdir "$out"
printf 'sample,started_ns,ended_ns\n' > "$out/timing.csv"
for ((i=1;i<=count;i++)); do
    start="$(date +%s%N)"
    printf -v label '%02d' "$i"
    qa_device exec-out screencap -p > "$out/$label.png"
    end="$(date +%s%N)"
    printf '%s,%s,%s\n' "$label" "$start" "$end" >> "$out/timing.csv"
done
