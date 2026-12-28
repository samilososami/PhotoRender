#!/usr/bin/env python3
"""Actual B18 debug emulator: oversized optional result sidecar, source singular,
photo-guide modal returns, no-change capture leave preserving prior completed model.
Does not simulate or claim actual tracked AR Auto; that policy uses host tests.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, default=Path("qa/home-b18"))
p.add_argument("--resume", action="store_true", help="Recover existing test fixtures after unrelated emulator interruption")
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



# Valid metadata padded just one byte above the cap: fallback tests size, not malformed JSON.
cap=256*1024
OVERSIZED=RESULT+b" "*(cap+1-len(RESULT))
assert len(OVERSIZED)==cap+1 and json.loads(OVERSIZED)==prior


def expected_frames(n):
    out={}
    for i,source in enumerate(fixture_frames[:n]):
        j=json.loads(source.read_text()); stem=f"{i:05d}"
        out[stem+".jpg"]=source.with_suffix(".jpg").read_bytes()
        out[stem+".json"]=json.dumps({"width":j["width"],"height":j["height"],"source":"import"}).encode()
    return out


def seed(kind,n,status,result):
    ident=str(uuid.uuid4()); path="files/scans/"+ident
    meta={"name":"QA B18 "+kind+" "+ident[:8],"mode":"object","created":int(time.time()*1000),"status":status,"quality":"balanced","synthetic":True,"stage":"QA unchanged prior stage"}
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w") as archive:
        def add(name,data):
            info=tarfile.TarInfo(name); info.size=len(data); archive.addfile(info,io.BytesIO(data))
        add("project.json",json.dumps(meta).encode())
        if result is not None: add("model.ply",PLY); add("result.json",result)
        for name,data in expected_frames(n).items(): add("frames/"+name,data)
    runas("mkdir","-p",path+"/frames")
    call("exec-in","run-as",P,"tar","-x","-f","-","-C",path,stdin=buf.getvalue())
    return path


def check_bytes(path,n,result):
    expected=expected_frames(n)
    for _ in range(5):
        data={name:raw(path,"frames/"+name) for name in expected}
        names=runas("ls","-1",path+"/frames").decode().splitlines()
        if data==expected and set(names)==set(expected):break
        time.sleep(0.3)
    assert data==expected and set(names)==set(expected), "Source bytes/inventory changed"
    if result is not None:
        assert raw(path,"model.ply")==PLY and raw(path,"result.json")==result


def capture_screen():
    return find("Object capture",limit=12,scroll=False)


def open_photo_camera():
    tap("Add views")
    # Match only known app permission notices and its explicit photo-mode control.
    deadline=time.monotonic()+80
    last=[]
    while time.monotonic()<deadline:
        t=tree(); last=labels(t)
        lower={x.casefold() for x in last}
        if "photo guide" in lower and any(x in lower for x in ("capture","capture a new viewpoint","retry camera","retry the rear camera")):
            return "PHOTO GUIDE"
        if "camera offline" in lower and "object capture" in lower:
            return "CAMERA OFFLINE"
        actions=["While using the app","Only this time","Photo guide","Continue"]
        for action in actions:
            nodes=[n for n in t.iter("node") if (n.get("text") or "").casefold()==action.casefold() and n.get("enabled")!="false"]
            if nodes:
                # "PHOTO GUIDE" chip alone is not actionable; require button class / clickable.
                selected=next((n for n in nodes if n.get("clickable")=="true" or n.get("class")=="android.widget.Button"),None)
                if selected is not None: tap_node(selected);break
        else: time.sleep(0.4)
    raise AssertionError(f"Photo camera did not reach explicit photo mode: {last}")


def leave_stay():
    shell("input","keyevent","4")
    find("Leave capture?",scroll=False)
    find("Your 1 saved view stays in this project.",scroll=False)
    shot("04-singular-leave")
    tap("Stay",scroll=False); capture_screen()


if args.resume:
    paths=json.loads((args.evidence/"fixture.json").read_text())
else:
    paths={"oversized":seed("oversized",1,"draft",OVERSIZED),"one":seed("one-view",1,"complete",RESULT),"three":seed("three-views",3,"draft",None)}
    (args.evidence/"fixture.json").write_text(json.dumps(paths,indent=2))
O,A,B=paths["oversized"],paths["one"],paths["three"]
try:
    open_project(O)
    find("1 photo-only view · relative scale")
    find("UNKNOWN SCALE");find("Geometry counts not recorded");find("Open previous model")
    shot("01-oversized-unknown")
    tap("Open previous model")
    find(f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",limit=25,scroll=False)
    tap("Scan information")
    find("Scale was not recorded. Do not use for measurement.",contains=True)
    find(f"{prior['vertices']:,} vertices · {prior['faces']:,} triangles",contains=True)
    shot("02-oversized-viewer-actual-counts")
    tap("Close");check_bytes(O,1,OVERSIZED)
    open_project(A);find("Model ready");find("1 photo-only view · relative scale")
    camera_one=open_photo_camera();capture_screen()
    tap("Guide","Capture help and camera options",scroll=False)
    find("Object capture guide",scroll=False);shot("03-photo-guide")
    tap("Back to camera",scroll=False);capture_screen()
    leave_stay()
    tap("Finish","Finish capture and review",scroll=False)
    # The warning is transient; capture immediately before the slow accessibility dump.
    (args.evidence/"05-insufficient-finish.png").write_bytes(call("exec-out","screencap","-p").stdout)
    capture_screen()  # insufficient finish must not leave the camera screen
    shell("input","keyevent","4");find("Leave capture?",scroll=False)
    tap("Save and leave",scroll=False);find(project(A)["name"])
    find("Model ready");shot("06-unchanged-previous-complete")
    assert project(A)["status"]=="complete" and project(A)["stage"]=="QA unchanged prior stage" and "captureBaseline" not in project(A), project(A)
    check_bytes(A,1,RESULT)
    open_project(B);camera_three=open_photo_camera();capture_screen()
    tap("Finish","Finish capture and review",scroll=False)
    find("Finish with 3 views?",scroll=False);shot("07-finish-choice")
    tap("Keep capturing",scroll=False);capture_screen();shot("08-return-camera")
    shell("input","keyevent","4");find("Leave capture?",scroll=False)
    tap("Save and leave",scroll=False);find(project(B)["name"]);check_bytes(B,3,None)
    assert project(B)["status"]=="draft" and "captureBaseline" not in project(B),project(B)
    report={"oversizedValidResultBytes":len(OVERSIZED),"unknownScaleCountFallback":True,"viewerActualVertices":prior["vertices"],"viewerActualTriangles":prior["faces"],"singularSourceAndLeaveCopy":True,"photoGuideBackReturns":True,"photoLeaveStayReturns":True,"insufficientFinishStays":True,"shortFinishKeepCapturingReturns":True,"noChangeCompleteAndStageRetained":True,"originalSourceAndModelBytesExact":True,"oneViewCameraState":camera_one,"threeViewCameraState":camera_three,"trackedAuto":"Not exercised on physical AR hardware; deterministic host CaptureAutoStateTest covers state restoration"}
    (args.evidence/"verified.json").write_text(json.dumps(report,indent=2));print(json.dumps(report,indent=2))
except Exception:
    try:shot("failure")
    except Exception:pass
    raise
