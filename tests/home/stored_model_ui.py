#!/usr/bin/env python3
"""B19 actual missing/empty/invalid sidecar inspection and real SAF original PLY export.
Only disposable emulator data; synthetic seed geometry is a genuine prior QA reconstruction.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, default=Path("qa/home-stored-model-b19"))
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



CAP=256*1024
OVER=RESULT+b" "*(CAP+1-len(RESULT))
assert json.loads(OVER)==prior and len(OVER)==CAP+1
source=fixture_frames[0]; given=json.loads(source.read_text())
JPG=source.with_suffix(".jpg").read_bytes()
FRAME=json.dumps({"width":given["width"],"height":given["height"],"source":"import"}).encode()
CASES={"complete-missing":("complete",None),"draft-empty":("draft",b""),"complete-empty":("complete",b""),"draft-missing":("draft",None),"complete-malformed":("complete",b"{broken"),"complete-oversize":("complete",OVER)}


def seed(kind,status,result):
    ident=str(uuid.uuid4()); path="files/scans/"+ident
    meta={"name":"QA B19 "+kind+" "+ident[:8],"mode":"object","created":int(time.time()*1000),"status":status,"quality":"balanced","synthetic":True,"stage":"QA old stage retained"}
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w") as archive:
        def add(n,data):
            info=tarfile.TarInfo(n);info.size=len(data);archive.addfile(info,io.BytesIO(data))
        add("project.json",json.dumps(meta).encode());add("model.ply",PLY)
        if result is not None:add("result.json",result)
        add("frames/00000.jpg",JPG);add("frames/00000.json",FRAME)
    runas("mkdir","-p",path+"/frames")
    call("exec-in","run-as",P,"tar","-x","-f","-","-C",path,stdin=buf.getvalue())
    return path


def exists(path):
    return call("shell","run-as",P,"test","-e",path,check=False).returncode==0


def verify(path,status,result):
    assert project(path)["status"]==status and project(path)["stage"]=="QA old stage retained",project(path)
    for _ in range(5):
        if (raw(path,"model.ply")==PLY and raw(path,"frames/00000.jpg")==JPG and raw(path,"frames/00000.json")==FRAME):break
        time.sleep(0.3)
    else: raise AssertionError("Stored source/model bytes changed")
    if result is None:
        assert not exists(path+"/result.json"),"Missing sidecar unexpectedly created"
    else:
        assert exists(path+"/result.json") and raw(path,"result.json")==result,"Result bytes changed"


def save_ply(kind):
    tap("Export model")
    find("Scale was not recorded. Do not use for measurement.")
    shot(kind+"-export-unknown")
    tap("Save PLY. Original coloured geometry · ASCII format","PLY")
    find("SAVE",scroll=False)
    t=tree(); roots=[n for n in t.iter("node") if n.get("text")=="Downloads"]
    if not roots:
        tap("Show roots","Open navigation drawer",scroll=False);tap("Downloads",scroll=False);t=tree()
    elif len(roots)==1:
        tap_node(roots[0]);t=tree()
    filename=next((n for n in t.iter("node") if n.get("class")=="android.widget.EditText" and n.get("text","").lower().endswith(".ply")),None)
    assert filename is not None,labels(t)
    NAME="PhotoRender-B19-"+kind+"-"+uuid.uuid4().hex[:8]+".ply"
    REMOTE="/sdcard/Download/"+NAME
    assert call("shell","test","-e",REMOTE,check=False).returncode!=0
    tap_node(filename);shell("input","keycombination","KEYCODE_CTRL_LEFT","KEYCODE_A");shell("input","text",NAME)
    find(NAME,scroll=False);shot(kind+"-picker");tap("SAVE",scroll=False)
    deadline=time.monotonic()+60
    while time.monotonic()<deadline:
        size=shell("stat","-c","%s",REMOTE,check=False)
        if size.isdigit() and int(size)==len(PLY):
            time.sleep(0.5);break
        time.sleep(0.4)
    else:raise AssertionError("Exact SAF PLY length did not appear")
    local=args.evidence/NAME;call("pull",REMOTE,local)
    assert local.read_bytes()==PLY,"Original PLY SAF export is not exact"
    return {"file":NAME,"sha256":hashlib.sha256(local.read_bytes()).hexdigest(),"bytes":local.stat().st_size}


def view_case(kind,path,export=False):
    status,result=CASES[kind];open_project(path)
    find("Stored model · unverified" if status=="complete" else "Draft")
    find("UNKNOWN SCALE");find("Geometry counts not recorded")
    find("Stored geometry. Reconstruction details or scale are unverified.")
    shot(kind+"-project")
    tap("Open stored model" if status=="complete" else "Open previous model")
    find(f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",limit=25,scroll=False)
    tap("Scan information")
    find("Scale was not recorded. Do not use for measurement.",contains=True)
    find(f"{prior['vertices']:,} vertices · {prior['faces']:,} triangles",contains=True)
    shot(kind+"-viewer");tap("Close")
    report=save_ply(kind) if export else None
    verify(path,status,result)
    return report


REFERENCE="files/scans/c73f80d9-aef1-41c4-bae9-a6f6f77325b1"
ASSET=Path("app/src/main/assets/examples/pottery")

def cache_open():
    home();tap("Explore example: synthetic pottery reconstruction","Explore example")
    find(f"{prior['vertices']:,} vertices  /  {prior['faces']:,} faces",limit=25,scroll=False)
    j=project(REFERENCE)
    assert j["reference"] is True and j["synthetic"] is True and j["name"]=="Synthetic pottery",j


def cache_write(relative, data):
    assert relative in ("result.json","qa-b19-sentinel.txt")
    # Allowed only for the verified reserved synthetic cache, never a personal project.
    j=project(REFERENCE); assert j["reference"] is True and j["synthetic"] is True
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w") as archive:
        info=tarfile.TarInfo(relative);info.size=len(data);archive.addfile(info,io.BytesIO(data))
    call("exec-in","run-as",P,"tar","-x","-f","-","-C",REFERENCE,stdin=buf.getvalue())


if args.resume: paths=json.loads((args.evidence/"fixture.json").read_text())
else:
    paths={kind:seed(kind,status,result) for kind,(status,result) in CASES.items()}
    (args.evidence/"fixture.json").write_text(json.dumps(paths,indent=2))
try:
    exports={}
    for kind in ("complete-missing","draft-empty","complete-empty","draft-missing"):
        saved=view_case(kind,paths[kind],export=kind in ("complete-missing","draft-empty"))
        if saved:exports[kind]=saved
    # Nonempty unusable metadata: project state remains truthful, actual Viewer uses geometry.
    for kind in ("complete-malformed","complete-oversize"):
        view_case(kind,paths[kind])
    # The reserved cache starts from the actual embedded example, not injected geometry.
    cache_open(); cache_result=raw(REFERENCE,"result.json"); cache_ply=raw(REFERENCE,"model.ply")
    assert cache_result==(ASSET/"result.json").read_bytes() and cache_ply==(ASSET/"model.ply").read_bytes()
    home(); oversize=cache_result+b" "*(CAP+1-len(cache_result));cache_write("result.json",oversize)
    cache_open(); assert raw(REFERENCE,"result.json")==cache_result and raw(REFERENCE,"model.ply")==cache_ply
    shot("cache-restored")
    # Unknown extra content blocks replacement, even for the reserved reference ID. Preserve then
    # remove only our own QA sentinel; normal cache regeneration is the final state.
    home();cache_write("result.json",oversize);cache_write("qa-b19-sentinel.txt",b"QA sentinel must not be erased")
    tap("Explore example: synthetic pottery reconstruction","Explore example")
    find("Couldn’t open example","Couldn't open example",limit=20,scroll=False)
    find("The example location contains other saved data. Nothing was replaced.",contains=True,scroll=False)
    shot("cache-refuses-extra")
    assert raw(REFERENCE,"qa-b19-sentinel.txt")==b"QA sentinel must not be erased" and raw(REFERENCE,"result.json")==oversize and raw(REFERENCE,"model.ply")==cache_ply
    tap("OK",scroll=False);runas("rm",REFERENCE+"/qa-b19-sentinel.txt")
    cache_open();assert raw(REFERENCE,"result.json")==cache_result and raw(REFERENCE,"model.ply")==cache_ply
    for kind,(status,result) in CASES.items():verify(paths[kind],status,result)
    report={"sixCasesInspected":list(CASES),"missingAndEmptyCompleteHonestUnverified":True,"missingAndEmptyDraftRetained":True,"malformedAndOversizeUnknown":True,"actualVertices":prior["vertices"],"actualFaces":prior["faces"],"exactSAFPlyExports":exports,"sourceResultModelBytesUnchanged":True,"oversizedReferenceCacheRestored":True,"unexpectedCacheContentPreserved":True}
    (args.evidence/"verified.json").write_text(json.dumps(report,indent=2));print(json.dumps(report,indent=2))
except Exception:
    try:shot("failure")
    except Exception:pass
    raise
