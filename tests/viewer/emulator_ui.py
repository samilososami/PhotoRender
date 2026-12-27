"""Non-destructive viewport QA. Start on an open model in a *dedicated Android emulator*.
Writes screenshots to an ignored local path, not into the app. No physical devices supported.
Usage: python3 tests/viewer/emulator_ui.py --serial emulator-5560 --out tests/qa/viewer-ui
"""
import argparse, io, json, os, pathlib, re, subprocess, time, xml.etree.ElementTree as ET
from PIL import Image, ImageChops, ImageStat

ap=argparse.ArgumentParser(description=__doc__);ap.add_argument("--serial",required=True);ap.add_argument("--out",required=True)
args=ap.parse_args(); serial=args.serial;out=pathlib.Path(args.out);pkg="com.samilososami.photorender"
if not re.fullmatch(r"emulator-\d+",serial): raise SystemExit("Pass an explicit emulator serial; physical devices are not allowed.")
def adb(*parts): return subprocess.check_output(["adb","-s",serial,*map(str,parts)],timeout=30)
if adb("shell","getprop","ro.kernel.qemu").strip()!=b"1": raise SystemExit("Not a verified emulator.")
out.mkdir(parents=True,exist_ok=True)
def nodes():
    raw=adb("exec-out","uiautomator","dump","/dev/tty")
    i=raw.find(b"<?xml"); j=raw.rfind(b"</hierarchy>")
    if i<0 or j<0: raise ValueError("No accessible hierarchy")
    return [n.attrib for n in ET.fromstring(raw[i:j+len(b"</hierarchy>")]).iter("node")]
def get(name,ns=None):
    if ns is None: ns=nodes()
    for n in ns:
        if n.get("content-desc","").casefold()==name.casefold() or n.get("text","").casefold()==name.casefold():return n
    raise AssertionError("Missing action: "+name)
def bounds(n):return tuple(map(int,re.findall(r"-?\d+",n["bounds"])))
def tap(name):
    x,y,r,b=bounds(get(name));adb("shell","input","tap",(x+r)//2,(y+b)//2);time.sleep(1.0)
def back():adb("shell","input","keyevent","KEYCODE_BACK");time.sleep(.4)
def capture(name):
    time.sleep(4);im=Image.open(io.BytesIO(adb("exec-out","screencap","-p"))).convert("RGB");im.save(out/(name+".png"));return im.crop(crop)
def delta(u,v):return round(sum(ImageStat.Stat(ImageChops.difference(u,v)).mean)/3,4)
ns=nodes();viewport=next((x for x in ns if x.get("package")==pkg and x.get("content-desc","").startswith("3D model viewport")),None)
if not viewport:raise SystemExit("Open a real reconstructed model in this emulator before running the test.")
x,y,r,b=bounds(viewport);w=r-x;h=b-y;crop=(x+int(w*.14),y+int(h*.17),r-int(w*.14),b-int(h*.18))
tap("Change view orientation");tap("Perspective · three-quarter")
tap("Change viewport background");tap("Carbon with grid");tap("Surface view");a=capture("01-surface")
tap("Points view");bim=capture("02-points")
tap("Wire view");c=capture("03-wire")
tap("Surface view");adb("shell","input","swipe",int(x+w*.4),int(y+h*.45),int(x+w*.73),int(y+h*.52),420)
orbit=capture("04-orbit");tap("Change view orientation");tap("Orthographic · top");top=capture("05-top")
tap("Change viewport background");tap("Chalk with grid");light=capture("06-chalk")
tap("Scan information");info=nodes();assert any("Bounds (X × Y × Z)" in n.get("text","") for n in info)
tap("Close");tap("Export model");formats=nodes();get("GLB",formats);get("PLY",formats);capture("07-export-sheet")
tap("Cancel export")
tap("Change viewport background");tap("Carbon with grid");tap("Change view orientation");tap("Perspective · three-quarter")
results={key:delta(a,im) for key,im in [("points",bim),("wire",c),("orbit",orbit),("top",top),("chalk",light)]}
results["wire_vs_points"]=delta(bim,c);results["emulator"]=serial;print(json.dumps(results,indent=2));(out/"viewer-ui.json").write_text(json.dumps(results,indent=2))
if any(v<=.1 for k,v in results.items() if k!="emulator"):raise AssertionError("At least one viewport action caused no meaningful pixel difference.")
