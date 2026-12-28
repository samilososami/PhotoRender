#!/usr/bin/env python3
"""Disposable emulator regression for stable pass identity and malformed-frame inspection.

Uses original synthetic fixture JPEGs/poses only. Creates one isolated QA project,
never touches a physical device or clears application data. No reconstruction launched.
Run in exclusive slot: python3 tests/home/pass_ui.py --evidence qa/home-pass-b14
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, required=True)
p.add_argument("--fixture", type=Path, default=Path("tests/qa/pottery"))
p.add_argument(
    "--existing",
    help="Resume an untouched test fixture UUID after emulator interruption",
)
args = p.parse_args()
if not re.fullmatch(r"emulator-\d+", args.serial):
    raise SystemExit("Refusing physical device")
adb = [
    os.getenv("ADB")
    or shutil.which("adb")
    or "/tools/codex/android-sdk/platform-tools/adb",
    "-s",
    args.serial,
]
args.evidence.mkdir(exist_ok=True, parents=True)


def call(*a, stdin=None, timeout=60):
    return sp.run(
        adb + list(a),
        input=stdin,
        stdout=sp.PIPE,
        stderr=sp.PIPE,
        check=True,
        timeout=timeout,
    ).stdout


def shell(*a):
    return call("shell", *a).decode(errors="replace").strip()


def runas(*a):
    return call("exec-out", "run-as", P, *a)


assert (
    shell("getprop", "ro.kernel.qemu") == "1" or shell("getprop", "ro.boot.qemu") == "1"
)
assert shell("pm", "path", P).startswith("package:")
base = runas("pwd").decode().strip()
W, H = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
ident = args.existing or str(uuid.uuid4())
if not re.fullmatch(r"[0-9a-f-]{36}", ident):
    raise SystemExit("Invalid QA fixture UUID")
path = "files/scans/" + ident
name = "QA Pass " + ident[:8]


def tree():
    for _ in range(3):
        data = call("exec-out", "uiautomator", "dump", "/dev/tty").decode(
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


def find(needle, limit=6):
    for i in range(limit):
        t = tree()
        for n in t.iter("node"):
            if (
                any(
                    (n.get(k) or "").strip().casefold() == needle.strip().casefold()
                    for k in ("text", "content-desc")
                )
                and n.get("enabled") != "false"
            ):
                return n
        if i >= 1:
            swipe(i <= 3)
        else:
            time.sleep(0.2)
    raise AssertionError(f"Cannot find {needle!r}: {labels(t)}")


def tap(needle):
    n = find(needle)
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(0.25)


def shot(label):
    (args.evidence / f"{label}.png").write_bytes(call("exec-out", "screencap", "-p"))
    (args.evidence / f"{label}.xml").write_bytes(ET.tostring(tree()))


def project():
    return json.loads(runas("cat", path + "/project.json"))


def frame_hash():
    names = runas("ls", "-1", path + "/frames").decode().splitlines()
    return runas("sha256sum", *[path + "/frames/" + n for n in sorted(names)]).decode()


def open_project():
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
    time.sleep(0.4)
    find(name)


# A: 00000–1, unreadable metadata on 00002 (valid JPEG), B: 00003–4, C: 00005–6, photo-only 00007.
if args.existing:
    record = project()
    assert (
        record.get("name") == name
        and record.get("synthetic")
        and record.get("status") == "draft"
        and not record.get("excludeFrames")
    ), record
else:
    frames = sorted((args.fixture / "frames").glob("*.json"))[:8]
    assert len(frames) == 8
    blob = io.BytesIO()
    with tarfile.open(fileobj=blob, mode="w") as archive:

        def add(name, data):
            info = tarfile.TarInfo(name)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))

        project_data = {
            "name": name,
            "mode": "object",
            "created": int(time.time() * 1000),
            "status": "draft",
            "quality": "balanced",
            "synthetic": True,
        }
        add("project.json", json.dumps(project_data).encode())
        add(".render-work/frames/old.tmp", b"abandoned scratch record")
        add(
            ".render-trash-ffffffff-ffff-4fff-8fff-ffffffffffff/old.tmp",
            b"interrupted detached scratch removal",
        )
        for i, meta in enumerate(frames):
            assert meta.stem == f"{i:05d}"
            j = json.loads(meta.read_text())
            archive.add(
                meta.with_suffix(".jpg"), arcname="frames/" + meta.stem + ".jpg"
            )
            if i == 2:
                add(
                    "frames/" + meta.name,
                    b"{ intentionally malformed synthetic frame record",
                )
                continue
            if i == 7:
                j = {k: j[k] for k in ("width", "height")}
            else:
                j["sessionId"] = "qa-pass-" + ("A" if i < 2 else "B" if i < 5 else "C")
            add("frames/" + meta.name, json.dumps(j).encode())
            for k in ("depthFile", "confidenceFile"):
                if k in j:
                    archive.add(meta.parent / j[k], arcname="frames/" + j[k])
    runas("mkdir", "-p", path)
    call(
        "exec-in",
        "run-as",
        P,
        "tar",
        "-x",
        "-f",
        "-",
        "-C",
        path,
        stdin=blob.getvalue(),
    )
    (args.evidence / "fixture.json").write_text(
        json.dumps(
            {
                "id": ident,
                "path": path,
                "sessions": {"A": "00000", "B": "00003", "C": "00005"},
                "corrupt": "00002",
            },
            indent=2,
        )
    )
before = frame_hash()
try:
    open_project()
    deadline = time.monotonic() + 15
    while time.monotonic() < deadline:
        children = runas("ls", "-1a", path).decode().splitlines()
        if not any(
            n == ".render-work" or n.startswith(".render-trash-") for n in children
        ):
            break
        time.sleep(0.2)
    else:
        raise AssertionError(
            "Inactive scratch cleanup left workspace/trash: " + str(children)
        )
    tap("Reconstruct   →")
    find("Use tracked pass 1, 2 views, estimated metric scale, starts frame 00000")
    find("Use tracked pass 2, 2 views, estimated metric scale, starts frame 00003")
    find("Use tracked pass 3, 2 views, estimated metric scale, starts frame 00005")
    find("Try all selected photos, 7 views, relative scale, experimental")
    shot("01-original-choices")
    tap("Cancel")
    tap("Review source frames  ›")
    find("Pass 1 · starts frame 00000")
    tap("Exclude this frame")
    tap("Next  ›")
    find("Pass 1 · starts frame 00000")
    tap("Exclude this frame")
    tap("Next  ›")
    find("Unreadable frame metadata")
    find("Source photo 3 of 8")
    shot("02-malformed-record")
    tap("Exclude this frame")
    find("Include this frame")
    tap("Next  ›")
    find("Pass 2 · starts frame 00003")
    shot("03-pass-B-inspector")
    shell("input", "keyevent", "4")
    find("5 / 8 IN USE")
    tap("Reconstruct   →")
    find("Use tracked pass 2, 2 views, estimated metric scale, starts frame 00003")
    find("Use tracked pass 3, 2 views, estimated metric scale, starts frame 00005")
    find("Try all selected photos, 5 views, relative scale, experimental")
    shot("04-stable-choices")
    tap("Cancel")
    j = project()
    assert (
        set(j.get("excludeFrames", [])) == {"00000", "00001", "00002"}
        and j["status"] == "draft"
    )
    assert before == frame_hash()
    (args.evidence / "verified.json").write_text(
        json.dumps(
            {
                "stablePassLabels": True,
                "unreadableRecordNavigable": True,
                "excluded": j["excludeFrames"],
                "sourceHashesUnchanged": True,
                "staleScratchRemoved": True,
            },
            indent=2,
        )
    )
    print(
        "PASS: stable A/B/C identities across exclusions, malformed JPEG record remains inspectable and navigable, original files unchanged."
    )
except Exception:
    shot("failure")
    raise
