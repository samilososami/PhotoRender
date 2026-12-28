#!/usr/bin/env python3
"""A deliberately non-repetitive original painted vase for RGB-only SfM.
No camera pose, focal length, depth, landmarks or truth mesh in the RGB-only package.
Existing fixtures are never overwritten.
"""
import argparse, json, shutil, subprocess, sys, tempfile
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw
HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE.parent))
from generate import pot, look, norm

def write(path,data): path.write_text(json.dumps(data,indent=2)+"\n")

def painted():
    # The source surface is the existing hollow vase profile, deformed slightly to make
    # the silhouette less rotationally ambiguous. Original paint is non-periodic and fixed
    # on the surface; no fiducials, screen-overlay markers or per-camera image variations.
    verts,faces,_,ctr=pot()
    u,v=verts[:,6],verts[:,7];t=u*2*np.pi
    q=verts[:,:3]-ctr
    xscale=1+.09*np.cos(t+.55)+.05*np.sin(v*5.7+t*2.)
    zscale=1+.07*np.sin(t+v*3.1)
    q[:,0]=q[:,0]*xscale+.016*np.sin(v*4.5)*v
    q[:,2]=q[:,2]*zscale
    verts[:,:3]=q+ctr
    verts[:,3:6]=norm(verts[:,3:6]/np.column_stack([xscale,np.ones_like(v),zscale]))
    rng=np.random.default_rng(15267)
    W,H=2048,1024
    noise=np.array(Image.fromarray(rng.integers(0,255,(32,64),dtype=np.uint8)).resize((W,H),Image.Resampling.BICUBIC),dtype=np.float32)
    micro=rng.normal(0,3,(H,W)).astype(np.float32)
    base=np.array([207.,164.,108.],dtype=np.float32)[None,None,:]+((noise-128)*.19+micro)[:,:,None]
    im=Image.fromarray(np.uint8(np.clip(base,0,255))); d=ImageDraw.Draw(im)
    palette=[(24,49,58),(43,72,81),(31,31,34),(136,45,38),(236,224,180),(76,100,75),(177,73,42),(254,238,204)]
    # Broad brush islands, random angles and orientation. Coarse motifs give unique
    # matches across perspective changes, finer paint splatter adds depth-match texture.
    for j in range(220):
        x,y=rng.uniform([0,8],[W,H-8]);rx,ry=rng.uniform([15,10],[65,51]);angle=rng.uniform(0,2*np.pi)
        n=int(rng.integers(4,8));a=np.sort(rng.uniform(0,2*np.pi,n));rad=rng.uniform(.68,1.3,n)
        xx=np.cos(a)*rx*rad;yy=np.sin(a)*ry*rad
        xy=np.column_stack([np.cos(angle)*xx-np.sin(angle)*yy+x,np.sin(angle)*xx+np.cos(angle)*yy+y])
        col=palette[int(rng.integers(len(palette)))]
        for shift in (-W,0,W):d.polygon([tuple(p+[shift,0]) for p in xy],fill=col)
    for j in range(1750):
        x,y=rng.uniform([0,0],[W,H]);r=rng.uniform(3,14);angle=rng.uniform(0,np.pi)
        col=palette[int(rng.integers(len(palette)))]
        for shift in (-W,0,W):
            d.line([(x+shift-r*np.cos(angle),y-r*np.sin(angle)),(x+shift+r*np.cos(angle),y+r*np.sin(angle))],fill=col,width=int(rng.integers(3,10)))
    return verts,faces,np.asarray(im),ctr

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out",type=Path,default=HERE.parent/"qa")
    a=parser.parse_args();out=a.out.resolve();cal=out/"painted-vase";rgb=out/"painted-vase-photos";truth=out/"truth"/"painted-vase"
    for p in (cal,rgb,truth):
        if p.exists(): raise SystemExit(f"Refusing to overwrite {p}")
    for p in (cal/"frames",rgb/"frames",truth):p.mkdir(parents=True)
    verts,faces,tex,ctr=painted();np.savez_compressed(truth/"mesh.npz",xyz=verts[:,:3].astype("f4"),faces=faces.astype("i4"))
    Image.fromarray(tex).save(truth/"texture.jpg",quality=94)
    W,H=640,480;F=555.;K=[F,F,(W-1)/2,(H-1)/2];count=0;depthCounts=[]
    with tempfile.TemporaryDirectory() as temp:
        t=Path(temp);exe=t/"raster";mf=t/"mesh";tf=t/"texture";base=t/"frame"
        subprocess.run(["g++","-O2","-std=c++17",str(HERE.parent/"raster.cpp"),"-o",str(exe)],check=True)
        with mf.open("wb") as file:
            np.array([len(verts),len(faces)],"<i4").tofile(file);verts.astype("<f4").tofile(file);faces.astype("<u4").tofile(file)
        tex.tofile(tf)
        for ring,N in enumerate([20,16]):
            for k in range(N):
                angle=2*np.pi*(k/N)+ring*.12;radius=.52+.018*np.cos(angle*2+.37)
                eye=ctr+[radius*np.sin(angle),.22+.16*ring+.018*np.sin(3*angle),radius*np.cos(angle)]
                pose=look(eye,ctr+[0,.17,0]);stem=f"{count:05d}";dst=cal/"frames"/stem
                kd=[F/2,F/2,(K[2]+.5)/2-.5,(K[3]+.5)/2-.5]
                meta=dict(width=W,height=H,intrinsics=K,pose=pose.T.ravel().tolist(),sessionId="fixture-painted-vase",depthSource="synthetic-reference",depthWidth=W//2,depthHeight=H//2,
                          depthIntrinsics=kd,depthFile=stem+".depth",confidenceFile=stem+".conf")
                subprocess.run([str(exe),str(mf),str(tf),str(base),str(W),str(H),str(tex.shape[1]),str(tex.shape[0]),"0"],
                               input=" ".join(map(str,[*pose.ravel(),*K])),text=True,check=True)
                Image.frombytes("RGB",(W,H),base.with_suffix(".rgb").read_bytes()).save(dst.with_suffix(".jpg"),quality=94,subsampling=0)
                subprocess.run([str(exe),str(mf),str(tf),str(base),str(W//2),str(H//2),str(tex.shape[1]),str(tex.shape[0]),"0"],
                               input=" ".join(map(str,[*pose.ravel(),*kd])),text=True,check=True)
                z=np.fromfile(base.with_suffix(".depth"),"<u2").reshape(H//2,W//2)
                z.tofile(dst.with_suffix(".depth"));np.where(z>0,255,0).astype("u1").tofile(dst.with_suffix(".conf"));depthCounts.append(int((z>0).sum()))
                write(dst.with_suffix(".json"),meta)
                shutil.copyfile(dst.with_suffix(".jpg"),rgb/"frames"/(stem+".jpg"))
                write(rgb/"frames"/(stem+".json"),dict(width=W,height=H))
                count+=1
    for p,mode in ((cal,"auto"),(rgb,"photos")):
        write(p/"project.json",dict(name="Synthetic painted vase" if p==cal else "Synthetic painted vase / RGB only",mode="object",
                                    created=1704067200000,status="draft",quality="balanced",synthetic=True,reconstructionSource=mode))
    write(truth/"fixture.json",dict(kind="painted-vase",units="meters",width=W,height=H,frames=count,
                                  minimumValidDepthPixels=min(depthCounts),maximumValidDepthPixels=max(depthCounts),
                                  source="Original software-rendered unique, non-repeating paint on asymmetric hollow vase; two elevations, no hardware capture.",
                                  geometryExtentMetres=np.ptp(verts[:,:3],axis=0).tolist(),background="neutral studio void"))
    print(f"Generated {count} matched calibrated and RGB-only views, images copied byte-for-byte.",flush=True)
if __name__=="__main__":main()
