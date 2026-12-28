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

## Detail source-colour check (host JVM)

This independent colour-only test uses the same production fusion and vertex-colour classes outside Android. Eight synthetic pottery photographs are reserved and never supplied to geometry or colour refinement. Additional interleaved photographs validate the proposed colours **locally at each vertex**. The unchanged Detail mesh's mean absolute RGB error at depth-consistent visible pixels on the eight unseen images decreased from **9.42 to 6.36 (32.5%)**, median from 4.33 to 2.67. The coordinates and triangle indices have an identical hash before and after. On real TUM data, a separate colour-only trial rejected the proposal and left the mesh and nine-view held-out RGB error exactly unchanged (22.63). Room and Balanced do not run this colour pass.

![Same held-out synthetic image, fused vertex colours, and locally validated high-resolution source colours.](../docs/media/detail-color-comparison.jpg)

These are host-side tests, not Android camera quality or a physical phone claim. Reproduce after preparing fixtures: `python tests/reconstruction/color_experiment.py --out /tmp/photorecon-color --tum` (omit `--tum` if TUM data is absent).

## Android reference runs with MiDaS and without tracked depth

The MiDaS build, with its normal 20-view budget, produced the same binary result as direct fusion for the 27 calibrated TUM photographs: 44,086 vertices, 81,322 triangles. The nine withheld sensor views had 93.154% valid-depth projection coverage, 75.291% within 50 mm and 83.582% within 100 mm (median 20 mm, 90th percentile 103 mm on overlapping pixels). Neural inference took 9.794 s in that throttled shared emulator run; no previously unsupported voxel was added. This is why the larger candidate is not distributed.

With known camera poses but **no sensor depth** on the synthetic 40-view pottery, multi-view stereo and calibrated MiDaS fused 203,717 verified stereo samples and 2,436 supported neural samples (604 additional voxels), producing 39,374 vertices / 75,002 triangles. Independent reference precision was 94.106% at 8 mm and visible coverage 98.823%. These figures test the calibrated image-only depth path, not photo-only camera recovery.

A separate real RGB-only TUM sequence deliberately omitted depth, intrinsics and poses from all 27 input frame records. The Android engine registered 9 views and produced a **partial, relative-scale** mesh of 6,231 vertices and 9,714 triangles with no measured-depth samples. After an independent similarity fit using only alternating recovered camera positions, the four withheld reference camera centres had 46.0 mm RMS disagreement and the withheld orientation median was 6.56°. In that evaluation-only alignment, the nine withheld depth photographs had just 24.29% projection coverage; only 4.23% of all valid sensor pixels were within 50 mm, and depth disagreement on overlapping pixels was 103 mm median. The actual photo-only export remains in arbitrary units. These modest results are a reason to recommend tracking for real spaces and label standalone photogrammetry experimental, rather than a metric or complete scan claim.

## Merged release-candidate regression

The revised independent-depth and source-selection gates reproduced the original clean calibrated synthetic pottery and room **byte-for-byte**, as well as the degraded 40-view MiDaS-capped mesh and the calibrated physical TUM mesh. Synthetic evaluation remained 100% precision / 99.984% visible coverage (pottery at 8 mm), 100% / 96.520% (room at 55 mm), and 99.999% / 99.862% (degraded pottery at 8 mm). The 20-view MiDaS cap stayed enforced. In the revised Android Detail color test, 61,945 of 81,275 vertices qualified for the local improvement (rather than 78,821 under the old global-only gate); the XYZ/triangle-index hash was exactly equal to both original no-color and original globally refined meshes. The external host hold-out color improvement is reported above, not inferred from the number of recoloured vertices.

### Positive RGB-only object on Android

