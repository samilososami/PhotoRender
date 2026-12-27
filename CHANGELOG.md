# Changelog

## 0.1.0 — initial preview

- Guided object and room captures with optional ARCore tracking and aligned camera depth.
- Local project library, photo import, source review, reversible exclusion and quality presets.
- Offline multi-view geometry reconstruction with validated poses, measured/stereo-first TSDF fusion and calibrated MiDaS completion, with explicit rejection of insufficient observations.
- Background foreground-service jobs, progress, cancellation and retention of original source frames.
- Interactive mesh inspection, vertex-colour/points/wire views, orthographic presets, reversible non-destructive trim and PLY/GLB export to Blender-compatible files.
- Actual synthetic reconstructed example and reproducible controlled QA fixtures.

This is an experimental first release. Controlled emulator and host-geometry results are documented in the repository; physical camera compatibility, real-world precision and sustained phone thermal performance remain unverified.
