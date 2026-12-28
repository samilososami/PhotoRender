# PhotoRender reconstruction bench

The generated pottery and room fixtures are original synthetic material, not phone scans. A separate real Kinect benchmark is documented below. The deterministic software renderer produces genuinely projected, perspective-correct, depth-tested views from known triangles. It does not warp a single photo. RGB, a 16-bit depth pass in millimetres (optical-axis Z), confidence, and OpenGL camera-to-world metadata share an optical center. Depth and RGB are separately rendered at their own pixel centers; the half-resolution depth principal point accounts for the half-pixel origin. This ideal controlled baseline excludes ARCore tracking drift, rolling shutter, motion blur, autofocus and sensor noise. Real-device accuracy is **not** inferred.

## Reproduce

From repository root, with Python 3, Pillow, NumPy, SciPy and a C++17 compiler:

```sh
OPENBLAS_NUM_THREADS=1 python3 tests/generate.py
python3 tests/evaluate.py path/to/pottery/model.ply --scene pottery --save tests/qa/reports/pottery.json
python3 tests/evaluate.py path/to/room/model.ply --scene room --save tests/qa/reports/room.json
python3 tests/evaluate.py path/to/untracked/model.ply --untracked
```

All generated captures, calibration, meshes and reports are private local outputs in ignored `tests/qa/`. The reconstruction must be run independently against one of these scan directories first; the evaluator never creates a reconstruction. Pass `--result` if its sidecar lives elsewhere.

| Directory under tests/qa | Data | Expected handling |
|---|---|---|
| pottery | 40 views in two orbits, original hollow wheel-thrown vessel with a hand-painted botanical frieze. 0.225 m diameter by 0.339 m tall. | Metric reconstruction in source world coordinates. Missing unseen underside is not an error. |
| room | 24 displaced viewpoints, original room with wooden worktable, shelf and books | Metric reconstruction of **observed** surfaces, not unseen surfaces behind the camera. |
| pottery-photos | Same JPEGs; only width and height in metadata | Genuine estimated geometry if feasible, or explicit rejection. Never claim metric scale. |
| pottery-tracked-rgb | Poses and intrinsics, no measured depth | Genuine triangulation, or clear explanation that measured depth is needed. |
| reject-identical | Six byte-identical photographs without camera poses | Reject, no fake model. |
| reject-empty-depth | Diverse tracked RGB, depth/confidence entirely zero in six views | Do not accept invalid depth. A genuinely validated RGB-only fallback is allowed. |

The mesh evaluator rejects invalid PLYs/indices, degenerate meshes, metadata mismatch and wrong metric labels. With no translation, rotation or similarity fitting, it samples **triangle interiors as well as vertices**, compares them to independently sampled source triangles for precision, and compares visible reference depth to the generated surface for coverage. Reprojected RGB is checked at nearby vertices. Baseline acceptance targets: ≥90% precision and ≥70% visible coverage at 8 mm for the tabletop object or 55 mm for the room; median RGB channel absolute error ≤40. These are engineering sanity thresholds for this exact synthetic fixture, not advertised product specifications. Untracked output has arbitrary coordinates and scale: structural tests do not establish shape accuracy.

The pottery and generated room designs and their rendered images are original to this project. The separately described TUM sequence is third-party material. The generator and original generated synthetic examples may be redistributed under the project's MIT license.

### Controls and direct geometry runner

`python3 tests/selfcheck.py` tests the evaluator independently using the source surface and a deliberately wrong 1000× unit scale. Those outputs are **oracles**, never app outputs. `reject-textureless-zero` combines constant gray RGB with zero depth and zero confidence; this is a mandatory failure for a reconstruction that requires real evidence.

`python3 tests/run_host.py tests/qa/pottery tests/qa/host/pottery/model.ply` compiles the product's unmodified Java fusion and surface extraction classes on a desktop JVM, downsamples the inputs to 200 pixels wide, and exercises the geometric core. It does **not** exercise Android capture, native ML, or the service. It intentionally does not write an app `result.json`; report-only metadata checks consequently fail on bare host PLY files. Only a separate Android app run can establish full pipeline behavior.

### Physical dataset: TUM RGB-D / Freiburg 1 Desk

`python3 tests/tum_desk.py` streams the official 344 MB gzip archive once (or accepts `--archive path.tgz`), retaining only a small subset of locally converted RGB JPEGs and registered depth. Nothing is published or redistributed with the repository. The script holds out every fourth target timestamp and records each actual RGB and depth timestamp. TUM motion capture poses are interpolated at image time; the coordinate conventions and TUM-recommended default pinhole intrinsics are documented in the generated provenance. Zero depth remains missing.