A separate original asymmetric painted ceramic with nonrepeating surface detail provided 36 synthetic RGB photographs with **no lens calibration, pose, depth or truth geometry** in the input records. The merged Android engine recovered 28/36 camera views, produced **49,162 vertices / 97,544 triangles**, with 191,775 verified stereo samples and 1,316 supported neural samples (280 added voxels), no measured depth, and relative units. It evaluated 20 MiDaS views (10.942 s neural inference, 93.484 s total in the shared emulator). On an independent evaluation-only similarity fit using 14 alternating camera centres, the other 14 camera positions had 7.60 mm RMS residual, median rotation disagreement 0.899°. After applying that same *external evaluation-only* similarity to the synthetic surface reference, the sampled surface precision was 99.858% and observed coverage 99.987% at 12 mm, median sampled distance 2.21 mm. The exported mesh has never been rescaled or aligned to the reference. These are controlled synthetic high-texture results, not a physical phone scan or accuracy specification. A separate mixed-K real sequence was safely rejected for insufficient independent registration, illustrating why tracked capture is recommended for rooms. See [the fixture and reproduction guide](reconstruction/UNIQUE_OBJECT.md).

In the historical pre-B24 provenance-label control, the calibrated synthetic raw label produced 245,179 raw depth samples then incorrectly assigned independent-measurement privileges and no smoothed samples. The otherwise identical automatic/estimated-depth label produced 245,178 smoothed samples and **zero measured/raw or neural samples**. Both produced the same vertex and triangle counts (34,242 / 67,654). The synthetic dataset is identical except for provenance; this demonstrates gating/accounting, not comparative performance of real ARCore APIs. The actual engine also rejected duplicate/textureless/repetitive inputs, cancellation, and a critical-temperature report (the latter injected only into the isolated emulator; reset was verified), without publishing a new mesh.

## Stable direct-evidence closure (controlled host comparison)

A five-camera regression demonstrated that initially accepted stereo estimates could lose their only witnesses when other estimates were rejected during validation, yet still authorize a learned depth pixel. The correction removes unsupported estimates simultaneously until their remaining witnesses are stable. A bounded reciprocal/physical-witness fallback preserves verified geometry if convergence work reaches its cap. Test cases retain valid stereo-only reciprocal observations; they do not require a raw depth sensor.

The following host comparison reuses the **same recovered poses and original depth samples**, including stereo estimates, in both modes. Candidate closure is not credited for adding geometry. On the deliberately difficult sparse scene, some prior coverage depended on estimates that did not have surviving corroboration.

| Host fixture / measure | Before stable closure | After stable closure |
|---|---:|---:|
| Sparse pottery, known visible samples within 8 mm | 80.413% | 77.236% |
| Sparse pottery, surface precision within 8 mm | 99.686% | 99.715% |
| Sparse pottery, median sampled surface distance | 1.084 mm | 1.074 mm |
| Painted-vase RGB-only, visible reference within 12 mm | 99.990% | 99.990% |
| Painted-vase RGB-only, surface precision within 12 mm | 99.791% | 99.791% |
| Real TUM RGB-only with supplied calibration, projected held-out depth coverage | 34.639% | 33.952% |
| Real TUM RGB-only, held-out valid depth within 50 mm | 10.726% | 10.694% |
| Real TUM RGB-only, median depth disagreement on overlap | 75 mm | 74 mm |

Both RGB-only models remain **relative-scale**; their reference geometry/depth comparisons use an evaluation-only similarity derived from corresponding training camera positions, not a scale recovered from the images or a geometry-only alignment. TUM reconstruction is partial and is not evidence that arbitrary handheld images will succeed. All measures are fixture-specific, not Galaxy S23 Ultra accuracy.

In the same single-core duty-capped host runs, verification CPU time was 0.15→0.31 seconds (sparse), 1.10→2.12 seconds (painted vase), and 0.42→1.16 seconds (TUM). These are verification-stage CPU times, excluding feature extraction, stereo matching, inference and meshing, not physical-device runtimes. Sparse and TUM converged after thirteen passes and the painted object after five. Forcing the conservative fallback after one pass still retained 76.320% visible sparse coverage at 8 mm and 99.757% precision. The production budget permits up to 32 simultaneous pruning passes and uses an internal bounded-memory witness cache. The deliberately forced low-budget regression is not a user-facing mode.

