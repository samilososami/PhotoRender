#!/usr/bin/env python3
"""Compare the PRODUCT'S unchanged geometric/color passes against source-excluded RGB.
Uses synthetic pottery + optional real TUM fixture. Requires JDK17+, g++, numpy, Pillow.
Outputs bounded fixture artifacts in a caller-chosen directory (not the production APK).
"""
import argparse, hashlib, json, struct, subprocess, sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
PROJECT = HERE.parents[1]
sys.path.insert(0, str(HERE.parent))
from evaluate import mesh

def command(args, **kw):
    return subprocess.run([str(x) for x in args], check=True, **kw)

def build(work):
    src = PROJECT / "app/src/main/java/com/samilososami/photorender"
    command(["javac", "--release", "17", "-d", work, *[src / ("Recon"+n+".java") for n in ("Scene","Volume","Color")], HERE / "ColorFixture.java"])
    # Only replace the fixture renderer's RGB fragment. Keep its camera transforms,
    # visible-surface z buffer and perspective-correct interpolation exactly as supplied.
    raster = (HERE.parent/"raster.cpp").read_text()
    old = "rgb[q * 3 + ch] = min(255.f, tex[ti + ch] * lum);"
    if raster.count(old) != 1:
        raise RuntimeError("Independent rasterizer changed; review its RGB interpolation.")
    raster = raster.replace(old, "rgb[q*3+ch] = (uint8_t)roundf(max(0.f,min(255.f,ch==0?wa*A.nx+wb*B.nx+wc*C.nx:ch==1?wa*A.ny+wb*B.ny+wc*C.ny:wa*A.nz+wb*B.nz+wc*C.nz)));")
    (work/"color-raster.cpp").write_text(raster)
    command(["g++","-O2",work/"color-raster.cpp","-o",work/"color-raster"])
    (work/"white").write_bytes(b"\xff"*3)

def render_input(root, scene, work):
    frames = sorted((root/scene/"frames").glob("*.json"))
    package = work/(scene+".bin")
    with package.open("wb") as file:
        file.write(struct.pack(">i",len(frames)))
        for jf in frames:
            m=json.loads(jf.read_text()); W,H=m["width"],m["height"]
            w,h=256,round(256*H/W); fx,fy,cx,cy=m["intrinsics"]
            k=[fx*w/W,fy*h/H,(cx+.5)*w/W-.5,(cy+.5)*h/H-.5]
            p=np.array(Image.open(jf.with_suffix(".jpg")).convert("RGB").resize((w,h)),dtype="u4")
            rgb=p[:,:,0]<<16|p[:,:,1]<<8|p[:,:,2]
            z=np.fromfile(jf.parent/m["depthFile"],"<u2").reshape(m["depthHeight"],m["depthWidth"])
            z=np.asarray(Image.fromarray(z).resize((w,h),Image.Resampling.NEAREST))
            file.write(struct.pack(">ii20d",w,h,*k,*m["pose"]));rgb.astype(">u4").tofile(file);z.astype(">u2").tofile(file)
    prefix=work/(scene+"-hicolor")
    result=command(["java","-Xmx220m","-cp",work,"com.samilososami.photorender.ColorFixture",scene,prefix,"detail",package,root],capture_output=True,text=True)
    (work/(scene+"-java.log")).write_text(result.stdout)
    print(result.stdout.strip())
    return prefix

def evaluate_colors(root,scene,prefix,work):
    geom=[]; tags=("base","color")
    for tag in tags:
        x,rgb,f=mesh(Path(str(prefix)+"-"+tag+".ply"))
        geom.append(hashlib.sha256(x.tobytes()+f.tobytes()).hexdigest())
        v=np.zeros((len(x),8),dtype="f4");v[:,:3]=x;v[:,3:6]=rgb
        with (work/(scene+"-"+tag+".mesh")).open("wb") as o:
            np.array([len(v),len(f)],"<i4").tofile(o);v.tofile(o);f.astype("<u4").tofile(o)
    assert geom[0]==geom[1],"Vertex coordinates/triangles changed!"
    refs=sorted((root/(scene if scene=="pottery" else scene+"-heldout")/"frames").glob("*.json"))
    if scene=="pottery":refs=[j for j in refs if int(j.stem)%5==2]
    samples={x:[] for x in tags}
    for i,jp in enumerate(refs):
        j=json.loads(jp.read_text());w,h=j["width"],j["height"];pose=np.array(j["pose"]).reshape(4,4).T;k=j["intrinsics"]
        photo=np.array(Image.open(jp.with_suffix(".jpg")).convert("RGB")).astype("f4")
        dep=np.fromfile(jp.parent/j["depthFile"],"<u2").reshape(j["depthHeight"],j["depthWidth"])
        dep=np.array(Image.fromarray(dep).resize((w,h),Image.Resampling.NEAREST));imgs=[]
        for tag in tags:
            pre=work/(scene+"-"+tag+"-render")
            command([work/"color-raster",work/(scene+"-"+tag+".mesh"),work/"white",pre,w,h,1,1,1],text=True,input=" ".join(map(str,[*pose.ravel(),*k])))
            z=np.fromfile(pre.with_suffix(".depth"),"<u2").reshape(h,w).astype("f4")
            img=np.fromfile(pre.with_suffix(".rgb"),"u1").reshape(h,w,3)
            mask=(z>0)&(dep>0)&(np.abs(z-dep)<(8 if scene=="pottery" else 60))
            samples[tag].append(abs(img.astype("f4")-photo).mean(2)[mask])
            imgs.append(Image.fromarray(img))
        if i in (0,2):
            full=Image.new("RGB",(3*w,h+35),(18,20,20));pen=ImageDraw.Draw(full)
            for q,img in enumerate([Image.fromarray(photo.astype("u1"))]+imgs):
                full.paste(img,(q*w,35));pen.text((q*w+8,8),["HELDOUT RGB","FUSED BASELINE","GATED SOURCE RGB"][q],fill="white")
            full.save(work/(scene+"-color-compare-"+str(i)+".jpg"),quality=92)
    result={tag:{"mae":float(np.concatenate(e).mean()),"median":float(np.median(np.concatenate(e))),"viewCount":len(e)} for tag,e in samples.items()}
    result.update(geometryHash=geom[0],geometryUnchanged=(geom[0]==geom[1]))
    print(scene,json.dumps(result,indent=2))
    (work/(scene+"-color-report.json")).write_text(json.dumps(result,indent=2)+"\n")
    return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixtures",type=Path,default=HERE.parent/"qa")
    parser.add_argument("--out",type=Path,required=True)
    parser.add_argument("--tum",action="store_true",help="also test already prepared TUM RGB-D data")
    args=parser.parse_args();root=args.fixtures.resolve();work=args.out.resolve();work.mkdir(parents=True,exist_ok=True)
    build(work)
    for scene in ["pottery","tum-fr1-desk"] if args.tum else ["pottery"]:
        final=evaluate_colors(root,scene,render_input(root,scene,work),work)
        if scene=="pottery":
            assert final["color"]["mae"]<final["base"]["mae"]*.9,"No material external held-out improvement"
        else:
            assert final["color"]["mae"]<=final["base"]["mae"]*1.01,"Unexpected real-scene held-out color regression"

if __name__=="__main__":
    main()
