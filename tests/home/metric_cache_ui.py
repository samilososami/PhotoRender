#!/usr/bin/env python3
"""B20 actual Viewer metric-type consistency and reserved cache exact PLY integrity.
Only disposable emulator fixtures; does not inject arbitrary user data or touch a phone.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, default=Path("qa/home-metric-cache-b20"))
p.add_argument("--resume", action="store_true", help="Reuse existing isolated fixture IDs")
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




source=fixture_frames[0]; given=json.loads(source.read_text())
JPG=source.with_suffix(".jpg").read_bytes()
FRAME=json.dumps({"width":given["width"],"height":given["height"],"source":"import"}).encode()
CASES={"string-true":"true","boolean-true":True,"boolean-false":False}
RESULTS={key:json.dumps({**prior,"metric":metric}).encode() for key,metric in CASES.items()}


def seed(kind):
    ident=str(uuid.uuid4()); path="files/scans/"+ident
    meta={"name":"QA B20 "+kind+" "+ident[:8],"mode":"object","created":int(time.time()*1000),"status":"complete","quality":"balanced","synthetic":True,"stage":"QA old stage retained"}
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w") as archive:
        def add(n,data):
            info=tarfile.TarInfo(n);info.size=len(data);archive.addfile(info,io.BytesIO(data))
        add("project.json",json.dumps(meta).encode());add("model.ply",PLY);add("result.json",RESULTS[kind]);add("frames/00000.jpg",JPG);add("frames/00000.json",FRAME)
    runas("mkdir","-p",path+"/frames")
    call("exec-in","run-as",P,"tar","-x","-f","-","-C",path,stdin=buf.getvalue())
    return path


def verify(kind,path):
    assert project(path)["status"]=="complete" and project(path)["stage"]=="QA old stage retained"
    for _ in range(5):
        if raw(path,"model.ply")==PLY and raw(path,"result.json")==RESULTS[kind] and raw(path,"frames/00000.jpg")==JPG and raw(path,"frames/00000.json")==FRAME:return
        time.sleep(0.3)
    raise AssertionError("Stored result or source bytes changed")


def save_glb():
    tap("Save GLB. Blender-ready scene · geometry and vertex colour","GLB")
    find("SAVE",scroll=False);t=tree()
    roots=[n for n in t.iter("node") if n.get("text")=="Downloads"]
    if not roots:
        tap("Show roots","Open navigation drawer",scroll=False);tap("Downloads",scroll=False);t=tree()
    elif len(roots)==1:tap_node(roots[0]);t=tree()
    filename=next((n for n in t.iter("node") if n.get("class")=="android.widget.EditText" and n.get("text","").lower().endswith(".glb")),None)
    assert filename is not None,labels(t)
    NAME="PhotoRender-B20-unknown-"+uuid.uuid4().hex[:8]+".glb"; REMOTE="/sdcard/Download/"+NAME
    assert call("shell","test","-e",REMOTE,check=False).returncode!=0
    tap_node(filename);shell("input","keycombination","KEYCODE_CTRL_LEFT","KEYCODE_A");shell("input","text",NAME)
    find(NAME,scroll=False);shot("string-true-picker");tap("SAVE",scroll=False)
    deadline=time.monotonic()+60;last=-1;stable=0
    while time.monotonic()<deadline:
        size=shell("stat","-c","%s",REMOTE,check=False)
        if size.isdigit() and int(size)>100:
            if int(size)==last:stable+=1
            else:last=int(size);stable=0
            if stable>=2:break
        time.sleep(0.4)
    else:raise AssertionError("SAF GLB did not appear")
    local=args.evidence/NAME;call("pull",REMOTE,local)
    import struct
    b=local.read_bytes(); magic,version,length=struct.unpack_from("<4sII",b); assert magic==b"glTF" and version==2 and length==len(b)
    size,type_=struct.unpack_from("<II",b,12);assert type_==0x4E4F534A
    content=json.loads(b[20:20+size]);assert content["extras"]["photorenderScale"]=="not_recorded",content.get("extras")
    return {"file":NAME,"sha256":hashlib.sha256(b).hexdigest(),"bytes":len(b),"scale":content["extras"]["photorenderScale"]}


def inspect(kind,path):
    metric=CASES[kind]; is_m=metric is True; unknown=isinstance(metric,str)
    open_project(path)
    find("Stored model · unverified" if unknown else "Model ready")
    find("UNKNOWN SCALE" if unknown else "METRIC ESTIMATE" if is_m else "RELATIVE SCALE")
    shot(kind+"-project");tap("Open stored model" if unknown else "Open 3D model")
    find(f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",limit=25,scroll=False)
    t=tree();grid=next((label for label in labels(t) if label.startswith("GRID")),None);assert grid,labels(t)
    assert grid.endswith((" m"," cm"," mm")) if is_m else grid.endswith(" units"),grid
    shot(kind+"-grid")
    tap("Trim mesh","Trim",scroll=False);find("Trim geometry",scroll=False)
    t=tree(); limits=[label for label in labels(t) if " START " in label or " END " in label or " trim limit," in label]
    assert len(limits)>=2,labels(t)
    unit=" m  ·  " if is_m else " u  ·  "
    assert all(unit in x for x in limits),limits
    shot(kind+"-trim");tap("Cancel",scroll=False)
    tap("Scan information",scroll=False)
    detail="Scale was not recorded. Do not use for measurement." if unknown else "Metric estimate (metres). Not survey-grade." if is_m else "Relative units. Set a known reference length in Blender before measuring."
    info=find(detail,contains=True,scroll=False)
    message=info.get("text") or info.get("content-desc") or ""
    bounds=message.split("Bounds (X × Y × Z)\n",1)[-1].split("\n",1)[0]
    assert bounds.endswith(" m" if is_m else " units"),bounds
    shot(kind+"-details");tap("Close",scroll=False)
    tap("Export model",scroll=False)
    warning="Scale was not recorded. Do not use for measurement." if unknown else "Estimated metric scale. Not for precision measurement." if is_m else "Scale is not absolute. Set a reference length before measuring."
    find(warning,scroll=False);shot(kind+"-export")
    exported=save_glb() if unknown else None
    if not unknown:tap("Cancel export",scroll=False)
    verify(kind,path)
    return {"grid":grid,"trim":limits,"bounds":bounds,"details":detail,"exportWarning":warning,"actualGLB":exported}


REFERENCE="files/scans/c73f80d9-aef1-41c4-bae9-a6f6f77325b1"
ASSET=Path("app/src/main/assets/examples/pottery")

def cache_open():
    home();tap("Explore example: synthetic pottery reconstruction","Explore example")
    find(f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",limit=25,scroll=False)
    j=project(REFERENCE)
    assert j["reference"] is True and j["synthetic"] is True and j["name"]=="Synthetic pottery",j


def cache_write(relative,data):
    assert relative in ("model.ply","qa-b20-sentinel.txt")
    j=project(REFERENCE); assert j["reference"] is True and j["synthetic"] is True
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w") as archive:
        info=tarfile.TarInfo(relative);info.size=len(data);archive.addfile(info,io.BytesIO(data))
    call("exec-in","run-as",P,"tar","-x","-f","-","-C",REFERENCE,stdin=buf.getvalue())


if args.resume:paths=json.loads((args.evidence/"fixture.json").read_text())
else:
    paths={kind:seed(kind) for kind in CASES}
    (args.evidence/"fixture.json").write_text(json.dumps(paths,indent=2))
try:
    observations={kind:inspect(kind,paths[kind]) for kind in CASES}
    cache_open(); cache_result=raw(REFERENCE,"result.json"); cache_ply=raw(REFERENCE,"model.ply")
    assert cache_result==(ASSET/"result.json").read_bytes() and cache_ply==(ASSET/"model.ply").read_bytes()
    truncated=cache_ply[:128];corrupted=bytearray(cache_ply);corrupted[len(corrupted)//2]^=1;corrupted=bytes(corrupted)
    for kind,damaged in (("truncated",truncated),("same-length",corrupted)):
        home();cache_write("model.ply",damaged)
        assert raw(REFERENCE,"model.ply")==damaged and raw(REFERENCE,"result.json")==cache_result
        cache_open();assert raw(REFERENCE,"model.ply")==cache_ply and raw(REFERENCE,"result.json")==cache_result
        shot("cache-"+kind+"-restored")
    home();cache_write("model.ply",truncated);cache_write("qa-b20-sentinel.txt",b"QA B20 sentinel must not be erased")
    tap("Explore example: synthetic pottery reconstruction","Explore example")
    find("Couldn’t open example","Couldn't open example",limit=20,scroll=False)
    find("The example location contains other saved data. Nothing was replaced.",contains=True,scroll=False)
    shot("cache-refuses-extra")
    assert raw(REFERENCE,"qa-b20-sentinel.txt")==b"QA B20 sentinel must not be erased" and raw(REFERENCE,"model.ply")==truncated and raw(REFERENCE,"result.json")==cache_result
    tap("OK",scroll=False);runas("rm",REFERENCE+"/qa-b20-sentinel.txt")
    cache_open();assert raw(REFERENCE,"model.ply")==cache_ply and raw(REFERENCE,"result.json")==cache_result
    for kind in CASES:verify(kind,paths[kind])
    report={"measurementLabels":observations,"truncatedCacheRestored":True,"sameLengthCorruptedCacheRestored":True,"unexpectedCacheContentPreserved":True,"sourceModelResultBytesExact":True,"referenceSha256":hashlib.sha256(cache_ply).hexdigest()}
    (args.evidence/"verified.json").write_text(json.dumps(report,indent=2));print(json.dumps(report,indent=2))
except Exception:
    try:shot("failure")
    except Exception:pass
    raise
