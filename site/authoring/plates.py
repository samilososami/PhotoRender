"""Generate aligned inspection illustrations from the Blender scene, not from PhotoRender output."""
import os, math
from pathlib import Path
import numpy as np
from PIL import Image,ImageDraw,ImageFilter
from scipy.spatial import Delaunay
from scipy.ndimage import binary_erosion, distance_transform_edt
from numba import njit
root=Path(os.environ.get("PR_ART_DIR","/tmp/photorender-art")); out=Path(__file__).resolve().parents[1]/'assets'
G=np.load(root/'geometry.npz');p=G['p'];quads=G['quads'];N=int(G['size']);f=np.concatenate([quads[:,[0,1,2]],quads[:,[0,2,3]]])
@njit
def raster(p,f,N):
 z=np.full((N,N),1e4)
 for face in f:
  a,b,c=p[face[0]],p[face[1]],p[face[2]];x0,y0=a[:2];x1,y1=b[:2];x2,y2=c[:2]
  den=(y1-y2)*(x0-x2)+(x2-x1)*(y0-y2)
  if abs(den)<1e-8:continue
  for y in range(max(0,int(np.floor(min(y0,y1,y2)))),min(N,int(np.ceil(max(y0,y1,y2)))+1)):
   for x in range(max(0,int(np.floor(min(x0,x1,x2)))),min(N,int(np.ceil(max(x0,x1,x2)))+1)):
    s=((y1-y2)*(x+.5-x2)+(x2-x1)*(y+.5-y2))/den;t=((y2-y0)*(x+.5-x2)+(x0-x2)*(y+.5-y2))/den
    if s>=0 and t>=0 and s+t<=1:
     v=s*a[2]+t*b[2]+(1-s-t)*c[2]
     if v<z[y,x]:z[y,x]=v
 return z
z=raster(p,f,N);valid=z<1e3
source=Image.open(root/'vessel.png').convert('RGBA')
source.save(out/'vessel-source.webp',quality=90,method=6,alpha_quality=100)
src=np.asarray(source)[:,:,:3].astype(float)/255
lum=src@np.array([.48,.38,.14])
rng=np.random.default_rng(479);ys,xs=np.where(valid)
P=Image.new('RGBA',(N,N));draw=ImageDraw.Draw(P)
# Vary dot density + size so both silhouettes and changing surface normals remain readable.
for i in rng.integers(0,len(xs),52000):
 x,y=xs[i],ys[i]; v=lum[y,x]; n=rng.uniform(-.14,.20); w=np.clip(v+n,0,1)
 if rng.random()>.43+w*.43:continue
 t=rng.random(); radius=(.44+w*.67+(t>.986)*.8)
 color=np.array([45,79,64])+w*np.array([182,190,115])
 draw.ellipse((x-radius,y-radius,x+radius,y+radius),fill=(*np.clip(color,0,255).astype(int),255))
P.save(out/'vessel-points.webp',quality=88,method=6,alpha_quality=100)
# Triangulate image-space samples of the visible, real 3D surface. Refuse triangles across holes and depth jumps.
M=Image.new('RGBA',(N,N));draw=ImageDraw.Draw(M);boundary=valid & ~binary_erosion(valid,iterations=2)
Y,X=np.where(boundary);sel=rng.choice(len(X),min(920,len(X)),replace=False)
seeds=list(zip(X[sel],Y[sel]))
for y in range(5,N,15):
 for x in range(5,N,15):
  u=int(x+rng.uniform(-5,5));v=int(y+rng.uniform(-5,5))
  if u<N and v<N and valid[v,u]:seeds.append((u,v))
v=np.unique(np.array(seeds),axis=0);tri=Delaunay(v)
for t in tri.simplices:
 pos=v[t];zc=z[pos[:,1],pos[:,0]];mid=np.mean(pos,axis=0).astype(int); x,y=mid
 checks=np.vstack([mid,((pos+np.roll(pos,1,axis=0))//2)])
 if np.any(~valid[checks[:,1],checks[:,0]]) or np.ptp(zc)>.46:continue
 vv=lum[y,x];l=int(np.clip(87*vv**1.25+rng.uniform(-9,6),0,100))
 fill=(16+l//2,21+l*2//3,16+l//3,255); edge=(88+l,105+l,68+l//2,255)
 pts=[tuple(vp) for vp in pos];draw.polygon(pts,fill=fill); draw.line(pts+[pts[0]],fill=edge,width=1)
M.save(out/'vessel-surface.webp',quality=90,method=6,alpha_quality=100)
# Fully accessible poster for non-script and social previews.
Q=Image.new('RGBA',(N,N),(19,24,22,255));Q.alpha_composite(source.crop((0,0,int(N*.48),N)),(0,0)); Q.alpha_composite(P.crop((int(N*.48),0,int(N*.63),N)),(int(N*.48),0));Q.alpha_composite(M.crop((int(N*.63),0,N,N)),(int(N*.63),0));Q.convert('RGB').resize((550,550)).save(root/'combined.jpg',quality=88)
print(*(f"{a.name}: {a.stat().st_size:,}" for a in out.glob('vessel-*.webp')),sep='\n')
