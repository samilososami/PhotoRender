"""Audit files exported through Android's Storage Access Framework.
Usage: python3 tests/viewer/verify_saf.py SOURCE.ply ORIGINAL_COPY.ply TRIM.ply TRIM.glb
The fixture audit expects the demonstrated Y lower 25%, all other bounds full.
Verifies complete topology/color/coordinate equivalence, not just file existence.
"""
import argparse,collections,hashlib,json,pathlib,struct
import numpy as np
ap=argparse.ArgumentParser(description=__doc__)
for name in ("source","original_copy","trim_ply","trim_glb"):
    ap.add_argument(name,type=pathlib.Path)
args=ap.parse_args()
def ply(path):
    with path.open() as stream:
        counts={}
        for line in stream:
            if line.startswith("element "):
                _,kind,n=line.split();counts[kind]=int(n)
            if line.strip()=="end_header":break
        n=counts["vertex"];f=counts["face"]
        rows=[stream.readline().split() for _ in range(n)]
        pos=np.asarray([v[:3] for v in rows],np.float32)
        rgb=np.asarray([v[3:6] for v in rows],np.uint8)
        rows=[stream.readline().split() for _ in range(f)]
        assert all(len(v)==4 and v[0]=="3" for v in rows)
        idx=np.asarray([v[1:] for v in rows],np.uint32)
        assert np.all(idx<n) and not stream.read().strip()
    return pos,rgb,idx
original_bytes=args.source.read_bytes()
assert original_bytes==args.original_copy.read_bytes(),"uncropped SAF PLY copy differs"
orig_xyz,orig_col,orig_tri=ply(args.source);xyz,col,tri=ply(args.trim_ply)
limit=float(orig_xyz[:,1].min())+(float(orig_xyz[:,1].max())-float(orig_xyz[:,1].min()))*.25
def signatures(x,c):return [tuple(x[i])+tuple(c[i]) for i in range(len(x))]
sigs=signatures(orig_xyz,orig_col); trimmed=signatures(xyz,col)
expected=collections.Counter(tuple(sigs[i] for i in face) for face in orig_tri if all(float(orig_xyz[i,1])>=limit for i in face))
observed=collections.Counter(tuple(trimmed[i] for i in face) for face in tri)
assert observed==expected and 0<len(tri)<len(orig_tri),"trim differs from exact whole-triangle 25% Y selection"
blob=args.trim_glb.read_bytes()
magic,version,size=struct.unpack_from("<III",blob)
assert (magic,version,size)==(0x46546c67,2,len(blob))
jn,jt=struct.unpack_from("<II",blob,12);assert jt==0x4e4f534a
j=json.loads(blob[20:20+jn]);bn,bt=struct.unpack_from("<II",blob,20+jn);raw=blob[28+jn:]
assert bt==0x004e4942 and bn==len(raw)==j["buffers"][0]["byteLength"]
views=j["bufferViews"];a=j["accessors"]
assert a[0]["count"]==len(xyz) and a[1]["count"]==len(xyz) and a[2]["count"]==3*len(tri)
gx=np.frombuffer(raw,dtype="<f4",count=len(xyz)*3,offset=views[0]["byteOffset"]).reshape(-1,3)
gc=np.frombuffer(raw,dtype="<u2",count=len(xyz)*4,offset=views[1]["byteOffset"]).reshape(-1,4)
gt=np.frombuffer(raw,dtype="<u4",count=len(tri)*3,offset=views[2]["byteOffset"]).reshape(-1,3)
lin=col.astype(np.float64)/255
expect=np.rint(np.where(lin<=.04045,lin/12.92,((lin+.055)/1.055)**2.4)*65535).astype("uint16")
assert np.array_equal(gx,xyz) and np.array_equal(gt,tri) and np.array_equal(gc[:,:3],expect) and np.all(gc[:,3]==65535)
print(json.dumps({"original_vertices":len(orig_xyz),"original_triangles":len(orig_tri),"trimmed_vertices":len(xyz),"trimmed_triangles":len(tri),"source_sha256":hashlib.sha256(original_bytes).hexdigest(),"exact_25_percent_height_trim":True,"uncropped_saf_ply_byte_identical":True,"glb_ply_exact_equivalent":True},indent=2))
