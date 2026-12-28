# Positive photo-only object fixture

The original symmetric pottery has repeated ornament and is intentionally difficult for view registration. This separate deterministic fixture adds an asymmetric ceramic profile and a genuinely nonrepeating painted surface fixed in world coordinates. It uses 20 nearby lower-elevation and 16 nearby higher-elevation perspective views, a 640 × 480 original image and independent metric depth at 320 × 240. No external images, logos or fiducial overlays are used. This is a rendered fixture, not a physical camera test.

Generate in a new directory (the script refuses to overwrite an existing fixture):

```sh
python tests/reconstruction/unique_object.py --out tests/qa
```

- `tests/qa/painted-vase/`: calibrated metric camera poses, lens parameters and aligned depth; optional tracked test.
- `tests/qa/painted-vase-photos/`: byte-identical copies of the 36 JPEGs. Every frame JSON has **only width and height**; no pose, lens parameters, metric depth, feature points or truth mesh. The source is explicitly `photos`. This is the actual photo-only test input.
- `tests/qa/truth/painted-vase/`: known reference surface and texture, solely for offline evaluation (never include in app test inputs).

A host JVM test invokes the actual OpenCV SfM, stereo, reprojection validation and TSDF extraction from the production source, with one OpenCV thread and the JPEG files alone. It uses host ImageIO, an available desktop OpenCV Java/JNI build and no neural inference. It is not a full Android pipeline. Example using an installed matching OpenCV 4.x desktop jar plus JNI path:

```sh
SRC=app/src/main/java/com/samilososami/photorender
CLS=$(mktemp -d)
javac --release 17 -cp "$OPENCV_JAR" -d "$CLS" \
  "$SRC"/ReconScene.java "$SRC"/ReconVolume.java "$SRC"/ReconSfm.java "$SRC"/ReconStereo.java \
  tests/reconstruction/UniqueObjectFixture.java
nice -n 10 java -Xmx220m -XX:ActiveProcessorCount=1 -cp "$CLS:$OPENCV_JAR" \
  -Djava.library.path="$OPENCV_JNI" com.samilososami.photorender.UniqueObjectFixture \
  tests/qa/painted-vase-photos tests/qa/host/painted-vase-photos
```

A matching native library must be on the process's library search path. The output folder must not already exist. For Android, run the ordinary instrumentation fixture against the RGB-only folder:

```sh
./scripts/qa-fixture.sh painted-vase-photos balanced success painted-vase-photos-android true midas
```

The expected result is relative-scale surface triangles, with actual visual camera registration and zero measured depth samples. The exact reference need not match if the valid scan is partial; reject a geometrically unreliable output rather than scoring a meaningless mesh by vertex count. Evaluate the output (separately from generation) using:

```sh
python tests/reconstruction/unique_object_quality.py tests/qa/host/painted-vase-photos/model.ply \
  --fixtures tests/qa --save tests/qa/reports/painted-vase-photos-host.json
```

Substitute the Android PLY path for the Android evaluation. This fits only a proper similarity using alternating recovered camera positions against the external reference, then evaluates the remaining camera poses; the transformed object's surface and visible-depth coverage are assessed against dense reference samples. No geometry-only ICP or ground-truth alignment participates in the scan itself, and the original PLY is not rewritten or treated as metric.

## Observed host result

Actual host run (desktop OpenCV 4.10.0, single-core duty-capped; Android uses its own bundled OpenCV version): **28/36 registered views**, 49,870 vertices, 98,886 triangles, 190,318 verified stereo samples and zero measured depth samples. The exported model is relative-scale. A camera-centre similarity fitted on 14 alternating registered references and evaluated on the other 14 gave 8.38 mm translation RMSE in **external reference coordinates** (0.77% of trajectory diameter), median rotation residual 1.06°. After applying that same evaluation-only similarity, the known synthetic surface check returned 2.04 mm median sampled distance, 99.79% precision and 99.99% observed reference coverage at 12 mm. These figures are for a deliberately high-texture synthetic case; no metric scale was recovered from the images, and the original PLY was never rescaled. This is a separate positive controlled test, not evidence that arbitrary handheld photos will register or a promise of physical-device accuracy.
