"""Lossless repack of the reconstructed ASCII PLY, plus a raster poster rendered from its actual faces.
Usage: python3 authoring/package_sample.py /path/to/engine/model.ply /path/to/frames/00000.jpg
"""
import sys,numpy as np
from pathlib import Path
from PIL import Image,ImageDraw
out=Path(__file__).resolve().parents[1]/'assets';F=Path(sys.argv[1]);stem=sys.argv[3] if len(sys.argv)>3 else 'pottery'
assert stem in ('pottery','room','photos')
with F.open() as f:
 h=[]
 for l in f:
  h.append(l.strip())
  if l.strip()=='end_header':break
 nv=int(next(l.split()[-1] for l in h if l.startswith('element vertex')));nf=int(next(l.split()[-1] for l in h if l.startswith('element face')))
 V=np.loadtxt((next(f) for i in range(nv)));T=np.loadtxt((next(f) for i in range(nf)),dtype=int)
if T.shape!=(nf,4) or np.any(T[:,0]!=3):raise ValueError("Non-triangle PLY not supported")
ix='ushort' if nv<=65535 else 'uint';vt=np.dtype([('pos','<f4',(3,)),('rgb','u1',(3,))]);ft=np.dtype([('count','u1'),('idx','<u2' if nv<=65535 else '<u4',(3,))]);verts=np.empty(nv,vt);verts['pos']=V[:,:3];verts['rgb']=V[:,3:6];faces=np.empty(nf,ft); faces['count']=3;faces['idx']=T[:,1:]
with (out/(stem+'.ply')).open('wb') as f:
 unit='comment unit relative\n' if stem=='photos' else ''
 f.write(f'ply\nformat binary_little_endian 1.0\ncomment PhotoRender reconstruction of synthetic {stem} inputs\n{unit}element vertex {nv}\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nelement face {nf}\nproperty list uchar {ix} vertex_indices\nend_header\n'.encode('ascii'));verts.tofile(f);faces.tofile(f)
v=verts['pos'].astype(float);v-=.5*(v.max(axis=0)+v.min(axis=0)); v*=1.8/np.max(np.ptp(v,axis=0));a=.35;b=.18
x,y,z=v.T;c,s=np.cos(a),np.sin(a);X=x*c+z*s;Z=z*c-x*s;Y=y*np.cos(b)-Z*np.sin(b);D=y*np.sin(b)+Z*np.cos(b)
W,H=790,590;X=W/2+X*H*.46;Y=H/2-Y*H*.46
r=Image.new('RGBA',(W,H));dr=ImageDraw.Draw(r);ts=faces['idx'];order=np.argsort(np.mean(D[ts],axis=1)); cols=verts['rgb'][ts].mean(axis=1).astype('u1')
for k in order:
 t=ts[k];pts=[(X[i],Y[i]) for i in t];dr.polygon(pts,fill=(*[int(c) for c in cols[k]],255))
r.save(out/(stem+'-poster.webp'),quality=89,method=6,alpha_quality=100)
Image.open(sys.argv[2]).convert('RGB').save(out/(stem+'-input.webp'),quality=91,method=6)
print(f'{nv:,} vertices / {nf:,} faces; exported {stem}.ply')