```sh
python3 tests/run_host.py tests/qa/tum-fr1-desk tests/qa/host/tum-fr1-desk/model.ply
python3 tests/evaluate_observed.py tests/qa/host/tum-fr1-desk/model.ply --save tests/qa/reports/tum-heldout.json
```

The held-out check casts the exported triangles into unused camera views and compares projected optical-axis Z to the real sensor observations over 0.2–5 m. Coverage and overlap residuals are **not** absolute ground-truth surface accuracy, and the original source is a Kinect recording, not an Android phone or ARCore scan.

Source: [TUM RGB-D Benchmark](https://cvg.cit.tum.de/data/datasets/rgbd-dataset), [file format/calibration](https://cvg.cit.tum.de/data/datasets/rgbd-dataset/file_formats), [download information](https://cvg.cit.tum.de/data/datasets/rgbd-dataset/download). J. Sturm, N. Engelhard, F. Endres, W. Burgard, D. Cremers, *A Benchmark for the Evaluation of RGB-D SLAM Systems*, IROS, 2012. The original TUM data and its transformed subset are [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), **not** the project MIT license.

For a separate natural-image photo-only challenge, the same importer also writes `tum-fr1-desk-photos` with the 27 training JPEGs and only width/height metadata. This subset must not be evaluated in metric/world coordinates without an independently documented alignment.

### Reproducible ablations

- `python3 tests/compare_modes.py --prepare` makes independent scan IDs with byte-identical capture inputs (including identical per-frame poses, intrinsics and depths), verifying their SHA-256. Run the Android pipeline in sensor-only QA and default hybrid modes on the respective IDs. Then run `python3 tests/compare_modes.py --sensor qa/pottery-audit-sensor --hybrid qa/pottery-audit-hybrid --save tests/qa/reports/android-ablation.json`. The comparator verifies measured-only really used zero neural depth, and compares precision, coverage, color, mesh size, and surface errors with no alignment. Keeping identical front-end input size matters: a desktop host core at 200px is **not** a controlled equivalent to an Android hybrid run.
- `python3 tests/degraded_depth.py` creates a reproducible 160×120 depth variant with irregular missing patches, boundary loss, 2 mm Gaussian perturbations and 2 mm quantization, while preserving source RGB and true poses. Use `--scene pottery` when evaluating its mesh. It is an artificial stress test, **not** a simulation of a specific phone's sensor or a claim that neural filling improves results.

With an already running isolated debug emulator and instrumented APK, the A/B invocations are:

```sh
python3 tests/compare_modes.py --prepare
./scripts/qa-fixture.sh pottery-audit-sensor balanced success pottery-audit-sensor false
./scripts/qa-fixture.sh pottery-audit-hybrid balanced success pottery-audit-hybrid true
python3 tests/compare_modes.py --sensor qa/pottery-audit-sensor --hybrid qa/pottery-audit-hybrid --save tests/qa/reports/android-ablation.json
```

Optional `python3 tests/novel_views.py path/to/pottery/model.ply` reprojects the actual exported PLY into 12 novel synthetic camera positions. It reports silhouette intersection-over-union, excess/missing silhouette, and optical-axis depth error versus a new render of the known vessel. Unlike Kinect holes, the synthetic studio void is known to be empty and can be evaluated as negative silhouette evidence. No alignment, pose fitting, or post-processing is applied.

For **untracked** runs that output recovered camera matrices, `python3 tests/evaluate_untracked.py path/to/model.ply --reference tests/qa/pottery --save tests/qa/reports/trajectory.json --aligned-output tests/qa/reports/trajectory-aligned-evaluation-only.ply` fits a rigid rotation, translation and one scale to alternating camera centres. The other centres **and all orientations** are withheld from the fit for diagnostics. With fewer than five matches or effectively collinear fitting centres, it explicitly reports insufficient independent support instead of presenting a meaningless score. The optional aligned PLY is for QA only and may be passed to `novel_views.py` or to the physical held-out checker; it never replaces the genuine arbitrary-unit export, and the recovered scale is **not a phone measurement**.

For a more underconstrained stress case, `python3 tests/degraded_depth.py --sparse` chooses eight alternating-elevation views around the full object and retains roughly 15% of their valid foreground depth. Compare direct (without neural completion) against each calibrated model in context: sufficiently sparse frames may also trigger multi-view stereo, which is independently identified in `result.json`. With only eight views, do not interpret a higher triangle count as better shape. Evaluate against the original `pottery` geometry and the separate novel cameras.

Selected verified outcomes with scope and caveats are collected in [Benchmark results](BENCHMARK_RESULTS.md).

`python3 tests/test_trajectory.py` checks the camera-only evaluator with a known similarity transform, intentionally corrupts a withheld camera (which must not be fitted away), and verifies refusal of an insufficient-camera case. Reference fixture authoring environment: CPython 3.14.8, NumPy 2.4.6, SciPy 1.17.1, Pillow 12.3.0 and GCC 16.2.0 on Linux x86_64. Different JPEG encoders may produce different byte hashes even when the geometric scene is unchanged.

For exact Euclidean distances at the same finite vertex/surface queries, run `python3 tests/exact_surface.py path/to/model.ply --scene pottery` (or `room`). Its independent C++17 BVH computes true point-to-triangle distance, not just nearest sampled reference vertices; analytical controls cover an interior face, edge and outside points. Use it when the nominal error approaches the density limit of the original bidirectional sampling estimate.

### Mixed source regression

After preparing the TUM fixture, `python3 tests/mixed_sources.py` creates four local test projects with the same 27 photographs: 20 from a single calibrated tracking origin and seven ordinary RGB views. `mixed-tum-auto` must reject the unresolved choice. `mixed-tum-missing` must reject a nonexistent origin. `mixed-tum-tracked` can use only its 20 calibrated views; the seven others are disclosed as unselected. `mixed-tum-photos` must intentionally discard every saved pose and depth map, use only image evidence and report relative units (or reject insufficient registration). Run each with the isolated Android instrumentation script; never use the synthetic fixture injector against a physical phone.

`python3 tests/depth_provenance.py` creates two otherwise identical calibrated synthetic pottery fixtures labelled raw and automatic estimated depth. They are **provenance controls**, not physical ARCore recordings. The instrumented engine must separately report raw versus smoothed samples; smooth-only input must not count as independent neural witnesses, and measured count must be zero for that case.


### Explicit provenance controls

For fixtures generated with an older checkout, `python3 tests/explicit_provenance.py` creates **new** local copies of the known procedural/TUM fixtures with their explicitly justified tracking origin and depth source labels. The original fixture folders and previous test outputs are untouched. This is a QA-only fixture conversion, not a way to infer an unknown origin or upgrade unlabeled depth in user projects. Current generators write the explicit labels directly.

- `explicit-unknown-origin`: recorded poses lack a tracking ID, and the requested `tracked:legacy` source must be rejected.
- `explicit-unknown-origin-auto`: the textured synthetic object has recorded poses and depth but no origin ID. Auto must use only RGB relative geometry or safely reject if registration fails; measured depth must remain zero in any result.
- `explicit-unknown-depth`: same calibrated synthetic source as the explicit smooth-depth control, but with missing depth provenance. Only estimated support may survive. It must not be counted as measured or independently corroborate neural detail.

Test these with the isolated Android fixture runner. The labels of the generated/physical references are known from their input provenance, not inferred from metadata shape.

`python3 tests/malformed_origin.py` creates three additional synthetic cases whose shared apparent tracking identifiers are JSON boolean, null and number values. The exact requested `tracked:false`, `tracked:null` and `tracked:123` sources must all reject: an identifier must be an actual non-reserved string, never a coercion of corrupted metadata. Run the normal isolated Android fixture runner with expected `error` for these cases.

### Repeated camera-centre controls (RGB-only)

Generate the painted-vase fixture using `python3 tests/reconstruction/unique_object.py` into a fresh output directory first. Then run `python3 tests/reconstruction/camera_repeats.py --source <fixture-root>/painted-vase-photos --out <fixture-root>`. Each synthetic JPEG-only project preserves the first translated pair or three translated viewpoints; other records are JPEG re-encodes with small brightness changes or a 2° in-plane roll. No pose, calibration or depth data is supplied to the reconstruction. These controls distinguish the number of files from actual translated camera positions. The independent host final-gate suite tests the surviving-landmark closure; the Android fixture runner additionally tests the end-to-end app path. For an isolated debug emulator copy generated `sfm-*` projects into `tests/qa/` and run `scripts/qa-fixture.sh <name> balanced <success|error> <unique-run-id>`. A partial successful reconstruction must report only surviving registrations, not all repeated files. A rejection must publish no new model.

### ARCore Raw provenance fixture

Run `python tests/reconstruction/estimated_depth_challenge.py --raw-only` to generate `raw-challenge-good`, `raw-challenge-biased` and `raw-challenge-blank`. All three use generated calibrated views and artificial maximum-confidence raw labels. The textured 1 m wall with matching raw estimate must complete with zero measured samples, nonzero raw estimated samples, zero smoothed samples, and no independent contradiction. The same wall with biased 2 m raw depth must reject before publication. With blank RGB, no independent contrary image evidence is available: the result may remain an approximate estimate, never a measurement. These cases are provenance controls, not actual ARCore captures.
