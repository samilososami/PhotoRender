#!/usr/bin/env bash
# Stitch exact H.264 chapters without re-encoding; optional original score stays separate.
set -euo pipefail
cd "$(dirname "$0")/.."
d=promo/renders/android
for i in 1 2 3; do test -s "$d/part-$i.mp4"; done
printf "file 'part-1.mp4'\nfile 'part-2.mp4'\nfile 'part-3.mp4'\n" > "$d/sequence.txt"
silent=promo/renders/PhotoRender-Field-Study-01-silent.mp4
ffmpeg -hide_banner -loglevel error -y -f concat -safe 0 -i "$d/sequence.txt" -c copy -movflags +faststart "$silent"
ffprobe -v error -select_streams v:0 -show_entries stream=codec_name,width,height,avg_frame_rate,nb_frames,duration -of json "$silent"
if [[ -n "${1:-}" ]]; then
 test -s "$1"
 gain=${SCORE_GAIN_DB:-0}
 [[ "$gain" =~ ^[+-]?[0-9]+([.][0-9]+)?$ ]] || { echo "Invalid SCORE_GAIN_DB" >&2; exit 1; }
 ffmpeg -hide_banner -loglevel error -y -i "$silent" -i "$1" -map 0:v:0 -map 1:a:0 -c:v copy -af "volume=${gain}dB" -c:a aac -b:a 192k -t 35 -movflags +faststart promo/renders/PhotoRender-Field-Study-01.mp4
 ffprobe -v error -show_entries stream=codec_name,codec_type,width,height,avg_frame_rate,nb_frames,duration -of json promo/renders/PhotoRender-Field-Study-01.mp4
fi
