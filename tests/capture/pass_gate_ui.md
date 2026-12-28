# Pass-aware capture admission live UI regression

Use **only** after root installs the desired debug build and grants the dedicated PhotoRenderQA emulator. The four named projects are synthetic UI fixtures; they exist solely to check admission. They must never be shown as scans from a real camera.

Prepare fixture projects without a device:
    
    python3 tests/capture/prepare_pass_gate_fixtures.py qa/capture-gate-fixtures-b12
    bash -n tests/capture/inject_pass_gate_fixtures.sh

After exclusive grant:

    tests/capture/inject_pass_gate_fixtures.sh qa/capture-gate-fixtures-b12
    source tests/capture/qa_helpers.sh
    QA_OUT="$PWD/qa/capture-gate-b12"
    mkdir -p "$QA_OUT"

Open each named fixture by launching the normal project page:
    
    qa_device shell am start -n "$PKG/.MainActivity" -a photorender.OPEN --es scan_dir "/data/user/0/$PKG/files/scans/EXACT_UUID"

Use current UI labels or XML-confirmed coordinates; if UI dump does not produce current XML, use unaltered screenshots and retry only as needed. Never rely on stale screenshot.

1. rgb2: 2 calibrated, no-depth views in one session. Project provides Reconstruct. Add views opens draft continuation, whose Use saved views action is present. Select it → Finish with 2 views → Finish pass → returns project Draft 002. This is eligibility, not a reconstruction result.
2. split2: 2 calibrated depth views in independent origins. Project lacks Reconstruct (needs sufficient overlapping views), and Add views → Keep saved draft instead of Use saved views. Choose Keep saved draft. A new capture pass would not automatically fuse these origins.
3. photos2: two ordinary RGB views. Project insufficient. Add views → explicit Photo guide (AR runtime may be present but actual tracking unavailable) → Finish. Verify rejection with no exit. Warning visible briefly: "2 eligible views. Add 1 overlapping photo...". Then Capture actual virtual-scene image (only if camera preview ready; no simulated data injection), confirm view count 03, press Finish -> Finish with 3 views -> Finish pass. This case is a gate test only; the captured virtual room and synthetic vase are not one coherent reconstruction dataset. Do not reconstruct.
4. photos3: 3 ordinary RGB views, project permits photo-only reconstruction. Add views → Photo guide → Finish with 3 views → Keep capturing if desired or Finish pass → returns Draft.
5. For every scene, keep screenshots with fixture names, not site marketing assets. Verify previous JPEG hashes from manifest when appending to photos2; new JPEG native dimensions declared and no pose or depth keys. Report blocked paths (ARCore emulator ID 0 remains unverified) and release promptly. Keep the emulator in a PhotoRender project screen; do not remove or overwrite fixtures during QA.

Fixture manifest: qa/capture-gate-fixtures-b12/manifest.json.

## Observed B12 emulator outcome

All four admission cases passed on the actual debug-build UI. Both tracked RGB-only views from one synthetic origin were accepted by Resume/Finish, while two separately rooted depth frames remained a draft. Two ordinary photos showed the explicit one-more-view notice; one genuine virtual-scene camera JPEG was appended (640 × 480, no saved pose/depth), both original JPEG hashes were retained and Finish then returned the eligible three-view draft. The independent three-photo fixture also finished. None of these mixed/synthetic gate fixtures were reconstructed or claimed as physical capture. ARCore's emulator camera-ID incompatibility remains unverified on a supported physical phone.
