# Release workflow

1. Verify the pinned original MiDaS asset with `scripts/fetch-model.sh`.
2. Build the debug APK and instrumentation APK; run the fixture, UI, capture, viewer, geometry and lint checks on a dedicated Android emulator. Test on a real ARCore-compatible phone before claiming device-specific performance.
3. Set `versionCode` (monotonically increasing) and `versionName` in `app/build.gradle` and update `CHANGELOG.md`.
4. Use the existing PhotoRender release signing key to produce the ARM64 and universal release variants. `scripts/build-release.sh arm64-v8a` and `scripts/build-release.sh arm64-v8a,x86_64` run the pinned wrapper, align and sign the APK. The script expects a private PKCS#12 key store and password file under `PHOTORENDER_KEY_DIR` (default: `~/.local/share/PhotoRender/signing`). Do not commit the key store or password. Retain a protected backup of the release key; updates need the same signing identity.
5. Verify the output with Android `apksigner`, `zipalign`, manifest permissions, ABI list and SHA-256. Test the signed universal APK on an emulator. APKs are delivered through GitHub Releases with a checksum file, not through an auto-update server.
6. Upload the reviewed source commit and release assets. The static website lives in `site/`; deploy only that directory. Test the public custom domain, image/video media and download links. Do not upload `.env` files, signing material, captured private photographs or local QA datasets.

An optional read-only [GitHub Actions workflow template](ci/android.yml) builds a debug app without the release signing key. To enable it, copy it to .github/workflows/android.yml using a GitHub credential authorized for workflow changes. Official release signing happens locally and only with the appropriate owner's key.

`./scripts/verify-release.sh path/PhotoRender-vX.Y.Z-arm64.apk` (or `-universal.apk`) additionally enforces the published PhotoRender certificate fingerprint and exact ABI set. To verify a separately signed development build, supply its independently known `PHOTORENDER_CERT_SHA256`; for a nonstandard file name also provide `PHOTORENDER_EXPECT_ABIS` (`arm64-v8a` or `arm64-v8a,x86_64`). Do not treat a valid signature from an unknown key as proof of official origin.
