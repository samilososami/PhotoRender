#!/usr/bin/env bash
# Finalize the running-app chapter after the Android viewer is captured.
# Inputs: real library screenshot, real viewer image/video, optional video offset (seconds).
# Missing exterior/closing chapters are rendered from the same verified meshes.
set -euo pipefail
cd "$(dirname "$0")/.."
library=${1:?real Android library screenshot required}
viewer=${2:?actual Android viewer still or recording required}
offset=${3:-0}
[[ -s $library && -s $viewer ]] || { echo "Both Android sources must exist." >&2; exit 1; }
export OPENBLAS_NUM_THREADS=1
model=(--model qa/pottery-audit-hybrid/model.ply --result qa/pottery-audit-hybrid/result.json --room-model qa/room-android/model.ply)
chapters=promo/renders/android
mkdir -p "$chapters"
if [[ ! -s $chapters/part-1.mp4 || ${REBUILD_CHAPTERS:-0} == 1 ]]; then
 nice -n 12 python3 promo/film.py "${model[@]}" --start 0 --end 25.5 --output "$chapters/part-1.mp4"
fi
if [[ ! -s $chapters/part-3.mp4 || ${REBUILD_CHAPTERS:-0} == 1 ]]; then
 nice -n 12 python3 promo/film.py "${model[@]}" --start 30.7 --end 35 --output "$chapters/part-3.mp4"
fi
args=("${model[@]}" --screen "$library" --start 25.5 --end 30.7 --output "$chapters/part-2.mp4")
case "${viewer,,}" in
 *.mp4|*.webm|*.mkv|*.mov) args+=(--viewer-video "$viewer" --video-offset "$offset") ;;
 *.png|*.jpg|*.jpeg|*.webp) args+=(--second-screen "$viewer") ;;
 *) echo "Unsupported viewer media." >&2; exit 1 ;;
esac
nice -n 12 python3 promo/film.py "${args[@]}"
# Pass an optional locally authored score explicitly through SCORE_WAV; silent file always remains.
if [[ -n ${SCORE_WAV:-} ]]; then promo/finish.sh "$SCORE_WAV"; else promo/finish.sh; fi
silent=promo/renders/PhotoRender-Field-Study-01-silent.mp4
nice -n 12 python3 promo/verify.py "$silent"
nice -n 12 ffmpeg -hide_banner -loglevel error -y -threads 1 -filter_threads 1 -i "$silent" -an -vf scale=1280:720:flags=lanczos -c:v libx264 -preset fast -crf 25 -maxrate 1800k -bufsize 3000k -threads 2 -pix_fmt yuv420p -movflags +faststart promo/renders/PhotoRender-web-preview.mp4
nice -n 12 ffmpeg -hide_banner -loglevel error -y -threads 1 -filter_threads 1 -ss 14.8 -i "$silent" -frames:v 1 -an -c:v libwebp -quality 84 -compression_level 4 -threads 1 promo/renders/PhotoRender-poster.webp
