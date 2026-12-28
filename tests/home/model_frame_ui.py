#!/usr/bin/env python3
"""Actual B16 project/viewer regressions on a disposable debug emulator only.
Seeds the exact on-disk capture checkpoint state after a committed append and then
force-stops/cold-launches the app; does not pretend the fixture append was a live camera scan.
Also exercises warning-only PLY metadata, arbitrary frame navigation and RGB guidance.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, required=True)
p.add_argument("--fixture", type=Path, default=Path("tests/qa/mixed-tum-tracked"))
p.add_argument("--model", type=Path, default=Path("qa/b14-mixed-tracked"))
args = p.parse_args()
if not re.fullmatch(r"emulator-\d+", args.serial):
    raise SystemExit("Refusing to target a physical device")
adb = [
    os.getenv("ADB")
    or shutil.which("adb")
    or "/tools/codex/android-sdk/platform-tools/adb",
    "-s",
    args.serial,
]
args.evidence.mkdir(exist_ok=True, parents=True)


def call(*a, stdin=None, check=True, timeout=60):
    return sp.run(
        adb + list(map(str, a)),
        input=stdin,
        stdout=sp.PIPE,
        stderr=sp.PIPE,
        check=check,
        timeout=timeout,
    )


def shell(*a, check=True):
    return call("shell", *a, check=check).stdout.decode(errors="replace").strip()


def runas(*a):
    return call("exec-out", "run-as", P, *a).stdout


assert (
    shell("getprop", "ro.kernel.qemu") == "1" or shell("getprop", "ro.boot.qemu") == "1"
)
assert shell("pm", "path", P).startswith("package:")
base = runas("pwd").decode().strip()
W, H = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
prior = json.loads((args.model / "result.json").read_text())
PLY = (args.model / "model.ply").read_bytes()
RESULT = (args.model / "result.json").read_bytes()
fixture_frames = sorted((args.fixture / "frames").glob("*.json"))
assert len(fixture_frames) >= 3


def tree():
    for _ in range(3):
        data = call("exec-out", "uiautomator", "dump", "/dev/tty").stdout.decode(
            errors="replace"
        )
        m = re.search(r"<\?xml.*?</hierarchy>", data, re.S)
        if m:
            return ET.fromstring(m.group())
    raise AssertionError("No Android accessibility hierarchy")


def labels(t):
    return [
        n.get("content-desc") or n.get("text")
        for n in t.iter("node")
        if n.get("content-desc") or n.get("text")
    ]


def swipe(down):
    a, b = (0.83, 0.24) if down else (0.24, 0.83)
    shell("input", "swipe", W // 2, int(H * a), W // 2, int(H * b), "300")
    time.sleep(0.2)


def find(*needle, limit=7, scroll=True, contains=False, enabled=True):
    terms = {n.strip().casefold() for n in needle}
    for i in range(limit):
        t = tree()
        for n in t.iter("node"):
            vals = [
                (n.get(k) or "").strip().casefold() for k in ("text", "content-desc")
            ]
            if (not enabled or n.get("enabled") != "false") and (
                any(term in v for term in terms for v in vals)
                if contains
                else any(v in terms for v in vals)
            ):
                return n
        if scroll and i >= 1:
            swipe(i <= 4)
        else:
            time.sleep(0.2)
    raise AssertionError(f"Cannot find {terms!r}: {labels(t)}")


def tap_node(n):
    x, y, r, b = map(int, re.findall(r"\d+", n.get("bounds")))
    assert r > x and b > y
    shell("input", "tap", (x + r) // 2, (y + b) // 2)
    time.sleep(0.3)


def tap(*s, **kw):
    tap_node(find(*s, **kw))


def shot(s):
    (args.evidence / (s + ".png")).write_bytes(
        call("exec-out", "screencap", "-p").stdout
    )
    (args.evidence / (s + ".xml")).write_bytes(ET.tostring(tree()))


def project(path):
    return json.loads(runas("cat", path + "/project.json"))


def raw(path, relative):
    return runas("cat", path + "/" + relative)


def home():
    shell("am", "start", "-n", P + "/.MainActivity", "-f", "0x10008000")
    find("Scan library")


def open_project(path):
    shell(
        "am",
        "start",
        "-n",
        P + "/.MainActivity",
        "-f",
        "0x24000000",
        "-a",
        "photorender.OPEN",
        "--es",
        "scan_dir",
        base + "/" + path,
    )
    time.sleep(0.3)
    find(project(path)["name"])


def revision(names):
    return hashlib.sha256(
        b"".join(n.encode() + b"\0" for n in sorted(names))
    ).hexdigest()


def seed(kind):
    ident = str(uuid.uuid4())
    path = "files/scans/" + ident
    buf = io.BytesIO()
    complete = kind in ("changed", "unchanged")
    with tarfile.open(fileobj=buf, mode="w") as archive:

        def add(n, data):
            info = tarfile.TarInfo(n)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))

        meta = {
            "name": "QA " + kind + " " + ident[:8],
            "mode": "room" if complete else "object",
            "created": int(time.time() * 1000),
            "status": "complete" if complete else "draft",
            "quality": "balanced",
            "synthetic": True,
        }
        if complete:
            meta.update(
                captureBaseline=2,
                captureBaselineRevision=revision([x.name for x in fixture_frames[:2]]),
                captureProcess="qa-dead-process-" + ident,
            )
        add("project.json", json.dumps(meta).encode())
        if complete or kind == "unknown":
            add("model.ply", PLY)
            add(
                "result.json",
                RESULT
                if complete
                else json.dumps(
                    {
                        "warnings": [
                            "Recovered stored geometry. Reconstruction details and absolute scale are unknown."
                        ]
                    }
                ).encode(),
            )
        if kind == "navigation":
            given = json.loads(fixture_frames[0].read_text())
            given.pop("sessionId", None)
            jpg = fixture_frames[0].with_suffix(".jpg").read_bytes()
            for i in range(260):
                k = f"{i:05d}"
                j = given if i == 0 else {x: given[x] for x in ("width", "height")}
                add("frames/" + k + ".json", json.dumps(j).encode())
                add("frames/" + k + ".jpg", jpg)
                if i == 0:
                    for field in ("depthFile", "confidenceFile"):
                        if field in j:
                            archive.add(
                                fixture_frames[0].parent / j[field],
                                arcname="frames/" + j[field],
                            )
        else:
            n = 3 if kind == "changed" else 2 if kind == "unchanged" else 1
            for source in fixture_frames[:n]:
                j = json.loads(source.read_text())
                archive.add(source, arcname="frames/" + source.name)
                archive.add(
                    source.with_suffix(".jpg"), arcname="frames/" + source.stem + ".jpg"
                )
                for field in ("depthFile", "confidenceFile"):
                    if field in j:
                        archive.add(
                            source.parent / j[field], arcname="frames/" + j[field]
                        )
    runas("mkdir", "-p", path)
    call(
        "exec-in", "run-as", P, "tar", "-x", "-f", "-", "-C", path, stdin=buf.getvalue()
    )
    return path


def frame_dialog(number, expect_error=False):
    tap("Go to frame…", "Go to frame...")
    find("Go to frame")
    tap("Frame number")
    shell("input", "keycombination", "KEYCODE_CTRL_LEFT", "KEYCODE_A")
    shell("input", "text", str(number))
    find(str(number))
    if "mInputShown=true" in shell("dumpsys", "input_method"):
        shell("input", "keyevent", "4")
    tap("GO")
    if expect_error:
        find("Go to frame")
        return
    find(f"Source photo {number} of 260")


C = seed("changed")
U = seed("unchanged")
K = seed("unknown")
N = seed("navigation")
fixture = {"changed": C, "unchanged": U, "unknown": K, "navigation": N}
(args.evidence / "fixture.json").write_text(json.dumps(fixture, indent=2))
# Compare against the original fixture bytes, not a possibly interrupted ADB read.
first_nav = fixture_frames[0].with_suffix(".jpg").read_bytes()
nav_given = json.loads(fixture_frames[0].read_text())
meta_nav = json.dumps({x: nav_given[x] for x in ("width", "height")}).encode()


def verify_retention(path, expected_exclusions):
    # ADB reads can transiently race with a metadata write or transport reconnect.
    # Require exact source bytes, expected selection, and report each failed check.
    for _ in range(5):
        checks = {
            "excluded frame IDs": (project(path).get("excludeFrames") or []) == expected_exclusions,
            "frame JPEG bytes": raw(path, "frames/00250.jpg") == first_nav,
            "frame JSON bytes": raw(path, "frames/00250.json") == meta_nav,
        }
        if all(checks.values()):
            return
        time.sleep(0.3)
    raise AssertionError(checks)


verify_retention(N, [])
try:
    # The committed extra frame exists before a genuine Android process force-stop. The stale capture
    # token encodes the same persisted state as a camera process death, without claiming physical capture.
    shell("am", "force-stop", P)
    home()
    deadline = time.monotonic() + 15
    while time.monotonic() < deadline:
        a, b = project(C), project(U)
        if "captureBaseline" not in a and "captureBaseline" not in b:
            break
        time.sleep(0.2)
    assert (
        a["status"] == "draft"
        and b["status"] == "complete"
        and "captureBaseline" not in a
        and "captureBaseline" not in b
    ), (a, b)
    assert (
        raw(C, "model.ply") == PLY
        and raw(C, "result.json") == RESULT
        and raw(U, "model.ply") == PLY
        and raw(U, "result.json") == RESULT
    )
    open_project(C)
    find("Open previous model")
    find("1 new frame saved. Previous model retained.")
    shot("01-changed-cold-draft")
    open_project(U)
    find("Model ready")
    find("Open 3D model")
    shot("02-unchanged-cold-complete")
    open_project(K)
    find("UNKNOWN SCALE")
    find("Geometry counts not recorded")
    t = tree()
    assert not any(
        "0 points · 0 faces" in label or "RELATIVE SCALE" == label.upper()
        for label in labels(t)
    )
    shot("03-unknown-metadata")
    tap("Open previous model")
    find(
        f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",
        limit=25,
        scroll=False,
    )
    tap("Scan information")
    find("Scale was not recorded. Do not use for measurement.", contains=True)
    find(
        f"{prior['vertices']:,} vertices · {prior['faces']:,} triangles", contains=True
    )
    shot("04-viewer-actual-counts-unknown-scale")
    tap("Close")
    tap("Export model")
    find("Scale was not recorded. Do not use for measurement.")
    shot("05-export-unknown-scale")
    tap("Cancel export")
    open_project(N)
    find("1 saved pose record lacks a verified capture origin", contains=True)
    find("Experimental photo-only reconstruction.", contains=True)
    shot("06-rgb-guidance")
    tap("Review source frames  ›")
    find("Photo only · tracking origin unknown")
    shot("07-origin-inspector")
    frame_dialog(251)
    find("Source photo 251 of 260")
    shot("08-frame-251")
    tap("Exclude this frame")
    find("EXCLUDED FROM NEXT MODEL")
    frame_dialog(260)
    assert find("Next  ›", enabled=False).get("enabled") == "false"
    shot("09-frame-endpoint")
    frame_dialog(0, True)
    shot("10-invalid-zero")
    tap("Cancel")
    frame_dialog(1)
    assert find("‹  Previous", enabled=False).get("enabled") == "false"
    shot("11-first-frame")
    frame_dialog(251)
    find("EXCLUDED FROM NEXT MODEL")
    shot("12-selection-retained")
    verify_retention(N, ["00250"])
    report = {
        "coldCheckpointChangedDraft": True,
        "coldCheckpointUnchangedComplete": True,
        "previousModelBytesExact": True,
        "warningOnlyMetadataUnknown": True,
        "viewerLoadedActualCounts": True,
        "viewerAndExportUnknownScale": True,
        "unknownOriginRgbOnly": True,
        "photoGuidanceInline": True,
        "frame251Reached": True,
        "firstLastBounded": True,
        "invalidInputStayedInDialog": True,
        "selectionAndFrameBytesRetained": True,
        "captureMethod": "Seeded committed-frame state followed by genuine force-stop/cold launch, not live physical camera capture",
    }
    (args.evidence / "verified.json").write_text(json.dumps(report, indent=2))
    print(
        "PASS: B16 source checkpoint, unknown model facts, frame navigation, selection retention and truthful photo guidance."
    )
except Exception:
    try:
        shot("failure")
    except Exception:
        pass
    raise
