#!/usr/bin/env python3
"""B22 baseline / B23 fixed actual project-dialog navigation test on isolated QA fixtures only.
Notification-equivalent OPEN(B) while A rename/quality dialogs are visible; do not infer ordering.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, default=Path("qa/home-modal-scope-b23"))
p.add_argument("--resume", action="store_true", help="Reuse existing isolated fixture IDs")
p.add_argument("--baseline", action="store_true", help="Record behavior of old B22; only fresh QA fixtures may be mutated")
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
BROKEN=b'{"name":'


def seed(kind,damaged=False):
    ident=str(uuid.uuid4());path="files/scans/"+ident
    meta={"name":"QA Modal "+kind+" "+ident[:8],"mode":"object","created":int(time.time()*1000),"status":"complete","quality":"balanced","synthetic":True,"stage":"QA unchanged prior stage"}
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w") as archive:
        def add(n,data):
            info=tarfile.TarInfo(n);info.size=len(data);archive.addfile(info,io.BytesIO(data))
        add("project.json",BROKEN if damaged else json.dumps(meta).encode());add("model.ply",PLY);add("result.json",RESULT)
        add("frames/00000.jpg",JPG);add("frames/00000.json",FRAME)
    runas("mkdir","-p",path+"/frames")
    call("exec-in","run-as",P,"tar","-x","-f","-","-C",path,stdin=buf.getvalue())
    return path


def check_bytes(path):
    for _ in range(5):
        if raw(path,"model.ply")==PLY and raw(path,"result.json")==RESULT and raw(path,"frames/00000.jpg")==JPG and raw(path,"frames/00000.json")==FRAME:return
        time.sleep(.3)
    raise AssertionError("Source or stored model bytes changed")


def visible(*names):
    t=tree();terms={n.casefold() for n in names}
    return any((node.get(key) or "").casefold() in terms for node in t.iter("node") for key in ("text","content-desc"))


def rename_field(name):
    tap("Manage");tap("Rename",scroll=False);find("Rename project",scroll=False)
    t=tree(); field=next(n for n in t.iter("node") if n.get("class")=="android.widget.EditText")
    tap_node(field);shell("input","keycombination","KEYCODE_CTRL_LEFT","KEYCODE_A");shell("input","text",name)
    find(name,scroll=False)
    if "mInputShown=true" in shell("dumpsys","input_method"):shell("input","keyevent","4")
    find("Rename project",scroll=False)


def project_intent(target,name):
    output=shell("am","start","-W","-n",P+"/.MainActivity","-f","0x24000000","-a","photorender.OPEN","--es","scan_dir",base+"/"+target)
    (args.evidence/(name+"-intent.txt")).write_text(output)
    time.sleep(.5);shot(name+"-after")
    return output


def metadata_pair():return {"A":project(A),"B":project(B)}


if args.resume:
    data=json.loads((args.evidence/"fixture.json").read_text());A,B,D=data["a"],data["b"],data["damaged"]
else:
    A,B,D=seed("original-A"),seed("later-B"),seed("damaged",True)
    (args.evidence/"fixture.json").write_text(json.dumps({"a":A,"b":B,"damaged":D},indent=2))
initial=metadata_pair(); mode="B22 baseline" if args.baseline else "B23 fixed"
assert all(j.get("synthetic") is True and j["name"].startswith("QA Modal ") and j["quality"]=="balanced" for j in initial.values()),"Fresh dedicated QA project fixtures required"
marker="QA-STALE-RENAME-"+uuid.uuid4().hex[:6]
normal_name="QA-NORMAL-RENAME-"+uuid.uuid4().hex[:6]
try:
    open_project(A);rename_field(marker);shot("01-A-rename-pending")
    project_intent(B,"02-rename-B-open")
    rename_remained=visible("Rename project")
    if rename_remained:tap("Save",scroll=False)
    time.sleep(.4);after_rename=metadata_pair()
    if not args.baseline:assert after_rename==initial,("Stale rename changed metadata",after_rename)
    else:assert after_rename["A"]["name"]==initial["A"]["name"] or after_rename["A"]["name"]==marker
    shot("03-rename-result")
    open_project(A);tap("Quality: Balanced");find("Reconstruction quality",scroll=False);shot("04-A-quality-pending")
    project_intent(B,"05-quality-B-open")
    quality_remained=visible("Reconstruction quality")
    if quality_remained:tap("Detail · higher memory use",scroll=False)
    time.sleep(.4);after_quality=metadata_pair()
    if not args.baseline:assert after_quality==initial,("Stale quality changed metadata",after_quality)
    shot("06-quality-result")
    # Normal controls must still work, including nested Manage→Rename token replacement.
    open_project(A);rename_field(normal_name);tap("Save",scroll=False);find(normal_name)
    assert project(A)["name"]==normal_name and project(B)==after_quality["B"]
    shot("07-normal-rename-A")
    tap("Quality: Balanced","Quality: Detail");tap("Detail · higher memory use",scroll=False);find("Quality: Detail")
    assert project(A)["quality"]=="detail" and project(B)==after_quality["B"]
    shot("08-normal-quality-A")
    # A normal destructive confirmation can be canceled; never confirm deletion in this harness.
    tap("Manage");tap("Delete project",scroll=False);find('Delete “'+normal_name+'”?',scroll=False);tap("Keep project",scroll=False);find(normal_name)
    if not args.baseline:
        # Exercise the normal damaged-workspace modal's open and cancel path on only this QA fixture.
        home();tap("Damaged workspace · "+Path(D).name[:8]);tap("Recover as new draft");find("Recover a copy",scroll=False);shot("09-damaged-recovery-open");tap("Cancel",scroll=False)
        assert raw(D,"project.json")==BROKEN
    for pth in (A,B,D):check_bytes(pth)
    result={"mode":mode,"renameDialogRemainedAfterOpenB":rename_remained,"qualityDialogRemainedAfterOpenB":quality_remained,"staleRenameWroteB":after_rename["B"]["name"]==marker,"staleQualityWroteB":after_quality["B"]["quality"]=="detail", "staleRenameWroteA":after_rename["A"]["name"]==marker,"staleQualityWroteA":after_quality["A"]["quality"]=="detail","normalRenameA":project(A)["name"],"normalQualityA":project(A)["quality"],"normalDeleteCanceled":True,"damagedRecoveryOpenCanceled":not args.baseline,"sourceGeometryResultBytesExact":True,"initial":initial,"afterStaleRename":after_rename,"afterStaleQuality":after_quality}
    (args.evidence/"verified.json").write_text(json.dumps(result,indent=2));print(json.dumps(result,indent=2))
except Exception:
    try:shot("failure")
    except Exception:pass
    raise
