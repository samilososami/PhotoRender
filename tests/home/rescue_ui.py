#!/usr/bin/env python3
"""Actual damaged-project rescue/SAF regression on a disposable debug Android emulator.
Seeds isolated QA workspaces with genuine local prior reconstruction and recorded JPEGs;
never touches a physical device or clears app data. Requires exclusive emulator access.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, required=True)
p.add_argument("--fixture", type=Path, default=Path("tests/qa/mixed-tum-tracked"))
p.add_argument("--model", type=Path, default=Path("qa/b14-mixed-tracked"))
p.add_argument(
    "--resume",
    action="store_true",
    help="Resume initial untouched QA fixture after a harness interruption",
)
p.add_argument(
    "--resume-after-viewer",
    action="store_true",
    help="Continue verified recovery/SAF and viewer evidence after an interrupted UI harness",
)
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


def runas(*a, check=True):
    return call("exec-out", "run-as", P, *a, check=check).stdout


assert (
    shell("getprop", "ro.kernel.qemu") == "1" or shell("getprop", "ro.boot.qemu") == "1"
)
assert shell("pm", "path", P).startswith("package:")
base = runas("pwd").decode().strip()
W, H = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
corrupt = b"{ intentionally damaged QA metadata"
model = args.model
prior = json.loads((model / "result.json").read_text())
assert (prior["sourceFrames"], prior["selectedFrames"]) == (27, 20) and prior[
    "vertices"
] > 0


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


def find(*needle, limit=7, scroll=True, contains=False):
    terms = {n.strip().casefold() for n in needle}
    for i in range(limit):
        t = tree()
        for n in t.iter("node"):
            vals = [
                (n.get(k) or "").strip().casefold() for k in ("text", "content-desc")
            ]
            if n.get("enabled") != "false" and (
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


def digest(path):
    names = runas("ls", "-1", path + "/frames").decode().splitlines()
    return (
        runas("sha256sum", *[path + "/frames/" + n for n in sorted(names)])
        .decode()
        .splitlines()
    )


def hashes_only(values):
    return [v.split()[0] for v in values]


def raw(path, relative):
    return runas("cat", path + "/" + relative)


def home():
    shell("am", "start", "-n", P + "/.MainActivity", "-f", "0x10008000")
    find("Scan library")


def open_damaged(path):
    tap("Damaged workspace · " + Path(path).name[:8])
    find("Damaged workspace")


def seed(kind):
    ident = str(uuid.uuid4())
    path = "files/scans/" + ident
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w") as archive:

        def add(n, data):
            info = tarfile.TarInfo(n)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))

        if kind == "healthy":
            add(
                "project.json",
                json.dumps(
                    {
                        "name": "QA Healthy " + ident[:8],
                        "mode": "room",
                        "created": int(time.time() * 1000),
                        "status": "draft",
                        "quality": "balanced",
                        "synthetic": True,
                    }
                ).encode(),
            )
        else:
            add("project.json", corrupt)
        frames = sorted((args.fixture / "frames").glob("*.json"))
        for index, meta in enumerate(frames):
            if kind == "healthy" and index >= 1 or kind == "uncertain" and index >= 2:
                break
            j = json.loads(meta.read_text())
            archive.add(meta, arcname="frames/" + meta.name)
            archive.add(
                meta.with_suffix(".jpg"), arcname="frames/" + meta.stem + ".jpg"
            )
            for k in ("depthFile", "confidenceFile"):
                if k in j:
                    archive.add(meta.parent / j[k], arcname="frames/" + j[k])
        if kind != "healthy":
            archive.add(model / "model.ply", arcname="model.ply")
            archive.add(model / "result.json", arcname="result.json")
            if kind == "uncertain":
                add(".render-work/publishing", b"")
                archive.add(
                    model / "model.ply", arcname=".render-work/previous/model.ply"
                )
                archive.add(
                    model / "result.json", arcname=".render-work/previous/result.json"
                )
    runas("mkdir", "-p", path)
    call(
        "exec-in", "run-as", P, "tar", "-x", "-f", "-", "-C", path, stdin=buf.getvalue()
    )
    return path


def recover(path, mode, custom_name=None):
    existing = set(runas("ls", "-1", "files/scans").decode().splitlines())
    open_damaged(path)
    tap("Recover as new draft")
    find("Recover a copy")
    tap(mode)
    expected = custom_name or ("Recovered scan · " + Path(path).name[:8])
    if custom_name:
        field = find("Recovered project name")
        tap_node(field)
        shell("input", "keycombination", "KEYCODE_CTRL_LEFT", "KEYCODE_A")
        shell("input", "text", custom_name.replace(" ", "%s"))
        find(custom_name)
        focus = shell("dumpsys", "input_method")
        if "mInputShown=true" in focus:
            shell("input", "keyevent", "4")
    shot("recovery-form-" + Path(path).name[:8])
    tap("Recover copy")
    deadline = time.monotonic() + 80
    while time.monotonic() < deadline:
        fresh = set(runas("ls", "-1", "files/scans").decode().splitlines()) - existing
        for entry in fresh:
            candidate = "files/scans/" + entry
            try:
                r = project(candidate)
            except Exception:
                continue
            if r.get("rescuedFrom") == Path(path).name:
                assert (
                    r.get("name") == expected
                    and r.get("mode") == mode.lower()
                    and r["status"] == "draft"
                ), r
                return candidate
        time.sleep(0.5)
    raise AssertionError("Recovered draft not published")


def sha_bytes(b):
    return hashlib.sha256(b).hexdigest()


if args.resume or args.resume_after_viewer:
    fixture = json.loads((args.evidence / "fixture.json").read_text())
    A = fixture["damaged"]
    B = fixture["healthy"]
    U = fixture["uncertain"]
    assert all(re.fullmatch(r"files/scans/[0-9a-f-]{36}", v) for v in (A, B, U)) and (
        args.resume_after_viewer == ("recovered" in fixture)
    )
    assert (
        raw(A, "project.json") == corrupt
        and raw(U, "project.json") == corrupt
        and project(B)["name"].startswith("QA Healthy ")
    )
else:
    A = seed("damaged")
    B = seed("healthy")
    U = seed("uncertain")
    fixture = {"damaged": A, "healthy": B, "uncertain": U}
    (args.evidence / "fixture.json").write_text(json.dumps(fixture, indent=2))
orig_a = hashes_only(digest(A))
orig_b = hashes_only(digest(B))
healthy_metadata = raw(B, "project.json")
prior_ply = (model / "model.ply").read_bytes()
prior_result = (model / "result.json").read_bytes()
try:
    if args.resume_after_viewer:
        C = fixture["recovered"]
        assert (
            re.fullmatch(r"files/scans/[0-9a-f-]{36}", C)
            and project(C).get("rescuedFrom") == Path(A).name
        )
        assert (
            raw(C, "rescue-original/project.json") == corrupt
            and raw(A, "project.json") == corrupt
            and raw(C, "model.ply") == prior_ply
            and raw(C, "result.json") == prior_result
            and hashes_only(digest(C)) == orig_a
        )
        assert (
            args.evidence / ("Recovered-" + Path(A).name[:8] + ".ply")
        ).read_bytes() == prior_ply
        info = (args.evidence / "05-viewer-supplied-selected.xml").read_text()
        assert (
            "Supplied views: 27" in info
            and "Selected for this pass: 20" in info
            and "Tested views: 20" in info
        )
        home()
    else:
        staging = "files/scans/.rescue-" + str(int(time.time() * 1000000))
        trash = "files/scans/.rescue-trash-" + str(uuid.uuid4())
        runas("mkdir", "-p", staging, trash)
        home()
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            names = runas("ls", "-1a", "files/scans").decode().splitlines()
            if Path(staging).name not in names and Path(trash).name not in names:
                break
            time.sleep(0.2)
        else:
            raise AssertionError("Abandoned rescue staging was not reclaimed")
        find("Damaged workspace · " + Path(A).name[:8])
        shot("01-library-damaged")
        open_damaged(A)
        shot("02-damaged-detail")
        tap("Save stored PLY file")
        find("SAVE")
        t = tree()
        roots = [n for n in t.iter("node") if n.get("text") == "Downloads"]
        if not roots:
            tap("Show roots", "Open navigation drawer")
            tap("Downloads")
        elif len(roots) == 1:
            tap_node(roots[0])
        filename = "Recovered-" + Path(A).name[:8] + ".ply"
        find(filename)
        shot("03-picker")
        assert (
            call(
                "shell", "test", "-e", "/sdcard/Download/" + filename, check=False
            ).returncode
            != 0
        )
        tap("SAVE")
        deadline = time.monotonic() + 45
        while time.monotonic() < deadline:
            if shell(
                "stat", "-c", "%s", "/sdcard/Download/" + filename, check=False
            ) == str(len(prior_ply)):
                break
            time.sleep(0.5)
        else:
            raise AssertionError("Expected SAF PLY not saved")
        call("pull", "/sdcard/Download/" + filename, args.evidence / filename)
        assert (args.evidence / filename).read_bytes() == prior_ply
        tap("OK")
        shell("input", "keyevent", "4")
        find("Scan library")
        C = recover(A, "Room", "QA Recovered " + Path(A).name[:8])
        fixture["recovered"] = C
        (args.evidence / "fixture.json").write_text(json.dumps(fixture, indent=2))
        assert (
            raw(C, "rescue-original/project.json") == corrupt
            and raw(A, "project.json") == corrupt
            and raw(C, "model.ply") == prior_ply
            and raw(C, "result.json") == prior_result
            and hashes_only(digest(C)) == orig_a
            and hashes_only(digest(A)) == orig_a
        )
        find("QA Recovered " + Path(A).name[:8])
        shot("04-recovered-draft")
        tap("Open previous model")
        find(
            f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",
            limit=20,
            scroll=False,
        )
        tap("Scan information")
        find("Supplied views: 27", contains=True)
        find("Selected for this pass: 20", contains=True)
        find("Tested views: 20", contains=True)
        shot("05-viewer-supplied-selected")
        tap("Close")
        shell("input", "keyevent", "4")
        shell("input", "keyevent", "4")
        find("Scan library")
    open_damaged(A)
    tap("Delete damaged workspace")
    tap("Keep workspace")
    assert raw(A, "project.json") == corrupt
    tap("Delete damaged workspace")
    tap("Delete workspace")
    find("Scan library")
    assert Path(A).name not in runas("ls", "-1", "files/scans").decode().splitlines()
    assert (
        raw(C, "model.ply") == prior_ply
        and raw(B, "project.json") == healthy_metadata
        and hashes_only(digest(B)) == orig_b
    )
    Q = recover(U, "Object")
    fixture["recoveredUncertain"] = Q
    (args.evidence / "fixture.json").write_text(json.dumps(fixture, indent=2))
    assert "model.ply" not in runas("ls", "-1", Q).decode().splitlines()
    assert (
        raw(Q, "rescue-original/unverified-output/model.ply") == prior_ply
        and raw(Q, "rescue-original/previous-model/model.ply") == prior_ply
        and raw(Q, "rescue-original/project.json") == corrupt
        and raw(U, "project.json") == corrupt
        and raw(U, ".render-work/publishing") == b""
    )
    find("Recovered scan · " + Path(U).name[:8])
    shot("06-uncertain-recovered")
    report = {
        "directSafPlyExact": True,
        "plySha256": sha_bytes(prior_ply),
        "recoveredModelAndResultExact": True,
        "allFramesExact": True,
        "viewerSupplied": 27,
        "viewerSelected": 20,
        "uncertainNotPromoted": True,
        "uncertainRawBackupExact": True,
        "selectedDeleteOnly": True,
        "healthySiblingExact": True,
        "abandonedRescueStagingReclaimed": True,
    }
    (args.evidence / "verified.json").write_text(json.dumps(report, indent=2))
    print(
        "PASS: actual damaged workspace rescue, exact SAF PLY, correct viewer counts, selected deletion, uncertain backup and healthy sibling isolation."
    )
except Exception:
    try:
        shot("failure")
    except Exception:
        pass
    raise
