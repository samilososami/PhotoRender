# Field Study No. 01 — PhotoRender launch film

A silent 35-second 16:9 product film in English. The visual argument is deliberately inspectable: source photograph → calibrated viewpoints → a reconstructed specimen → a file you can keep. The ceramic and the capture inputs are original synthetic test fixtures, not a purported phone scan. The result is only rendered from a real PhotoRender output PLY, never from the analytical ground-truth vessel. Colored and untextured relief views use the exact same reconstructed triangles. App imagery must be from an actual running build and marked as emulator imagery where applicable.

The motion direction follows Animation Studio's shot/review approach with a tailored Pillow/C++ renderer so per-vertex color, real topology and perspective can be controlled. No stock footage, invented UI or third-party music is used. The silent master has no audio stream. An original optional score can be muxed as a separate edition without changing the visuals.

Run `python3 promo/film.py --help` for render options. Movie and intermediate assets go into ignored `promo/renders/`. Frame numbers, vertex and face counts are read from the real fixture/result, not hardcoded marketing metrics. The opening and capture section can be built before a reconstruction is available; complete export requires the actual color PLY. For a final Android cut, pass its matching result JSON with `--result` to validate counts and the metric flag. Screenshots are optional: without one the fifth shot shows the real export rather than a simulated interface.

For the final Android cut, run with `--model qa/pottery-audit-hybrid/model.ply --result qa/pottery-audit-hybrid/result.json --screen qa/home-initial.png`. A second genuine screen can be cut in with `--second-screen`. `finish.sh` joins three already rendered segments at 25.5 and 30.7 seconds without re-encoding; supplying a local original WAV as its optional argument writes a separate scored edition while preserving the silent master. `python3 promo/verify.py path/to/master.mp4` decodes all 1,050 frames, checks timing continuity and the 1080p H.264 format, and writes a contact sheet from the actual encoded movie. PhotoRender does not distribute the external TUM benchmark images in this film.

The final inspection chapter cuts from the vessel's actual points to the second Android-exported room mesh at 22.800 s (`--room-model qa/room-android/model.ply`). The phone section can use either a verified still or `--viewer-video actual-viewer.mp4 --video-offset SECONDS` for authentic interaction after the library screenshot, with no synthetic status or finger overlay.

`promo/delivery.sh REAL_LIBRARY.png REAL_VIEWER.mp4 [clip-start-seconds]` (or a real viewer PNG) renders missing chapters and the final running-app segment, preserves the silent master, decodes it for validation, and creates a 720p bandwidth-friendly preview with a WebP poster. Set `REBUILD_CHAPTERS=1` to force a fresh render of all three chapters instead of reusing verified segments. Set `SCORE_WAV` only if a locally authored score should also be muxed as a separate movie.

The optional English [visual descriptions](field-study.en.vtt) follow the exact 35-second timeline; the movie itself has no narration.

### Final cut sources

The finished edit uses the actual app library still at 25.500 s, then approximately 1.15–4.20 s from a genuine 720 × 1600 Android screen recording of the ceramic orbit and pinch. At 27.650 s a cut into the central genuine viewport makes the orbit and zoom visibly larger on smaller screens; the macro shot is clearly marked as a cropped recording. Both came from the running Android emulator. The video frames were not fabricated or replaced by the reference renderer. Its synthetic specimen is identified on screen. The 1080p scored version adds +4 dB to the project's original instrumental; the silent 1080p master and 720p silent web preview do not contain audio tracks.

```
SCORE_WAV=promo/renders/score.wav SCORE_GAIN_DB=4 promo/delivery.sh \
  qa/final-ui/library.png qa/final-ui/viewer-ceramic-orbit.mp4 1.15
```

Source SHA-256 prefixes: library screenshot `3599176fb490`, viewer screen recording `52023d448593`, Android pottery PLY `f890b114fc85`, Android room PLY `54a190b155ed`.

The opening plate stamp was moved just above the ceramic so its complete label stays legible throughout the first shot. The final master update replaces only frames 0–155 (5.2 seconds), reusing the existing IDR at the next shot. Decoded frame hashes confirm all 894 remaining frames and all 1,050 frame timestamps are unchanged; the original AAC packet stream is byte-identical. The 720p silent preview was regenerated from the corrected silent master.
