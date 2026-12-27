# Reconstruction evidence

These checks distinguish an Android reconstruction, a host-side geometry check, and a real sensor recording. None is evidence of physical Galaxy S23 Ultra capture, device temperature or accuracy.

## Geometric core baseline (desktop JVM)

The app's Java fusion and surface extraction classes processed genuine perspective projections at 200 × 150. Coordinates and scale were evaluated as exported, without fitting.

| Original synthetic scene | Views | Vertices / faces | Median distance to sampled known surface | Known visible surface within tolerance |
|---|---:|---:|---:|---:|
| Pottery | 40 | 34,242 / 67,654 | 0.515 mm | 99.98% at 8 mm |
| Furnished room | 24 | 29,756 / 57,048 | 7.74 mm | 96.49% at 55 mm |

The known reference mesh was used **only for evaluation**, not as a reconstruction input. The private oracle positive control passes all checks; applying a deliberately wrong 1000× unit scale fails coverage and geometric precision. The data is idealized; these millimetre values are **not phone specifications**.

## Physical input baseline (desktop JVM)

The public [TUM RGB-D freiburg1_desk](https://cvg.cit.tum.de/data/datasets/rgbd-dataset) sequence contains real registered Kinect depth and motion-capture poses. The geometry core fused 27 frames into 44,086 vertices / 81,322 faces. Nine disjoint withheld views (2,052,935 valid sensor pixels at 0.2–5 m) were used only for evaluation. The exported surface projected onto 93.15% of valid sensor pixels, 75.29% were within 50 mm and 83.58% within 100 mm. Median absolute depth disagreement on overlapping pixels was 20 mm (90th percentile 103 mm). This measures agreement with unused **observations**, not absolute surface accuracy. Dataset attribution, conversion and reproducible commands: [test guide](README.md#physical-dataset-tum-rgb-d--freiburg-1-desk).

## End-to-end Android engine, x86_64 emulator (Balanced)

The actual Android `Reconstruction.run` read the contract-format scan, performed verification, integrated supported measurements and wrote the PLY plus its result metadata. This is stronger evidence than the desktop harness, but is **not** a physical ARCore capture or a timing promise for any phone.

| Synthetic input | Android output vertices / faces | Median distance to sampled known surface | Coverage of known visible samples |
|---|---:|---:|---:|
| Pottery, clean, 40 views | 34,242 / 67,654 | 0.515 mm | 99.984% at 8 mm |
| Room, clean, 24 views | 29,763 / 57,072 | 7.742 mm | 96.52% at 55 mm |

The clean pottery's direct-only and default hybrid runs produced a byte-identical PLY (SHA-256 `f890b114fc856f6122fedbd90754529d99ff50c0903a35a6993300585f71e7cb`). The neural gate correctly skipped all frames because measured depths sufficed. An earlier ungated build had 36.4% geometric precision at 8 mm and a novel-view silhouette IoU of 0.771: inference added a shell beyond the observed object. Restricting neural inference to supported holes and preserving measured surfaces lifted the same tests to 100% precision and 0.990 silhouette IoU. Known background overdraw fell from 29.76% to 0.35% of reference object area.

![Withheld-view comparison of the initial and corrected Android meshes, using the same synthetic source and camera.](../docs/media/neural-guard-comparison.png)

### Which neural estimator?

Forty view-aligned degraded images used 160 × 120 depth with irregular holes, quantization and noise. On identical inputs and the same CPU emulator:

| Mode | Verified neural depth samples | New neural voxels | Median distance to sampled surface | Neural inference over 40 views | Total measured engine time |
|---|---:|---:|---:|---:|---:|
| Direct only | 0 | 0 | 0.6003 mm | 0 s | 3.690 s |
| Calibrated MiDaS | 6,662 | 2,454 | 0.5985 mm | 10.709 s | 17.156 s |
| Calibrated Depth Anything V2 Small, QA candidate | 11,914 | 2,407 | 0.5997 mm | 105.223 s | 111.317 s |

All three stayed around 99.999% precision and 99.862% coverage at 8 mm: **this redundant fixture did not establish a meaningful accuracy improvement from either network**. MiDaS was almost ten times faster than the alternative for comparable output here. Times measure one run, not repeated device benchmarks. Adaptive neural completion is not needed for every scene; absence of evidence should result in holes or a clear rejection, not a denser-looking reconstruction.

On the harder **eight-view** stress test, only 15.79% of foreground depth pixels remained. Each mode also verified 23,051 stereo depth samples. The direct baseline covered 76.22% of visible reference points at 8 mm (novel-view silhouette IoU 0.578); MiDaS covered 76.26% (0.581, 2.168 s neural inference), and Depth Anything V2 covered 76.67% (0.585, 44.168 s neural inference). All exceeded 99.8% precision on the geometry they did produce, but the incomplete silhouettes matter: **well-located triangles are not the same as a complete model**. The alternative added the most coverage, by 0.45 percentage points versus direct fusion on this particular fixture.

### Exact surface distance cross-check

The original evaluator uses dense samples on both sides; a nearest sampled point can sit several millimetres from a query even when the underlying planes coincide. A second, independent BVH evaluator (`tests/exact_surface.py`) queries the exact closest point **anywhere inside the reference triangles**, and reverses the query against the exported triangles for coverage. On the clean Android pottery it gives median / 90th-percentile forward distances of **0.185 / 0.474 mm** and 99.986% visible coverage at 8 mm. On the ideal synthetic room they are **0.723 / 3.701 mm** and 96.526% visible coverage at 55 mm. Neither result is intended as a physical measurement claim.

## Physical input through the real Android engine

A separate instrumented Android run processed the 27 non-held-out TUM desk inputs end to end using the calibrated Depth Anything V2 candidate: 44,090 vertices, 81,338 triangles. In the nine withheld real views, the projected mesh covered **93.154%** of valid sensor pixels; **75.296%** were within 50 mm and **83.589%** within 100 mm. Median / 90th-percentile absolute depth disagreement on overlapping pixels: **20 / 103 mm**. The app retained 585,616 measured and 465 supported neural samples; the candidate added only five previously unsupported voxels. Its single shared-emulator run spent 508.155 seconds in inference (538.004 seconds total). These are *not* Galaxy S23 Ultra timings. This sequence tests the Android reconstruction path on genuine Kinect images and observed depth, **not** Android camera capture, not full scene ground truth, and not a handheld phone scan.
