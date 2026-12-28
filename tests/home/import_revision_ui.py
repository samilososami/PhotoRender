#!/usr/bin/env python3
"""B17 isolated actual cold import checkpoint and Android SAF regression.
Seed stale checkpoint states precisely; real picker imports and duplicates follow.
Never accesses a physical device or clears app data. Seeded saved models are QA fixtures.
"""

import argparse, io, json, os, re, shutil, subprocess as sp, tarfile, time, uuid, xml.etree.ElementTree as ET, hashlib
from pathlib import Path

P = "com.samilososami.photorender"
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--serial", default="emulator-5560")
p.add_argument("--evidence", type=Path, required=True)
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



def seed(kind, records=None, checkpoint=None, status="complete", stage="Prior reconstruction ready"):
    ident = str(uuid.uuid4())
    path = "files/scans/" + ident
    meta = {
        "name": "QA import " + kind + " " + ident[:8],
        "mode": "object", "created": int(time.time() * 1000),
        "status": status, "stage": stage, "quality": "balanced", "synthetic": True,
    }
    if checkpoint is not None:
        meta.update(importBaseline=len(checkpoint), importBaselineRevision=revision(checkpoint),
                    importProcess="qa-dead-import-" + ident)
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w") as archive:
        def add(name, data):
            info = tarfile.TarInfo(name); info.size = len(data)
            archive.addfile(info, io.BytesIO(data))
        add("project.json", json.dumps(meta).encode()); add("model.ply", PLY); add("result.json", RESULT)
        for name, data in (records or {}).items(): add("frames/" + name, data)
    runas("mkdir", "-p", path + "/frames")
    call("exec-in", "run-as", P, "tar", "-x", "-f", "-", "-C", path, stdin=buf.getvalue())
    return path


def records_for(path):
    names = runas("ls", "-1", path + "/frames").decode().splitlines()
    return {n: raw(path, "frames/" + n) for n in names if re.fullmatch(r"\d+\.(jpg|json)", n)}


def assert_model(path):
    assert raw(path, "model.ply") == PLY and raw(path, "result.json") == RESULT


def assert_done(path, expected_status, expected_stage, feedback, retained):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        j = project(path)
        if "importProcess" not in j and feedback in j.get("importFeedback", ""):
            break
        time.sleep(0.25)
    assert "importProcess" not in j and "importBaseline" not in j and "importBaselineRevision" not in j, j
    assert j["status"] == expected_status and j["stage"] == expected_stage and feedback in j["importFeedback"], j
    for _ in range(5):
        data = records_for(path)
        if all(data.get(k) == v for k,v in retained.items()): break
        time.sleep(0.25)
    assert all(data.get(k) == v for k,v in retained.items()), "Original source bytes changed"
    assert_model(path)
    return data


def picker_optional(*terms):
    values = {s.casefold() for s in terms}
    for node in tree().iter("node"):
        for attr in ("content-desc", "text"):
            label=(node.get(attr) or "").casefold()
            if label in values or any(t.endswith(".jpg") and label.startswith(t+",") for t in values):
                return node
    return None


def select_document(name):
    tap("Import photos")
    time.sleep(0.5)
    # The system may reopen at the last folder. Select only our own fixture documents.
    specific = picker_optional(name, name[:-4])
    if specific is None:
        folder_node = picker_optional(folder)
        if folder_node is None:
            tap("Show roots", "Open navigation drawer", scroll=False)
            tap("Downloads", scroll=False)
            folder_node = picker_optional(folder)
        if folder_node is None:
            tap("Show roots", "Open navigation drawer", scroll=False)
            model = shell("getprop", "ro.product.model")
            tap(model, "Internal storage", scroll=False)
            tap("Download", "Downloads", scroll=False)
            folder_node = picker_optional(folder)
        assert folder_node is not None, "Refusing to select an unrelated document"
        tap_node(folder_node)
        specific = picker_optional(name, name[:-4])
    assert specific is not None, "Fixture photo not found"
    tap_node(specific)
    time.sleep(0.35)
    confirm = picker_optional("Open", "Select", "Done")
    if confirm is not None: tap_node(confirm)


# Seed zero and new-commit stale checkpoints using actual fixture JPEG bytes and import-like metadata.
original = {}
for i in range(2):
    source=fixture_frames[i]
    j=json.loads(source.read_text())
    stem=f"{i:05d}"
    original[stem+".jpg"]=source.with_suffix(".jpg").read_bytes()
    original[stem+".json"]=json.dumps({"width":j["width"],"height":j["height"],"source":"import"}).encode()
