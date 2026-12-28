#!/usr/bin/env python3
"""B21 actual empty trim on the bundled genuine synthetic pottery, no source changes.
Only a disposable debug emulator may be used. Actual XYZ 0–10% selection, not fake mesh injection.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, default=Path("qa/home-empty-trim-b21"))
p.add_argument("--fixture", type=Path, default=Path("tests/qa/pottery"))
p.add_argument("--model", type=Path, default=Path("qa/b14-pottery"))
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





REFERENCE="files/scans/c73f80d9-aef1-41c4-bae9-a6f6f77325b1"
ASSET=Path("app/src/main/assets/examples/pottery")


def seek(axis,upper=True):
    prefix=axis+(" upper trim limit," if upper else " lower trim limit,")
    return find(prefix,contains=True,scroll=False)


def percent(node):
    return int(re.search(r"(\d+)%$",node.get("content-desc")).group(1))


def set_ten(axis):
    names={"X":"X · width","Y":"Y · height","Z":"Z · depth"}
    tap(names[axis],scroll=False)
    n=seek(axis);assert percent(seek(axis,False))==0
    x,y,r,b=map(int,re.findall(r"\d+",n.get("bounds")))
    density=int(re.findall(r"\d+",shell("wm","density"))[-1]);pad=round(16*density/160)
    span=r-x-2*pad; location=x+pad+round(span*.10)
    for _ in range(5):
        shell("input","tap",location,(y+b)//2);time.sleep(.35)
        n=seek(axis);value=percent(n)
        if value==10:break
        location+=round(span*(10-value)/100)
    else:raise AssertionError(f"Could not set {axis} upper limit exactly 10%: {value}")
    assert percent(seek(axis,False))==0


try:
    home();tap("Explore example: synthetic pottery reconstruction","Explore example")
    find(f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",limit=25,scroll=False)
    original=raw(REFERENCE,"model.ply"); result=raw(REFERENCE,"result.json")
    assert original==(ASSET/"model.ply").read_bytes() and result==(ASSET/"result.json").read_bytes()
    shot("01-full-source")
    tap("Trim mesh","Trim",scroll=False);find("Trim geometry",scroll=False)
    for axis in "XYZ":set_ten(axis)
    find("No geometry inside bounds",scroll=False)
    node=find("Done",enabled=False,scroll=False);assert node.get("enabled")=="false"
    t=tree(); assert not any(n.get("enabled")!="false" and (n.get("text") or n.get("content-desc")) in ("Export model","Export trim") for n in t.iter("node"))
    shot("02-empty-disabled")
    tap("Scan information",scroll=False)
    find("0 vertices · 0 triangles",contains=True,scroll=False)
    find("Empty trimmed preview. No geometry inside bounds. Adjust or reset the trim. Original unchanged.",contains=True,scroll=False)
    info=find("Unavailable for an empty selection.",contains=True,scroll=False)
    body=info.get("text") or info.get("content-desc") or ""
    assert "34,242 vertices" not in body and "67,654 triangles" not in body and "Bounds (X × Y × Z)\nUnavailable for an empty selection." in body,body
    shot("03-empty-details")
    tap("Close",scroll=False);tap("Reset",scroll=False)
    find("67,654 triangles kept",scroll=False)
    assert find("Done",scroll=False).get("enabled")=="true"
    tap("Done",scroll=False)
    find("34,242 vertices  /  67,654 faces",scroll=False)
    assert find("Export model",scroll=False).get("enabled")=="true"
    tap("Scan information",scroll=False)
    info=find("34,242 vertices · 67,654 triangles",contains=True,scroll=False)
    body=info.get("text") or info.get("content-desc") or ""
    assert "Unavailable for an empty selection." not in body and "Trimmed preview" not in body and "Bounds (X × Y × Z)" in body
    shot("04-reset-details")
    tap("Close",scroll=False)
    assert raw(REFERENCE,"model.ply")==original and raw(REFERENCE,"result.json")==result
    report={"exactTrimPercent":[0,10,0,10,0,10],"emptyVertices":0,"emptyTriangles":0,"boundsUnavailable":True,"doneDisabled":True,"exportUnavailableWhileEmpty":True,"resetVertices":34242,"resetFaces":67654,"resetExportEnabled":True,"originalBytesExact":True,"sourceSha256":hashlib.sha256(original).hexdigest()}
    (args.evidence/"verified.json").write_text(json.dumps(report,indent=2));print(json.dumps(report,indent=2))
except Exception:
    try:shot("failure")
    except Exception:pass
    raise
