# PhotoRender website

Buildless, English, mobile-first product site. Serve this directory as a static site: `python3 -m http.server 18754 --bind 127.0.0.1`. No package install, environment variables, external fonts, analytics or browser API keys. Only the explicit release/source links leave the site. The locally hosted preview film is fetched only when the visitor opens the player. The final Field Study No. 01 preview is a 35-second silent 1280 × 720 H.264 file (1,975,203 bytes), with an actual cropped Android emulator inspection sequence. Its SHA-256 is `8471927a71b5080e0a92f2bc1dcc325aca7b68074aded1ed4f48ff4c5b07b63b`; the English visual descriptions are in `assets/field-study.en.vtt`. Production needs `index.html`, `style.css`, `app.js`, `sample.js` and `assets/`; `authoring/` is for verification and reproducibility.

## What the specimens mean

- **Fig. 01: synthetic form study.** The fluted earthenware was designed in Blender, not scanned on a physical phone. Its aligned source, point visualization and triangulated surface are original explanatory illustrations. Drag the split or choose a representation; keyboard arrows move the slider.
- **Scan lab:** choose a painted synthetic pot (40 calibrated synthetic RGB-D views), a synthetic studio corner (24 RGB-D views), or a highly textured painted vase reconstructed from RGB photographs alone (36 supplied, 28 registered). The third specimen has no supplied camera poses or depth and uses original arbitrary relative coordinates. Each downloadable binary PLY preserves positions, vertex RGB and triangular topology from an actual Android emulator reconstruction that passed its independent synthetic QA. See `assets/pottery-provenance.json`, `assets/room-provenance.json`, and `assets/photos-provenance.json` for hashes and counts. The photo-only fixture was independently evaluated through a synthetic camera-only similarity fit, solely for QA; no fit or reference transformation is applied to its downloaded geometry. It is not the reference mesh and is not a real-world accuracy demonstration. The browser downloads exactly the same PLY on approach, reads it locally and draws its triangle indices or vertices. Gray/clay inspection derives normals from the actual faces. No WebGL: a static image of the same output remains, plus the input frame and download.
- **App installation:** the three primary download links target the versioned signed ARM64 release asset, and the independent Other builds link opens the latest release index. Verify availability after publication. This repository does not include signing secrets.

## Art & fonts

The contributing project authors created all specimen artwork and synthetic input. Barlow Condensed SemiBold and Manrope are self-hosted Latin subsets; their SIL Open Font Licenses are in `assets/fonts/`. Layout and sections follow the repository's `DESIGN.md`.

- `authoring/vessel.py`: run via Blender 5 background mode. Outputs the original shaded illustration and projected geometry to `$PR_ART_DIR` (default: `/tmp/photorender-art`).
- `authoring/plates.py`: run with Python, NumPy, Numba, SciPy and Pillow to bake matching point/surface illustrations to WebP.
- `authoring/package_sample.py engine/model.ply frames/00000.jpg`: packs the real ASCII reconstruction losslessly into binary PLY and renders the fallback image from the same triangle colors. If replacing the model, update the visible input count, vertices, triangles and provenance in `index.html` and the respective `sample.js` preset.
- `authoring/use_verified.py`: promotes a new Android run only if its independent QA evaluation passed and counts match the stored model; also synchronizes the displayed counts.
- `authoring/gallery.py`: stages native UI screenshots from the actual Android emulator. Supply library, capture, and viewer PNGs; it creates optimized previews for the contact sheet.
- `authoring/social.py`: optional Open Graph preview. Expects the Barlow and Manrope TTF font sources at the indicated temporary paths.

## Browser verification

Both checks use local Selenium/Chromium/chromedriver; start the static server first. Set `PR_SITE_URL` to test another origin.
- `python3 authoring/check.py`: screenshots at 320, 390, 600, 768, 1024 and 1440 px, native keyboard slider, four illustrated views, navigation, FAQ, browser errors and overflow. Uses reduced motion; desktop and mobile widths are emulated.
- `python3 authoring/check_photo_only.py`: deferred third-mesh requests, 36 RGB/28 registered counts, relative-scale metadata, exact download hash, viewport, keyboard orbit/reset, touch rotation, representations and static fallback.
- `python3 authoring/check_sample.py`: actual WebGL model, pointer/keyboard/camera rotation, color/clay/points, underlying PLY download, input comparison, and no-WebGL fallback.
- `python3 authoring/check_touch.py`: virtual touch swipes move the wipe, orbit the live sample, and allow ordinary vertical scrolling over the canvas.
- `python3 authoring/check_film.py`: opens the actual MP4 only after a click, verifies playback, dismissal and focus restore. Tests the compact, locally hosted preview. Set `PR_TEST_FILM_URL` to override with another staged video.
- `python3 authoring/check_firefox.py`: checks the core experience in desktop Firefox.
- `AXE_JS=/path/to/axe.min.js python3 authoring/check_access.py`: optional automated axe-core checks, including WCAG 2.1 AA rules, on 1366 px and 390 px.
- `python3 authoring/check_release_links.py`: checks the three exact versioned APK hrefs, independent release-index fallback, one-line mobile header and actual-reconstruction jump. Does not fetch an unpublished asset.
- Screenshots and results go to `$PR_CHECK_DIR` (default: `/tmp/photorender-site-qa`), not the deployed assets. This does not claim a physical device test.
