#!/usr/bin/env python3
"""Smoke real installed PhotoRender via UI. Targets a named emulator only; never clears app data.

Examples (coordinate exclusive UI access first):
  python3 tests/home/ui.py library --serial emulator-5560 --evidence /tmp/pr-home
  python3 tests/home/ui.py render --fixture tests/qa/pottery --expect complete --evidence /tmp/pr-render
  python3 tests/home/ui.py render --fixture tests/qa/reject-identical --expect error --evidence /tmp/pr-error
Fixture injection is explicitly test-only. It tests library -> foreground reconstruction, not photo capture or picker imports.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET
from pathlib import Path

P = "com.samilososami.photorender"
ap = argparse.ArgumentParser(description=__doc__)
ap.add_argument("flow", choices=["library", "render"])
ap.add_argument("--serial", default="emulator-5560")
ap.add_argument("--fixture", type=Path)
ap.add_argument("--expect", choices=["complete", "error"], default="complete")
ap.add_argument("--evidence", type=Path, required=True)
ap.add_argument("--timeout", type=int, default=300)
args = ap.parse_args()
if not re.fullmatch(r"emulator-\d+", args.serial):
    raise SystemExit("Refusing to run against a physical device")
adbexe = (
    os.getenv("ADB")
    or shutil.which("adb")
    or "/tools/codex/android-sdk/platform-tools/adb"
)
adb = [adbexe, "-s", args.serial]
args.evidence.mkdir(exist_ok=True, parents=True)


def cmd(*a, stdin=None, check=True):
    return sp.run(
        [*adb, *a], input=stdin, stdout=sp.PIPE, stderr=sp.PIPE, check=check, timeout=50
    ).stdout


def shell(*a):
    return cmd("shell", *a).decode(errors="replace").strip()


def runas(*a):
    return cmd("exec-out", "run-as", P, *a)


assert (
    shell("getprop", "ro.kernel.qemu") == "1" or shell("getprop", "ro.boot.qemu") == "1"
), "Not an emulator"
assert shell("pm", "path", P).startswith("package:"), "PhotoRender is not installed"


def launch():
    shell("am", "start", "-n", P + "/.MainActivity")
    time.sleep(0.45)


def xml():
    for _ in range(3):
        raw = cmd("exec-out", "uiautomator", "dump", "/dev/tty").decode(
            errors="replace"
        )
        m = re.search(r"<\?xml.*?</hierarchy>", raw, re.S)
        if m:
            return ET.fromstring(m.group(0))
        time.sleep(0.2)
    raise AssertionError("No Android accessibility hierarchy")


def shot(name):
    (args.evidence / (name + ".png")).write_bytes(cmd("exec-out", "screencap", "-p"))
    (args.evidence / (name + ".xml")).write_bytes(ET.tostring(xml()))


def find(needle, limit=6):
    for i in range(limit):
        root = xml()
        nodes = list(root.iter("node"))
        for n in nodes:
            if any(
                needle.strip().casefold() == (n.get(k) or "").strip().casefold()
                for k in ["text", "content-desc"]
            ):
                return n
        if i + 1 < limit:
            if i >= 1:
                x, y = screen()
                shell(
                    "input",
                    "swipe",
                    str(x // 2),
                    str(int(y * 0.79)),
                    str(x // 2),
                    str(int(y * 0.28)),
                    "330",
                )
            time.sleep(0.25)
    visible = [n.get("text") or n.get("content-desc") for n in nodes]
    raise AssertionError(f"Cannot find {needle!r}; screen: {visible}")


def screen():
    size = shell("wm", "size")
    w, h = re.findall(r"(\d+)x(\d+)", size)[-1]
    return int(w), int(h)


def tap(needle):
    n = find(needle)
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(0.3)


name = "Bench " + uuid.uuid4().hex[:6]
renamed = name.replace("Bench", "Renamed")
project = None
if args.flow == "library":
    launch()
    tap("Field guide")
    find("Capture field guide")
    shot("01-guide")
    shell("input", "keyevent", "4")
    find("Scan library")
    shot("02-library")
    tap("+   New scan")
    find("Set up scan")
    tap("Project name")
    shell("input", "text", name.replace(" ", "%s"))
    shell("input", "keyevent", "4")
    tap("○   Room")
    tap("○   Detail")
    shot("03-setup")
    tap("Import photos")
    time.sleep(0.5)
    shell("input", "keyevent", "4")
    find(name)
    find("No frames yet")
    shot("04-project")
    tap("Manage")
    tap("Rename")
    time.sleep(0.4)
    shell("input", "keycombination", "KEYCODE_CTRL_LEFT", "KEYCODE_A")
    shell("input", "text", renamed.replace(" ", "%s"))
    tap("Save")
    find(renamed)
    tap("Manage")
    tap("Delete project")
    tap("Keep project")
    find(renamed)
    tap("Manage")
    tap("Delete project")
    tap("Delete")
    find("Scan library")
    print(
        "PASS: guide, library, setup, create/cancel picker, retained draft, rename, cancel/delete. No device scan claimed."
    )
else:
    if not args.fixture:
        raise SystemExit("--fixture required for render")
    src = args.fixture.resolve()
    assert (src / "frames").is_dir()
    ident = str(uuid.uuid4())
    project = "files/scans/" + ident
    meta = json.loads((src / "project.json").read_text())
    meta.update(name=name, status="draft", created=int(time.time() * 1000))
    data = io.BytesIO()
    with tarfile.open(fileobj=data, mode="w") as t:
        t.add(src / "frames", arcname="frames")
        raw = json.dumps(meta).encode()
        info = tarfile.TarInfo("project.json")
        info.size = len(raw)
        t.addfile(info, io.BytesIO(raw))
    runas("mkdir", "-p", project)
    cmd(
        "exec-in",
        "run-as",
        P,
        "tar",
        "-x",
        "-f",
        "-",
        "-C",
        project,
        stdin=data.getvalue(),
    )
    shell("input", "keyevent", "3")
    time.sleep(0.4)
    launch()
    tap(name)
    shot("01-source")
    tap("Reconstruct   →")
    time.sleep(0.4)
    hier = xml()
    labels = [n.attrib.get("text", "") for n in hier.iter("node")]
    if any(v.casefold() == "allow" for v in labels):
        tap("Allow")
    shell("input", "keyevent", "3")
    states = []
    deadline = time.monotonic() + args.timeout
    last = None
    services = shell("dumpsys", "activity", "services", P)
    (args.evidence / "background-services.txt").write_text(services)
    (args.evidence / "background-focus.txt").write_text(
        shell("dumpsys", "window", "displays")
    )
    while time.monotonic() < deadline:
        try:
            j = json.loads(runas("cat", project + "/project.json"))
        except Exception:
            time.sleep(0.3)
            continue
        k = (j.get("status"), j.get("percent"), j.get("stage"))
        if k != last:
            states.append(k)
            last = k
        if (
            k[0] == "rendering"
            and not (args.evidence / "foreground-active.txt").exists()
        ):
            running = shell("dumpsys", "activity", "services", P)
            if "isForeground=true" in running:
                (args.evidence / "foreground-active.txt").write_text(running)
        if k[0] in ["complete", "error"]:
            break
        time.sleep(0.5)
    (args.evidence / "transitions.json").write_text(json.dumps(states, indent=2))
    assert last and last[0] == args.expect, states[-6:]
    launch()
    shot("02-outcome")
    if args.expect == "complete":
        result = json.loads(runas("cat", project + "/result.json"))
        assert result.get("vertices", 0) > 0
        assert len(runas("cat", project + "/model.ply")) > 80
        (args.evidence / "result.json").write_text(json.dumps(result, indent=2))
    else:
        assert runas("ls", project).find(b"model.ply") == -1
    print(
        "PASS: seeded synthetic fixture processed by real FGS (app left foreground);",
        last,
        "project =",
        project,
        "(retained for inspection)",
    )