Run `tests/reconstruction/run.sh` to reproduce the five-camera orphan rejection, forced-budget fallback, stable reciprocal stereo-only support and earlier geometry checks.

### Final Android closure regression

The final bounded witness-closure build again reproduced the earlier calibrated synthetic object, room, degraded object, Detail-colour object and real calibrated TUM mesh **byte-for-byte**. Actual Android sparse-eight input remained above the controlled target: **18,315 vertices / 30,956 triangles**, 21,773 stereo and 26 supported neural samples; 99.759% precision and 72.599% visible coverage at 8 mm. The tracked RGB-only 40-view input produced 39,204 vertices / 74,752 triangles, 203,500 stereo and 2,420 supported neural observations, precision 94.283% and coverage 98.818% at 8 mm. The final RGB-only painted object registered 28/36, 49,195 vertices / 97,624 triangles with zero measured depth, 191,714 stereo and 1,313 supported neural samples (283 additional voxels). The external evaluation-only synthetic similarity comparison measured 99.848% precision and 99.987% observed coverage at 12 mm, median 2.205 mm sampled distance. Camera alignment was unchanged. These remain fixture-specific results, and the original photo-only PLY is not scaled to metres.

In the final Android build, the real no-K RGB-only room sequence still registered 9/27 and exported a relative partial mesh (5,988 vertices / 9,358 faces; no measured depth). External evaluation-only observed projection coverage was 23.33%, just 4.174% of all valid withheld sensor pixels within 50 mm and 102 mm median disagreement on overlapping pixels. This confirms the limitation rather than presenting it as a complete room recovery. In the pre-B24 engine, both labelled synthetic raw and smoothed-only direct controls retained the 34,242-vertex/67,654-face mesh and provenance separation; smoothed-only retained 245,178 estimated samples and zero measured/neural samples. Raw is an estimate too; pre-B24 metadata is historical and not evidence of physical measurement.


## Dense estimated-depth contradiction regression (host JVM)

A controlled textured plane at true axial Z=1 m is seen at three calibrated camera centres, separated by 0.12 m. Identical photographs with no supplied depth independently reconstruct a plane at median 1.006 m; before the additional check, providing synthetic, consistently biased Z=2 m automatic depth suppressed stereo and reconstructed a wrong plane at 2 m. The revised production gate runs isolated stereo without using the estimated map as its search prior. The figures below are verified temporary stereo samples, **not fused samples or physical sensor measurements**:

| Controlled inputs | Challenged views | Verified temporary stereo samples | Contradicting views | New render |
|---|---:|---:|---:|---|
| Biased depth, textured | 3 | 18,144 | 3 | Rejected before fusion |
| Matching depth, textured | 3 | 18,144 | 0 | Existing fusion route |
| Biased depth, textureless | 3 | 0 | 0 | Existing estimated route |
| Partial 8% estimated support | 3 | 18,144 | 0 | Existing fusion route |
| Mixed independent reference and biased estimated depth | 2 | 9,792 | 2 | Rejected before fusion |
| Mixed independent reference and matching estimated depth | 2 | 9,792 | 0 | Existing fusion route |

The desktop tests additionally confirm the raw-only, photo-only and sparse-input bypass, and no mutation of any input depth or support maps. Run `tests/reconstruction/run.sh`. Generate independently textured equivalent Android fixtures with `python3 tests/reconstruction/estimated_depth_challenge.py`. An inconclusive challenge, especially on blank or low-parallax surfaces, is not proof of correct depth. All tests are controlled synthetic data, not an ARCore capture or a report of how often real depth errors occur.

### Follow-up: substantial contradiction within a narrow estimated footprint (host JVM)

The preceding Android partial control (a vertical strip of estimated depth covering 8% of the image) published 1,148 vertices, all at Z=-2 m, even though its independent textured reference plane was at Z=-1 m. All 18,144 temporary stereo verifications were available, but the prior guard required contradictory pixels to occupy at least 10% of the entire image. The revised narrow-footprint check requires a majority of the available estimated footprint to conflict, enough cross-view agreement of the contradicted estimates themselves to plausibly survive as geometry, and the same absolute support, spatial spread, and displaced independent-parallax checks. Its matching full-depth controls are unchanged; no stereo evidence means no additional rejection.