zero_records={k:v for k,v in original.items() if k.startswith("00000")}
if args.resume:
    existing=json.loads((args.evidence/"fixture.json").read_text())
    paths=existing["paths"]
    Z,C,S=paths["coldZero"],paths["coldAdded"],paths["initial"]
    folder=existing["folder"]
else:
    Z=seed("cold-zero", zero_records, ["00000.json"], stage="Cold untouched prior stage")
    C=seed("cold-added", original, ["00000.json"], stage="Cold old model stage")
    S=seed("real-initial", status="complete")
    paths={"coldZero":Z,"coldAdded":C,"initial":S}
    folder="PhotoRenderImportB17_"+uuid.uuid4().hex[:8]
    remote="/sdcard/Download/"+folder
    shell("mkdir", "-p", remote)
    for i in range(2):
        name=f"B17-{i+1}.jpg"
        call("push", fixture_frames[i].with_suffix(".jpg"), remote+"/"+name)
        shell("am","broadcast","-a","android.intent.action.MEDIA_SCANNER_SCAN_FILE","-d","file://"+remote+"/"+name)
    (args.evidence/"fixture.json").write_text(json.dumps({"paths":paths,"folder":folder},indent=2))
try:
    if not args.resume: shell("am", "force-stop", P)
    home()
    data=assert_done(Z,"complete","Cold untouched prior stage","Import interrupted. 0 photos imported.",zero_records); assert data==zero_records
    data=assert_done(C,"draft","Source photos changed. Previous model retained.","Import interrupted. 1 photo imported.",original); assert data==original
    open_project(Z); find("Model ready"); find("Import interrupted. 0 photos imported.",contains=True); shot("01-cold-zero-model-ready")
    open_project(C); find("Open previous model"); find("Import interrupted. 1 photo imported.",contains=True); shot("02-cold-changed-previous-model")
    # First actual SAF import produces an Android-encoded working copy and exact importHash.
    open_project(S); select_document("B17-1.jpg")
    first=assert_done(S,"draft","Source photos changed. Previous model retained.","1 photo imported.",{}); assert len(first)==2
    assert any(json.loads(v).get("importHash") for k,v in first.items() if k.endswith(".json"))
    shot("03-real-first-commit")
    # Clone only this test's committed pair; seed genuine previous geometry and statuses explicitly.
    R=seed("duplicate-ready",first,status="complete",stage="Prior complete stage retained")
    E=seed("duplicate-error",first,status="error",stage="Prior reconstruction error preserved")
    paths.update(duplicateReady=R,duplicateError=E)
    (args.evidence/"fixture.json").write_text(json.dumps({"paths":paths,"folder":folder},indent=2))
    open_project(R); select_document("B17-1.jpg")
    data=assert_done(R,"complete","Prior complete stage retained","0 photos imported. 1 duplicate ignored.",first); assert data==first
    find("Model ready"); find("0 photos imported. 1 duplicate ignored."); shot("04-real-duplicate-model-ready")
    open_project(E); select_document("B17-1.jpg")
    data=assert_done(E,"error","Prior reconstruction error preserved","0 photos imported. 1 duplicate ignored.",first); assert data==first
    find("Needs attention"); find("0 photos imported. 1 duplicate ignored."); find("Prior reconstruction error preserved"); shot("05-real-duplicate-error-stage")
    open_project(R); select_document("B17-2.jpg")
    data=assert_done(R,"draft","Source photos changed. Previous model retained.","1 photo imported.",first); assert len(data)==4
    find("Open previous model"); find("1 photo imported."); shot("06-real-new-commit-previous-model")
    report={"coldZeroPreservesCompleteAndStage":True,"coldNewCommitDraft":True,"realDuplicateOnlyPreservesCompleteAndStage":True,"realDuplicateOnlyPreservesErrorAndStage":True,"realNewPhotoDraft":True,"originalSourceAndModelBytesExact":True,"coldMethod":"Seeded durable stale checkpoint followed by actual force-stop/cold launch","SAF":"Actual ACTION_OPEN_DOCUMENT picker routes selected own test JPEGs"}
    (args.evidence/"verified.json").write_text(json.dumps(report,indent=2)); print(json.dumps(report,indent=2))
except Exception:
    try: shot("failure")
    except Exception: pass
    raise
