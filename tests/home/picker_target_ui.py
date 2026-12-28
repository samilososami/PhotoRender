#!/usr/bin/env python3
"""B22 actual Android picker routing, observing rather than assuming CLEAR_TOP|SINGLE_TOP ordering.
Two disposable QA projects and two own uniquely named SAF test documents only.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, default=Path("qa/home-picker-route-b22"))
p.add_argument("--resume", action="store_true", help="Resume existing test fixtures after emulator dialog")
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





def seed(kind):
    ident=str(uuid.uuid4());path="files/scans/"+ident
    meta={"name":"QA B22 "+kind+" "+ident[:8],"mode":"object","created":int(time.time()*1000),"status":"draft","quality":"balanced","synthetic":True}
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w") as archive:
        data=json.dumps(meta).encode();info=tarfile.TarInfo("project.json");info.size=len(data);archive.addfile(info,io.BytesIO(data))
    runas("mkdir","-p",path+"/frames")
    call("exec-in","run-as",P,"tar","-x","-f","-","-C",path,stdin=buf.getvalue())
    return path


def records(path):
    names=runas("ls","-1",path+"/frames").decode().splitlines()
    return {n:raw(path,"frames/"+n) for n in names if re.fullmatch(r"\d+\.(jpg|json)",n)}


def assert_single(path):
    deadline=time.monotonic()+35
    while time.monotonic()<deadline:
        r=records(path);j=project(path)
        if len(r)==2 and "importProcess" not in j and "1 photo imported." in j.get("importFeedback",""):break
        time.sleep(.3)
    else:raise AssertionError((path, list(r),j))
    meta=next(json.loads(v) for n,v in r.items() if n.endswith(".json"))
    assert meta.get("source")=="import" and meta.get("importHash") and not any(k in meta for k in ("pose","depthFile"))
    return r,meta["importHash"]


def picker_optional(*terms):
    values={s.casefold() for s in terms}
    for node in tree().iter("node"):
        for attr in ("content-desc","text"):
            label=(node.get(attr) or "").casefold()
            if label in values or any(t.endswith(".jpg") and label.startswith(t+",") for t in values):return node
    return None


def picker_document(name):
    tap("Import photos");time.sleep(.4)
    n=picker_optional(name,name[:-4])
    if n is None:
        folder_node=picker_optional(folder)
        if folder_node is None:
            tap("Show roots","Open navigation drawer",scroll=False);tap("Downloads",scroll=False);folder_node=picker_optional(folder)
        if folder_node is None:
            tap("Show roots","Open navigation drawer",scroll=False);model=shell("getprop","ro.product.model");tap(model,"Internal storage",scroll=False);tap("Download","Downloads",scroll=False);folder_node=picker_optional(folder)
        assert folder_node is not None,"Refusing to select an unrelated document"
        tap_node(folder_node);n=picker_optional(name,name[:-4])
    assert n is not None,"Own fixture document not present"
    return n


def choose(n):
    tap_node(n);time.sleep(.35)
    confirm=picker_optional("Open","Select","Done")
    if confirm is not None:tap_node(confirm)


def observed_activities(name):
    dump=shell("dumpsys","activity","activities")
    lines=[x for x in dump.splitlines() if any(token in x.casefold() for token in (P.casefold(),"documentsui","topresumedactivity","resumedactivity","mresumedactivity"))]
    (args.evidence/(name+".txt")).write_text("\n".join(lines))
    return lines


if args.resume:
    data=json.loads((args.evidence/"fixture.json").read_text());A,B,folder=data["a"],data["b"],data["folder"]
else:
    A,B=seed("original-A"),seed("later-B");folder="PhotoRenderPickerB22_"+uuid.uuid4().hex[:8]
    remote="/sdcard/Download/"+folder;shell("mkdir","-p",remote)
    for i in range(2):
        n=f"B22-{i+1}.jpg"; call("push",fixture_frames[i].with_suffix(".jpg"),remote+"/"+n)
        shell("am","broadcast","-a","android.intent.action.MEDIA_SCANNER_SCAN_FILE","-d","file://"+remote+"/"+n)
    (args.evidence/"fixture.json").write_text(json.dumps({"a":A,"b":B,"folder":folder},indent=2))
try:
    assert not records(A) and not records(B),"This test requires fresh isolated empty fixtures"
    open_project(A);picker_document("B22-1.jpg");shot("01-picker-outstanding-A")
    before=observed_activities("01-activities-before")
    assert any("documentsui" in x.casefold() for x in before),"Expected live Android document picker not observed"
    # Match production notification launch flags. The OS may cancel the outstanding result rather
    # than delivering it after B; record which actually happened instead of inventing an ordering.
    output=shell("am","start","-W","-n",P+"/.MainActivity","-f","0x24000000","-a","photorender.OPEN","--es","scan_dir",base+"/"+B)
    (args.evidence/"02-project-open-intent.txt").write_text(output)
    time.sleep(.5);after=observed_activities("02-activities-after");shot("02-after-project-open-intent")
    outstanding=picker_optional("B22-1.jpg","B22-1")
    if outstanding is not None:
        choose(outstanding);a_bytes,a_hash=assert_single(A);assert not records(B)
        ordering="System picker remained visible after attempted project-open intent; actual selection imported only to A. Exact onNewIntent delivery ordering not inferred."
        shot("03-original-result-routed-A")
    else:
        find(project(B)["name"])
        # If Android left a picker activity in a different task, explicitly report rather than
        # claiming the result was canceled. Either way no source selection has been made.
        time.sleep(.6); assert not records(A) and not records(B)
        final=observed_activities("03-activities-no-result")
        picker_retained=any("Hist #" in x and "documentsui" in x.casefold() for x in final)
        ordering=("Project B opened; Android retained a document-picker activity in history, no selection/result imported" if picker_retained else "Android removed the outstanding document picker when opening project B; no result/photos imported")
        shot("03-no-import-after-project-open")
        open_project(A);choose(picker_document("B22-1.jpg"));a_bytes,a_hash=assert_single(A);assert not records(B)
        shot("04-normal-A")
    open_project(B); choose(picker_document("B22-2.jpg"));b_bytes,b_hash=assert_single(B)
    assert a_hash!=b_hash,(a_hash,b_hash)
    for _ in range(5):
        if records(A)==a_bytes and records(B)==b_bytes:break
        time.sleep(.25)
    else:raise AssertionError("Cross-project source bytes changed")
    shot("05-normal-B")
    report={"attemptedIntentFlags":"CLEAR_TOP|SINGLE_TOP","observedOrdering":ordering,"originalAPhotos":1,"laterBPhotos":1,"distinctActualImportHashes":True,"AImportHash":a_hash,"BImportHash":b_hash,"noCrossProjectMutation":True,"note":"Host route test covers a successful result delivered after changed navigation; actual Android behavior is reported as observed, not simulated."}
    (args.evidence/"verified.json").write_text(json.dumps(report,indent=2));print(json.dumps(report,indent=2))
except Exception:
    try:shot("failure")
    except Exception:pass
    raise
