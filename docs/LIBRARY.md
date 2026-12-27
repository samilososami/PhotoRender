# Local projects and reconstruction

**New scan** opens a private workspace for an object or room. Give it a name, choose Balanced or Detail, then open the camera or import photos. Cancelling the system picker leaves an empty draft. Use **Manage** in a project to rename or delete it. Delete asks for confirmation and never removes photos from the phone’s gallery or files previously exported.

## Source frames

- The system document picker grants access only to the images you select. No permission to read the entire gallery is needed. The importer fixes display orientation, converts to sRGB JPEG and limits the long edge to 2,304 pixels. The original external files are unchanged. Working copies do not preserve EXIF/location data, and an imported photo does not acquire a synthetic camera pose.
- Identical imported working copies are skipped. The importer reports copied, duplicate and unreadable counts. Stop the job to retain already committed photos. If Android stops the process, return and select the remaining photos again.
- Tap a thumbnail or **Review source frames** to inspect source images, sizes, and whether a frame has tracking/depth metadata. **Exclude this frame** skips the view in the next reconstruction without removing the original. **Include this frame** reverses it. A previous model remains available until a replacement has successfully finished.
- For a photo-only scan, use at least three distinct overlapping views (12–30 is a more useful starting range), move around the subject, keep the same lens and avoid glass, moving subjects and featureless surfaces. At least two suitable depth-tracked views are required for a measured-depth reconstruction. More photos cannot compensate for a lack of parallax.

## Background behavior

One project reconstructs at a time. Progress is displayed in the project and in a foreground-service notification, with cancellation controls. On Android 13+, notification permission makes that notification visible in the shade; denying it does not prevent local processing. The app takes a bounded, 45-minute partial CPU wake lock during a reconstruction, releasing it on job completion; it does not keep the display on. OS memory pressure, device-specific battery controls, force-stop or reboot may still interrupt work. Reopen the project and use **Reconstruct** to restart from its retained frames. This is a new pass, not an algorithm checkpoint resume.

Reconstruction uses an isolated private work area. Previous model files are restored if publication is interrupted. Original images are not replaced by reconstruction. If the engine cannot produce verified geometry, it reports an error, not a demonstration model. Source photos and meshes are app-private; export a model before uninstalling or clearing app storage.

If the build includes **Explore example**, that entry is a reference reconstructed from synthetic input frames, not a camera capture. Its model is copied from the bundled asset lazily when selected and is not mixed into the count of personal projects.

## Reproducible checks

`tests/home/run.sh` runs the production file-transaction and view-selection helpers on a JVM. `tests/home/ui.py` drives a named Android emulator for library or foreground reconstruction QA. `tests/home/import_saf.py` drives real system picker selection and verifies generated private metadata. Both device scripts reject physical devices and never clear application data. A seeded synthetic fixture exercises reconstruction; it does not measure phone camera quality or thermal behavior.