| Additional controlled inputs (desktop JVM) | Challenged views | Verified temporary stereo samples | Contradicting views | New challenge gate |
|---|---:|---:|---:|---|
| 8% biased estimated strip, textured | 3 | 18,144 | 3 | Rejects before fusion |
| 8% matching estimated strip, textured | 3 | 18,144 | 0 | Does not veto |
| 8% biased estimated strip, textureless | 3 | 0 | 0 | Inconclusive; does not veto |
| 8% biased estimated strips, independent correct center reference | 2 | 9,792 | 0 | Does not veto unsupported prior |
| 8% matching estimated strips, independent correct center reference | 2 | 9,792 | 0 | Does not veto |

The host suite now exercises 73 estimated-depth assertions, including unchanged input support/depth masks. "Does not veto" is a result of the challenge itself, not proof that the full reconstruction will succeed or that depth is accurate; the unchanged downstream fusion checks still apply. The expanded fixture generator produces JPEG/depth/pose inputs for these separate Android controls.

The physically matching sparse positive follows the same world strip across the displaced camera projections. Retaining a fixed image-centered stripe at true 1 m would provide no overlapping depth footprint and failed the unchanged downstream fusion gate in both builds. The earlier biased stripe's files remain byte-identical. An additional desktop direct-core A/B on the generated JPEG/depth controls (same pose, intrinsics, stereo challenger, cross-view depth verification and TSDF extraction; no Android runtime or neural inference) rejected the biased strip in the revised build; its prior build had generated 1,148 vertices/1,630 faces at the wrong depth. The corrected world-aligned positive produced 2,624 vertices/4,890 faces at exactly Z=-1 m under both builds. Six accepted control meshes, including both world-aligned positives, were byte-identical across versions. The mixed biased narrow control had insufficient surviving direct depth views under both builds; the new challenge does not spuriously veto the remaining independent observation.


### Ordinary stereo remains independent of sparse estimated depth (B24 host JVM)

A calibrated 100×80 synthetic textured plane at true Z=1 m, observed at three translated camera centres, carries either no prior, a correct 4%-coverage estimated stripe at Z=1 m, or a biased stripe at Z=2 m. The stripe follows its claimed world position across views, so the false depth has consistent geometric support despite being photometrically wrong. Before B24 the ordinary matcher narrowed its inverse-depth hypotheses from the incorrect prior to Z=[1.3,3.1] m, excluding truth. It verified no stereo samples and published 1,312 vertices / 2,282 faces all at Z=2 m. In B24 unverified estimates neither choose the range nor rank ordinary stereo neighbours. The bounded independent challenger now also examines sparse estimates when they could meet its existing 64-sample absolute contradiction threshold. A substantial contradiction prevents publication; matching sparse depth remains available.

| Controlled input | Temporary challenge verified stereo / conflicting views | Ordinary stereo verified (host ablation even on veto) | Published-path direct mesh |
|---|---:|---:|---|
| No prior | 0 / 0 | 18,144 | 21,661 / 42,722, all vertices within 0.05 m of true plane |
| Matching 4% estimated prior | 18,144 / 0 | 18,144 | 21,904 / 43,182, all vertices within 0.05 m; 96 estimated samples retained |
| Biased 4% estimated prior | 18,144 / 3 | 18,144 | Rejected before fusion |
| Biased 4% raw-label prior | 18,144 / 3 | Not evaluated | Challenge rejects |

Host tests exercise the production geometric core without Android decoding or neural inference. The test also checks that a sparse footprint below the absolute challenge minimum cannot set the ordinary depth interval. An inconclusive challenge still is not proof of correct depth. Run `tests/reconstruction/run.sh`. Equivalent calibrated Android input fixtures are generated via `tests/reconstruction/estimated_depth_challenge.py --sparse-only --out <new-directory>`.
