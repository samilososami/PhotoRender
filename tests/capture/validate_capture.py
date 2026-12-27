#!/usr/bin/env python3
'''Validate actual JPEGs and sidecars copied from a test device. Requires numpy, Pillow. No device writes.'''
import argparse
import json
from pathlib import Path
import numpy as np
from PIL import Image

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('frames', type=Path)
parser.add_argument('--expect', choices=['photo','tracked'], required=True)
parser.add_argument('--minimum', type=int, default=1)
args = parser.parse_args()
rows = []
for meta in sorted(args.frames.glob('[0-9]*.json')):
    m = json.loads(meta.read_text())
    rgb = meta.with_suffix('.jpg')
    with Image.open(rgb) as im:
        im.load()
        assert im.format == 'JPEG', rgb
        assert im.size == (m['width'], m['height']), (rgb, im.size, m)
        preview = np.asarray(im.convert('RGB').resize((80,60)), dtype=np.float32)
    assert np.std(preview) > 4.0, f'Blank view: {rgb.name}'
    row = {'frame':meta.stem, 'size':[m['width'],m['height']], 'jpegBytes':rgb.stat().st_size, 'pixelStd':float(np.std(preview))}
    if args.expect == 'photo':
        assert 'pose' not in m and 'depthFile' not in m, meta
    else:
        mat = np.asarray(m['pose']).reshape(4,4,order='F')
        r = mat[:3,:3]
        assert np.isfinite(mat).all() and np.allclose(mat[3], [0,0,0,1], atol=1e-4)
        assert np.allclose(r.T@r, np.eye(3), atol=1e-3) and np.linalg.det(r) > .999
        assert m['sessionId']
        k=np.asarray(m['intrinsics']); assert k.shape==(4,) and np.isfinite(k).all() and min(k[:2])>0
        row.update(sessionId=m['sessionId'], translation=mat[:3,3].tolist(), points=len(m.get('points',[])))
        if 'depthFile' in m:
            dw,dh=m['depthWidth'],m['depthHeight']; z=np.fromfile(args.frames / m['depthFile'],dtype='<u2')
            assert z.size==dw*dh and np.count_nonzero(z)>0
            sx,sy=dw/m['width'],dh/m['height']; expected=[k[0]*sx,k[1]*sy,(k[2]+.5)*sx-.5,(k[3]+.5)*sy-.5]
            assert np.allclose(m['depthIntrinsics'],expected,atol=.001)
            row.update(depthSource=m['depthSource'], depthResolution=[dw,dh], validDepth=int(np.count_nonzero(z)), medianMm=float(np.median(z[z!=0])))
            if 'confidenceFile' in m:
                c=np.fromfile(args.frames/m['confidenceFile'],dtype=np.uint8)
                assert c.size==z.size and m['depthSource']=='arcore-raw'
            else: assert m['depthSource']=='arcore-automatic'
    rows.append(row)
assert len(rows)>=args.minimum,f'Only {len(rows)} recorded views'
if args.expect=='tracked' and len(rows)>1:
    assert len({r['sessionId'] for r in rows})==1,'Tracking epoch mismatch'
    positions=np.array([r['translation'] for r in rows]); assert np.max(np.linalg.norm(positions[1:]-positions[:-1],axis=1))>.01,'No movement recorded'
print(json.dumps({'mode':args.expect,'frames':rows},indent=2))
