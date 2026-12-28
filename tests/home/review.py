#!/usr/bin/env python3
"""Android regression (debug emulator only): mixed-source chooser, previous-model retention,
failed sibling isolation, full warnings, generation-specific service cancellation.

Run only in an exclusive emulator slot. An actual prior synthetic mesh from prior QA
is copied into isolated test projects. Four plainly labeled UI-test notes are appended
to the copied sidecar only for warning presentation checks. Never clears app data.

python3 tests/home/review.py mixed --serial emulator-5560 --evidence qa/home-mixed
python3 tests/home/review.py service --serial emulator-5560 --evidence qa/home-service
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("flow", choices=["mixed", "service"])
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, required=True)
p.add_argument("--fixture", type=Path, default=Path("tests/qa/pottery"))
p.add_argument("--prior", type=Path, default=Path("qa/final-pottery"))
p.add_argument("--timeout", type=int, default=180)
p.add_argument(
    "--multiple-passes",
    action="store_true",
    help="Add a second two-view tracking origin to the mixed fixture",
)
p.add_argument(
    "--chooser-only",
    action="store_true",
    help="Validate the chooser and dismiss without running geometry",
)
args = p.parse_args()
if not re.fullmatch(r"emulator-\d+", args.serial):
    raise SystemExit("Refusing to target non-emulator")
adb = [
    os.getenv("ADB")
    or shutil.which("adb")
    or "/tools/codex/android-sdk/platform-tools/adb",
    "-s",
    args.serial,
]
args.evidence.mkdir(exist_ok=True, parents=True)


def command(*a, stdin=None, check=True, timeout=60):
    res = sp.run(
        adb + list(a),
        input=stdin,
        stdout=sp.PIPE,
        stderr=sp.PIPE,
        check=False,
        timeout=timeout,
    )
    if check and res.returncode:
        raise RuntimeError(f"{a}: {res.stderr.decode(errors='replace')}")
    return res.stdout


def shell(*a, **kw):
    return command("shell", *a, **kw).decode(errors="replace").strip()


def runas(*a):
    return command("exec-out", "run-as", P, *a)


assert (
    shell("getprop", "ro.kernel.qemu") == "1" or shell("getprop", "ro.boot.qemu") == "1"
)
assert shell("pm", "path", P).startswith("package:")
app_root = runas("pwd").decode().strip()
assert app_root.endswith("/" + P), app_root
W, H = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])


def hierarchy():
    for _ in range(3):
        output = command("exec-out", "uiautomator", "dump", "/dev/tty").decode(
            errors="replace"
        )
        m = re.search(r"<\?xml.*?</hierarchy>", output, re.S)
        if m:
            return ET.fromstring(m.group())
        time.sleep(0.15)
    raise AssertionError("No Android accessibility hierarchy")


def labels(root):
    return [
        n.get("content-desc") or n.get("text")
        for n in root.iter("node")
        if n.get("content-desc") or n.get("text")
    ]


def swipe(down=True):
    a, b = (0.83, 0.24) if down else (0.24, 0.83)
    shell(
        "input",
        "swipe",
        str(W // 2),
        str(int(H * a)),
        str(W // 2),
        str(int(H * b)),
        "300",
    )
    time.sleep(0.2)


def find(needle, scroll=True, limit=5):
    for i in range(limit):
        root = hierarchy()
        for n in root.iter("node"):
            if (
                any(
                    (n.get(k) or "").strip().casefold() == needle.strip().casefold()
                    for k in ("text", "content-desc")
                )
                and n.get("enabled") != "false"
            ):
                return n
        if scroll and i >= 1:
            swipe(i < 4)
        else:
            time.sleep(0.15)
    raise AssertionError(f"Cannot find {needle!r}: {labels(root)}")


def tap_node(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    assert x1 < x2 and y1 < y2
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(0.2)


def tap(needle, **kw):
    tap_node(find(needle, **kw))


def shot(name, root=None):
    (args.evidence / f"{name}.png").write_bytes(command("exec-out", "screencap", "-p"))
    if root is not None:
        (args.evidence / f"{name}.xml").write_bytes(ET.tostring(root))
    else:
        try:
            (args.evidence / f"{name}.xml").write_bytes(ET.tostring(hierarchy()))
        except Exception:
            pass


def read(path):
    return json.loads(runas("cat", path + "/project.json"))


def result(path):
    return json.loads(runas("cat", path + "/result.json"))


def digest(path):
    return runas("sha256sum", path + "/model.ply", path + "/result.json").decode()


def input_hash(path):
    names = runas("ls", path + "/frames").decode().splitlines()
    return runas("sha256sum", *[path + "/frames/" + n for n in sorted(names)]).decode()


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
        app_root + "/" + path,
    )
    time.sleep(0.4)
    find(read(path)["name"], scroll=False)


def wait_state(path, states, timeout=None):
    deadline = time.monotonic() + (timeout or args.timeout)
    trace = []
    last = None
    while time.monotonic() < deadline:
        j = read(path)
        pair = (j.get("status"), j.get("stage"))
        if pair != last:
            trace.append((time.monotonic(), *pair))
            last = pair
        if j.get("status") in states:
            return j, trace
        time.sleep(0.6)
    raise AssertionError(f"Timed out waiting for {states}; tail: {trace[-5:]}")


def seed(mixed):
    uuid_ = str(uuid.uuid4())
    path = "files/scans/" + uuid_
    name = "QA Home " + uuid_[:8]
    prior = args.prior
    report = json.loads((prior / "evaluation.json").read_text())
    assert report.get("passed"), "Prior geometry was not independently validated"
    old = json.loads((prior / "result.json").read_text())
    assert old.get("vertices", 0) > 0 and (prior / "model.ply").stat().st_size > 100
    if mixed:
        old["warnings"] = old.get("warnings", []) + [
            f"QA fixture-only note {n}: synthetic display regression."
            for n in range(1, 5)
        ]
    note_count = len(old.get("warnings", []))
    source_files = sorted((args.fixture / "frames").glob("*.json"))
    assert len(source_files) >= 32
    if mixed:
        source_files = source_files[:32]
    tokens = []
    tardata = io.BytesIO()
    with tarfile.open(fileobj=tardata, mode="w") as archive:

        def add_bytes(name, bytes_):
            info = tarfile.TarInfo(name)
            info.size = len(bytes_)
            info.mode = 0o600
            archive.addfile(info, io.BytesIO(bytes_))

        project = {
            "name": name,
            "mode": "object",
            "created": int(time.time() * 1000),
            "status": "draft",
            "quality": "balanced",
            "synthetic": True,
            "reconstructionSource": "auto",
            "stage": "Synthetic regression fixture; prior verified model retained.",
        }
        add_bytes("project.json", json.dumps(project).encode())
        archive.add(prior / "model.ply", arcname="model.ply")
        add_bytes("result.json", json.dumps(old).encode())
        for i, meta in enumerate(source_files):
            j = json.loads(meta.read_text())
            rgb = meta.with_suffix(".jpg")
            assert rgb.is_file()
            tracked1 = i in (0, 2)
            tracked2 = args.multiple_passes and i in (12, 14)
            if mixed and not (tracked1 or tracked2):
                j = {k: j[k] for k in ("width", "height")}
            elif mixed:
                j["sessionId"] = "qa-pass-one" if tracked1 else "qa-pass-two"
            archive.add(rgb, arcname="frames/" + rgb.name)
            add_bytes("frames/" + meta.name, json.dumps(j).encode())
            for k in ("depthFile", "confidenceFile"):
                if k in j:
                    archive.add(meta.parent / j[k], arcname="frames/" + j[k])
    runas("mkdir", "-p", path)
    command(
        "exec-in",
        "run-as",
        P,
        "tar",
        "-x",
        "-f",
        "-",
        "-C",
        path,
        stdin=tardata.getvalue(),
    )
    (args.evidence / "fixture.json").write_text(
        json.dumps(
            {
                "id": uuid_,
                "path": path,
                "priorModel": str(prior),
                "frames": len(source_files),
                "fixtureNotes": note_count,
            },
            indent=2,
        )
    )
    return uuid_, path, note_count


def chooser():
    tap("Reconstruct again   →")
    find("Reconstruction source", scroll=False)
    root = hierarchy()
    shot("01-source-chooser", root)
    find("Use tracked pass 1, 2 views, estimated metric scale, starts frame 00000")
    if args.multiple_passes:
        find("Use tracked pass 2, 2 views, estimated metric scale, starts frame 00012")
    find("Try all selected photos, 32 views, relative scale, experimental")


def permission():
    # Notification permission may not have been requested on a fresh installation yet.
    for _ in range(10):
        focus = shell("dumpsys", "window")
        current = [line for line in focus.splitlines() if "mCurrentFocus=" in line]
        if any("GrantPermissionsActivity" in line for line in current):
            tap("Allow", scroll=False, limit=3)
            return
        time.sleep(0.2)


ident, path, note_count = seed(args.flow == "mixed")
if args.flow == "service":
    output = shell(
        "am",
        "instrument",
        "-w",
        "-e",
        "scan",
        ident,
        "-e",
        "suite",
        "home-service",
        P + ".test/com.samilososami.photorender.tests.IntegrationRunner",
        timeout=max(args.timeout + 100, 280),
    )
    (args.evidence / "instrument.log").write_text(output)
    print(output)
    assert "HOME_SERVICE_PASS" in output and "HOME_SERVICE_FAIL" not in output
else:
    malformed = "files/scans/" + str(uuid.uuid4())
    runas("mkdir", "-p", malformed)
    bad_tar = io.BytesIO()
    with tarfile.open(fileobj=bad_tar, mode="w") as archive:
        bad = b"{ deliberately truncated synthetic QA record"
        entry = tarfile.TarInfo("project.json")
        entry.size = len(bad)
        archive.addfile(entry, io.BytesIO(bad))
    command(
        "exec-in",
        "run-as",
        P,
        "tar",
        "-x",
        "-f",
        "-",
        "-C",
        malformed,
        stdin=bad_tar.getvalue(),
    )
    saved_corrupt = runas("cat", malformed + "/project.json")
    prior_hash = digest(path)
    frames_hash = input_hash(path)
    try:
        open_project(path)
        find(
            "4 tracked views · 2 tracked passes · 28 photo-only views"
            if args.multiple_passes
            else "2 tracked views · tracked pass · 30 photo-only views"
        )
        shot("00-mixed-project")
        tap("Review all " + str(note_count) + " model notes  ›")
        root = hierarchy()
        all_text = " ".join(labels(root))
        assert all(f"QA fixture-only note {n}" in all_text for n in range(1, 5)), (
            all_text
        )
        shot("00b-all-notes", root)
        tap("Close", scroll=False)
        chooser()
        tap("Cancel", scroll=False)
        assert read(path)["status"] == "draft" and digest(path) == prior_hash
        if args.chooser_only:
            print(
                "PASS: separate tracked passes and relative-scale choices; dismissal did not queue or overwrite model."
            )
            raise SystemExit(0)
        chooser()
        tap("Try all selected photos, 32 views, relative scale, experimental")
        permission()
        queued, trace = wait_state(path, {"queued", "rendering", "complete", "error"})
        assert queued.get("reconstructionSource") == "photos", queued
        done, tail = wait_state(path, {"complete", "error"})
        (args.evidence / "photos-transitions.json").write_text(
            json.dumps(trace + tail, indent=2)
        )
        assert (
            input_hash(path) == frames_hash
            and runas("cat", malformed + "/project.json") == saved_corrupt
        )
        if done["status"] == "complete":
            r = result(path)
            assert (
                r["metric"] is False
                and r.get("measuredDepthSamples") == 0
                and r.get("reconstructionSource") == "photos"
                and r.get("selectedFrames") == 32
            ), r
            (args.evidence / "photos-result.json").write_text(json.dumps(r, indent=2))
        else:
            assert digest(path) == prior_hash, (
                "Failed photo-only pass replaced saved model"
            )
        open_project(path)
        shot("02-photo-outcome")
        last_hash = digest(path)
        # The next attempt must present the same chooser even with a prior successful model.
        chooser()
        tap("Use tracked pass 1, 2 views, estimated metric scale, starts frame 00000")
        done, trace = wait_state(path, {"queued", "rendering", "complete", "error"})
        assert done.get("reconstructionSource") == "tracked:qa-pass-one", done
        done, tail = wait_state(path, {"complete", "error"})
        (args.evidence / "tracked-transitions.json").write_text(
            json.dumps(trace + tail, indent=2)
        )
        assert input_hash(path) == frames_hash and saved_corrupt == runas(
            "cat", malformed + "/project.json"
        )
        if done["status"] == "complete":
            r = result(path)
            assert (
                r["metric"] is True
                and r.get("selectedFrames") == 2
                and r.get("reconstructionSource") == "tracked:qa-pass-one"
            )
            (args.evidence / "tracked-result.json").write_text(json.dumps(r, indent=2))
        else:
            assert digest(path) == last_hash, "Failed tracked pass replaced saved model"
        open_project(path)
        shot("03-tracked-outcome")
        print(
            "PASS: explicit mixed source paths on both attempts, complete warning access, corrupt sibling isolation, source/previous-model retention."
        )
    except Exception:
        shot("failure")
        raise
    finally:
        runas("rm", "-f", malformed + "/project.json")
        runas("rmdir", malformed)
