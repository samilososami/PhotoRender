<div align="center">
  <img alt="PhotoRender logo" src="site/assets/mark.svg" width="72">
  <h1>PhotoRender</h1>
  <p><strong>From the world around you to a mesh you own.</strong></p>
  <p>Free, local 3D scanning for Android. Capture objects and spaces, reconstruct geometry on your phone, inspect it and export it to your own tools.</p>
  <p><a href="https://photorender.samilososami.com/">Website & interactive 3D demo</a> · <a href="https://github.com/samilososami/PhotoRender/releases/latest">Download for Android</a> · <a href="https://github.com/samilososami/PhotoRender/releases/latest/download/PhotoRender-launch.mp4">Launch film</a> · <a href="#build-from-source">Build from source</a></p>
</div>

## Field workflow

<p align="center">
  <img src="site/assets/screen-capture.webp" alt="Actual Android emulator guided camera capture" width="230">
  <img src="site/assets/screen-viewer.webp" alt="Actual Android emulator inspecting the reconstructed synthetic pottery mesh" width="230">
  <img src="site/assets/screen-trim.webp" alt="Actual Android emulator non-destructive mesh trimming" width="230">
</p>

*Real Android emulator screens with synthetic inputs. These are not physical-phone scan samples.*

## What PhotoRender does

PhotoRender combines a guided camera capture workflow, tracked camera poses, confidence-rated ARCore depth estimates where available, calibrated local neural depth and multi-view geometry. It reconstructs a **vertex-coloured triangular mesh**, rather than turning a single photograph into a spinning image.

- **Objects and spaces:** separate capture guidance for an orbit around a stationary subject or a walk through a room.
- **Capture:** tracked camera positions when ARCore is available, overlap guidance, sharpness indicators and a photo-only fallback. Import existing photos from Android's system picker.
- **Reconstruct locally:** choose Balanced or Detail. Detail uses finer reconstruction settings; ordinary phone scans use fused vertex colour. A separate guarded high-resolution colour reprojection experiment is available only for controlled physical/synthetic-reference fixtures. The foreground job can continue when you leave the app; monitor progress and cancel through the app or notification. Android may still stop a foreground process under resource pressure.
- **Inspect:** orbit, zoom and pan the actual geometry, switch between surface, points and wire, inspect front/right/top orthographic views and estimated scale. Non-destructively trim unwanted background with adjustable bounds; export the trimmed copy without altering the original.
- **Export:** PLY with vertex colours or self-contained GLB with mesh and vertex colours, through Android's file picker. Open in Blender, or other software supporting these formats.
- **Organise:** named private scan projects, reversible source-frame selection and direct frame navigation in large drafts. Prior models and source photos survive failed or cancelled reconstruction; a damaged workspace can be recovered as a separate draft or its stored PLY exported.

No subscription, credits or account. The application does not upload your images, geometry or conversations to a server.

## Get started

