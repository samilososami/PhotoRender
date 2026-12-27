#!/usr/bin/env python3
"""Real ACTION_OPEN_DOCUMENT import from a disposable emulator's Downloads folder.

The four user-selected JPEGs include one byte-identical pair. Expect three committed
private frames, no fake poses/measurements, duplicate notice, working source-frame
review and successful delete. Never clears user data; refuse physical targets.

Usage: python3 tests/home/import_saf.py --serial emulator-5560 --evidence /tmp/pr-import
"""

import argparse, subprocess as sp, os, re, time, shutil, pathlib, xml.etree.ElementTree as ET, json, uuid, sys

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=pathlib.Path, required=True)
p.add_argument(
    "--source", type=pathlib.Path, default=pathlib.Path("tests/qa/pottery/frames")
)
args = p.parse_args()
assert re.fullmatch(r"emulator-\d+", args.serial)
P = "com.samilososami.photorender"
adb = [
    os.getenv("ADB")
    or shutil.which("adb")
    or "/tools/codex/android-sdk/platform-tools/adb",
    "-s",
    args.serial,
]
args.evidence.mkdir(exist_ok=True, parents=True)


def call(*a, check=True):
    return sp.run(
        adb + list(a), stdout=sp.PIPE, stderr=sp.PIPE, check=check, timeout=45
    ).stdout


def shell(*a):
    return call("shell", *a).decode(errors="replace").strip()


def tree():
    for i in range(3):
        txt = call("exec-out", "uiautomator", "dump", "/dev/tty").decode(
            errors="replace"
        )
        m = re.search(r"<\?xml.*?</hierarchy>", txt, re.S)
        if m:
            return list(ET.fromstring(m.group()).iter("node"))
    raise AssertionError("Could not inspect Android accessibility tree")


def labels(nodes):
    return [n.get("text") or n.get("content-desc") or "" for n in nodes]


def node_for(texts, optional=False):
    texts = {s.strip().casefold() for s in texts}
    nodes = tree()
    for n in nodes:
        if any(
            (n.get(k) or "").strip().casefold() in texts
            for k in ("text", "content-desc")
        ):
            return n
    if not optional:
        raise AssertionError(f"No {texts}. Visible: {labels(nodes)}")


def tap_node(n, long=False):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    x = str((x1 + x2) // 2)
    y = str((y1 + y2) // 2)
    if long:
        shell("input", "swipe", x, y, x, y, "750")
    else:
        shell("input", "tap", x, y)
    time.sleep(0.25)


def tap(*s):
    tap_node(node_for(s))


def shot(s):
    (args.evidence / (s + ".png")).write_bytes(call("exec-out", "screencap", "-p"))
    (args.evidence / (s + ".txt")).write_text("\n".join(labels(tree())))


def af(*args):
    return call("exec-out", "run-as", P, *args).decode().strip()


assert (
    shell("getprop", "ro.kernel.qemu") == "1" or shell("getprop", "ro.boot.qemu") == "1"
)
assert shell("pm", "path", P).startswith("package:")
photos = sorted(args.source.glob("*.jpg"))
assert len(photos) >= 3
id = uuid.uuid4().hex[:8]
folder = "PhotoRenderQA_" + id
name = "Import " + id
remote = "/sdcard/Download/" + folder
W, H = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
images = ["01-view.jpg", "02-view.jpg", "03-view.jpg", "04-repeat.jpg"]
shell("mkdir", "-p", remote)
try:
    for local, n in zip([photos[0], photos[1], photos[2], photos[0]], images):
        call("push", str(local), remote + "/" + n)
        shell(
            "am",
            "broadcast",
            "-a",
            "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
            "-d",
            "file://" + remote + "/" + n,
        )
    shell("am", "start", "-n", P + "/.MainActivity")
    time.sleep(0.4)
    tap("+   New scan")
    tap("Project name")
    shell("input", "text", name.replace(" ", "%s"))
    shell("input", "keyevent", "4")
    if node_for(["Import photos"], True) is None:
        shell(
            "input",
            "swipe",
            str(W // 2),
            str(int(H * 0.78)),
            str(W // 2),
            str(int(H * 0.25)),
            "330",
        )
    tap("Import photos")
    time.sleep(0.4)
    # Prefer the actual folder. Do not select unrelated Recents or photos ever.
    if node_for([folder], True) is None:
        tap("Show roots", "Open navigation drawer")
        tap("Downloads")
    if node_for([folder], True) is None:
        raise AssertionError(
            "The test folder is absent from Downloads; see screenshot. No unrelated file was selected."
        )
    tap(folder)
    n = node_for([images[0], images[0][:-4]])
    tap_node(n, long=True)
    for name2 in images[1:]:
        tap(name2, name2[:-4])
    tap("Open", "Select", "Done")
    time.sleep(1)
    deadline = time.monotonic() + 12
    project = None
    summary = ""
    while time.monotonic() < deadline:
        for path in af("ls", "files/scans").splitlines():
            if not re.fullmatch(r"[\w-]+", path):
                continue
            j = json.loads(af("cat", "files/scans/" + path + "/project.json"))
            if j.get("name") == name:
                project = "files/scans/" + path
                summary = j.get("stage", "")
                break
        if project and "duplicate ignored" in summary:
            break
        time.sleep(0.25)
    assert (
        project
        and "3 photos imported." in summary
        and "1 duplicate ignored." in summary
    ), summary
    files = [
        f for f in af("ls", project + "/frames").splitlines() if f.endswith(".json")
    ]
    assert len(files) == 3
    for n in files:
        j = json.loads(af("cat", project + "/frames/" + n))
        assert (
            j["source"] == "import"
            and not any(k in j for k in ["pose", "intrinsics", "depthFile"])
            and max(j["width"], j["height"]) <= 2304
        )
    shot("01-imported")
    assert node_for(["Reconstruct   →"])
    tap("Review source frames  ›")
    tap("Next  ›")
    shot("02-frame")
    assert node_for(["Photo only · no measured pose"])
    if node_for(["Exclude this frame"], True) is None:
        shell(
            "input",
            "swipe",
            str(W // 2),
            str(int(H * 0.78)),
            str(W // 2),
            str(int(H * 0.25)),
            "330",
        )
    tap("Exclude this frame")
    assert node_for(["Include this frame"])
    shell("input", "keyevent", "4")
    assert node_for(["2 / 3 IN USE"])
    assert node_for(["Reconstruct   →"], True) is None
    tap("Review source frames  ›")
    tap("Next  ›")
    if node_for(["Include this frame"], True) is None:
        shell(
            "input",
            "swipe",
            str(W // 2),
            str(int(H * 0.78)),
            str(W // 2),
            str(int(H * 0.25)),
            "330",
        )
    tap("Include this frame")
    shell("input", "keyevent", "4")
    assert node_for(["Reconstruct   →"])
    if node_for(["Manage"], True) is None:
        shell(
            "input",
            "swipe",
            str(W // 2),
            str(int(H * 0.78)),
            str(W // 2),
            str(int(H * 0.25)),
            "330",
        )
    tap("Manage")
    tap("Delete project")
    tap("Delete")
    assert node_for(["Scan library"])
    print(
        "PASS: real system picker -> three private photos + one deduplicated item, reversible source exclusion with minimum enforcement, source inspection and deletion."
    )
except Exception:
    try:
        shot("failure")
    except Exception:
        pass
    raise
finally:
    for n in images:
        call("shell", "rm", "-f", remote + "/" + n, check=False)
    call("shell", "rmdir", remote, check=False)
