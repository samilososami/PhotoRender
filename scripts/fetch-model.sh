#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dest=app/src/main/assets/reconstruction/midas_v21_small.tflite
sha=93d871071edff1218973ce25ee27ce95ccd20450c70a55e1b89efa3f5a772cdd
mkdir -p "$(dirname "$dest")"
if [ -f "$dest" ] && printf '%s  %s\n' "$sha" "$dest" | sha256sum --check --status; then
  printf 'Verified existing MiDaS model.\n'; exit 0
fi
tmp="$(mktemp "$(dirname "$dest")/.midas.XXXXXX")"
trap 'rm -f "$tmp"' EXIT
curl --fail --location --retry 3 'https://github.com/isl-org/MiDaS/releases/download/v2_1/model_opt.tflite' --output "$tmp"
printf '%s  %s\n' "$sha" "$tmp" | sha256sum --check
mv "$tmp" "$dest"