1. Install the signed APK from [Releases](https://github.com/samilososami/PhotoRender/releases/latest). For a modern ARM64 phone including the Galaxy S23 Ultra, choose **PhotoRender-v0.1.0-arm64.apk**; the universal APK also includes x86_64 for compatible devices/emulators. Android may ask you to allow installation from your chosen browser or file manager; do so only for the downloaded PhotoRender APK from this repository.
2. Keep the subject stationary, evenly lit and textured. New scan → choose Object or Room. Grant camera permission when requested.
3. For an object, move around it in a slow circle from roughly **0.5 m or more**. Keep the object centred, use substantial overlap (around 70–80%), include a second elevation and closer views if still trackable. Do not rotate in place or move the object. For rooms, walk slowly across overlapping viewpoints. Reflective, transparent, very small, moving or textureless subjects are difficult.
4. Save the captured frames and start **Balanced**. Try Detail only when a scan is already usable. More distinct, overlapping, sharp views can help; duplicate or poor views do not.
5. Inspect the result. Export PLY or GLB via the system file picker; in Blender select **File → Import → Stanford PLY** or **glTF 2.0**. PLY stores colour per vertex (use a colour attribute in your material); GLB includes a vertex-colour material. Save important exports before removing the app.

## How reconstruction works

The camera captures RGB, lens intrinsics and, when possible, ARCore's calibrated camera poses and aligned depth. Multiple views are projected into a shared coordinate frame. A TSDF (truncated signed distance field) fuses supported depth observations and extracts a coloured triangular surface. MiDaS v2.1 Mobile estimates inverse depth on the device; inferred values are used only when calibrated against independent observations and checked across views. With photos only, the experimental structure-from-motion path estimates camera motion using image features and multi-view evidence. The app rejects insufficient evidence rather than inventing a model.

[Google ARCore Depth API](https://developers.google.com/ar/develop/depth) · [ARCore supported devices](https://developers.google.com/ar/devices/) · [Intel MiDaS mobile release](https://github.com/isl-org/MiDaS/tree/master/mobile) · [OpenCV](https://opencv.org/)

### Important limitations

- This is an independent early release, not Polycam or KIRI Engine, and not a replacement for a calibrated industrial scanner.
- Android 10+, 64-bit ARM or x86_64; OpenGL ES 3.0. ARCore and its Depth API are optional. Google lists the Galaxy S23 Ultra as Depth API compatible, but a rooted device, OS modifications or an unavailable Google Play Services for AR installation can prevent tracking. Setting up Google's AR services may require internet once; reconstruction itself is offline.
- Both ARCore Raw and Automatic Depth are **estimated**, not physical LiDAR; Raw can be more accurate but does not require a hardware depth sensor. AR poses and depth can drift. Untracked photo-only models use arbitrary scale; no reliable lengths can be inferred. Meshes can contain holes, noise and background; unseen surfaces cannot be recovered reliably. Very glossy, uniform or transparent objects can fail. The neural model cannot recover absent observations.
- Detail depends on capture coverage, device memory and scene complexity. Large rooms demand more compute and memory. Stop or use Balanced if the phone becomes hot. No promise of a specific frame rate or render time on a real device.
- Examples and benchmark screenshots are explicitly **synthetic controlled fixtures**, not physical phone scan samples.

## Privacy and storage

Captured files and intermediate geometry remain in app-private storage. Exports go only to a location you explicitly choose through Android's Storage Access Framework. Camera permission is used for capture; notifications and a bounded wake lock support active reconstruction. No account, analytics, advertising SDK or app INTERNET permission. Google Play Services for AR is a separate system dependency with its own policies. Uninstalling or clearing PhotoRender removes local projects. Keep exported copies of important scans.

## Build from source

Requirements: Java 17+ (JDK 21 tested), Android SDK 36, Android build tools, internet for initial Gradle dependencies and model download. The Gradle wrapper is pinned. Set `ANDROID_HOME` or create a local `local.properties` with `sdk.dir=/path/to/android-sdk`.

```sh
git clone https://github.com/samilososami/PhotoRender.git
cd PhotoRender
./scripts/fetch-model.sh
./gradlew :app:assembleDebug
```

The optional model download fetches the official MiDaS TFLite model and verifies its SHA-256. It is included in distributed APKs. No model is downloaded while scanning. Development APK: `app/build/outputs/apk/debug/app-debug.apk`. Release APKs use a separate signing key; building locally does not require the official release key.

See the [release review and before/after comparison](docs/RELEASE-QUALITY.md), [model selection experiments](docs/AI-MODELS.md), [quantitative reconstruction evidence](tests/BENCHMARK_RESULTS.md) and [fixture reproduction guide](tests/README.md). See the [integration contract](docs/CONTRACT.md) for the frame and model formats, and [viewer notes](docs/VIEWER.md) for import/export details.

## Credits and licensing

Original PhotoRender code and synthetic example content: [MIT](LICENSE). MiDaS Mobile model: Intel ISL [MIT](app/src/main/assets/reconstruction/MiDaS-LICENSE.txt). OpenCV, LiteRT (formerly TensorFlow Lite) and AndroidX retain their upstream open-source notices; ARCore is a Google SDK subject to its own terms. Typeface and assets have their license notices alongside them. Third-party dependencies and model are not claimed as original PhotoRender work.
