# Before and after the first implementation review

PhotoRender is an engineering field preview. We preserved the original candidate before addressing demonstrated issues, and retain the evidence for the resulting release. The product intentionally does not promise full recovery of an unobserved surface, industrial precision or a guaranteed phone runtime.

| Original candidate | Revised implementation |
| --- | --- |
| One tracked source could silently discard a much larger ordinary-photo pass. | An explicit source choice selects a single tracking origin or all RGB photographs, with clear unit/coverage notes. Saved poses and depth are ignored in RGB-only mode. |
| Two duplicate camera positions could be counted as independent depth evidence; automatic ARCore depth was not separated. | Independent witness rays require distinct positions and parallax. Automatic smoothed depth is downweighted and reported separately. |
| Global validation could repaint locally unverified regions. | Independent per-vertex validation preserves untested or worsened regions; geometry and indices are unchanged. |
| A corrupt sibling project could prevent a healthy render, and a delayed cancellation could replace terminal status. | Per-project admission, generation-specific cancellation and serialized terminal publication; 200 host races plus real Android regression tests. |
| Soft focus could hide the next movement/overlap cue. | Focus is secondary to next-action guidance, and source limitations appear before capture. |
| The download buttons went to a release index; the film's small view hid the real app. | Versioned ARM64 direct download, separate alternative builds, clearer evidence navigation, and a larger genuine viewer shot. |

## Film comparison

The same timecode in the original (left) and revised (right) encoded movie, displayed at a narrow video width. Both show genuine emulator footage; the second edit enlarged its demonstrated viewport, not the underlying geometry quality.

![Original and revised viewer crop at the same timecode](media/film-crop-comparison.jpg)

## Verification scope

See the [quantitative reconstruction evidence](../tests/BENCHMARK_RESULTS.md), [fixture and reproduction guide](../tests/README.md), [model ablation](AI-MODELS.md), and [photo-only painted-vase fixture](../tests/reconstruction/UNIQUE_OBJECT.md). Host tests validate geometry, source policy, file publication, crop and export; actual Android emulator tests exercise capture and reconstruction. Blender imports were tested using the exported colour formats. Web tests cover desktop and mobile widths, keyboard and touch, the real local PLY demonstration, no-WebGL fallback, and film playback. A real S23 Ultra capture remains untested. The visual appearance of a test fixture is never used as evidence that arbitrary handheld scans will succeed.

For release packages, `scripts/verify-release.sh path/to/PhotoRender.apk` is a read-only check of the actual signature, APK native-library 16 KiB alignment (ELF LOAD segments and ZIP entries), ABI metadata, non-debuggable packaging, bundled model hash and absence of internet/general storage/phone-state permissions. It never uses the private signing key.

The shipped versioned APKs are signed with a dedicated RSA release certificate (the public SHA-256 certificate fingerprint is `1aea16af762253befa74d621c6cab66a61b3e7ebd9ce1d33041e022664e57f8b`). The release includes the file checksums. The private key is not part of this source repository.

A fresh installation of the exact signed universal release in the isolated x86_64 Android emulator confirmed that it was non-debuggable, opened the embedded actual synthetic example, switched to points and exported its original PLY through Android's document picker. The externally saved export was byte-for-byte identical to the embedded 34,242-vertex / 67,654-face source PLY. ARM64 package structure, bundled model and signing were independently checked; the phone itself was not modified or tested. Earlier debug integration tests covered real GLB/PLY exports, cropping and Blender imports.

A subsequent independent review also reproduced a subtle support-order error: a neural sample could be counted even when both geometric witnesses were themselves rejected. Verification now first retains the direct masks, then admits neural samples only against retained distinct-view independent witnesses; the original contradiction veto is preserved. Reciprocal stereo remains usable without a depth sensor. Capture Finish and project admission share the same coherent-pass eligibility, so two RGB-only calibrated views from one tracking origin qualify structurally while two unrelated one-view passes do not. The web viewer announces the selected specimen, and a simulated missing mesh displays an honest static fallback instead of claiming download availability. The official release verifier now checks the pinned signer and exact ABI variant.

A related direct-witness chain counterexample also informed the final engine: pruning stereo/smoothed estimates is monotone and bounded; each remaining estimated witness must itself retain independent support (or a stable reciprocal estimated pair). At the iteration limit, a conservative anchored/reciprocal subset is retained instead of failing a whole legitimate scene or silently accepting an orphan. In the sparse controlled host test this intentionally trades 3.18 percentage points of visible coverage for slightly better precision; the high-texture painted example retained effectively identical reference coverage. See the [benchmark results](../tests/BENCHMARK_RESULTS.md) for exact scope and numbers.

The final Android witness-closure regression covered clean/degraded/sparse synthetic objects, a synthetic room, real calibrated RGB-D, tracked RGB-only, untracked painted RGB-only, real partial untracked room, explicit mixed-pass selection, raw/smoothed provenance labels, invalid input rejection, active cancellation and an emulator-only critical-temperature report. All designated acceptance cases met the controlled targets; invalid cases produced no new mesh. This does not imply compatibility or performance on an untested physical handset.

The final exact signed universal build was also freshly installed and exercised on the dedicated Android emulator. Its actual GLB export through the Android picker preserved all 34,242 vertices, 67,654 triangle indices and exact linearized vertex colours from the embedded example. Blender 5.0.1 independently imported that exact GLB and retained both geometry counts and its `Color` attribute. This complements the earlier signed PLY byte-identical check.
