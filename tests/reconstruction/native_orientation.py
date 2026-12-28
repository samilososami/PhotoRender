#!/usr/bin/env python3
"""Native camera display-rotation regression independent of production Java.

Generate two paired synthetic RGB-only captures with byte-identical sideways JPEGs.
The control lacks rotation metadata. The candidate carries the native camera source
and clockwise display rotation. No pose/depth/intrinsics are supplied to SfM.
Compare real Android model/result pairs after reconstructing both.
"""
import argparse
import json
from pathlib import Path
import shutil
import sys

from PIL import Image

HERE = Path(__file__).resolve().parent


def generate(source, out):
    names = ['native-rotation-control', 'native-rotation-90']
    dirs = [out / name for name in names]
    if any(d.exists() for d in dirs):
        raise SystemExit('Refusing to overwrite an existing fixture')
    photos = sorted((source / 'frames').glob('*.jpg'))
    if len(photos) < 3:
        raise SystemExit('Generate the synthetic painted vase fixture first')
    for d, name in zip(dirs, names):
        (d / 'frames').mkdir(parents=True)
        (d / 'project.json').write_text(json.dumps(dict(
            name=name, mode='object', quality='balanced', created=1704067200000,
            status='draft', synthetic=True, reconstructionSource='photos'), indent=2)+'\n')
    for f in photos:
        paths = [d / 'frames' / f.name for d in dirs]
        with Image.open(f) as im:
            # Raw sensor raster is CCW relative to its display: Android's 90
            # clockwise display rotation restores the original upright image.
            raw = im.convert('RGB').transpose(Image.Transpose.ROTATE_90)
            raw.save(paths[0], quality=94, subsampling=0)
            meta = dict(width=raw.width, height=raw.height, source='camera-photo')
        shutil.copyfile(paths[0], paths[1])
        for path, rotated in zip(paths, [False, True]):
            data = dict(meta)
            if rotated:
                data['displayRotationDegrees'] = 90
            path.with_suffix('.json').write_text(json.dumps(data)+'\n')
    print(f'{len(photos)} byte-identical raw JPEG pairs generated at {dirs[0]} and {dirs[1]}')


def compare(control, candidate):
    import numpy as np
    from scipy.spatial import cKDTree
    sys.path.insert(0, str(HERE.parent))
    from evaluate import mesh

    c, a = [json.loads((d / 'result.json').read_text()) for d in (control, candidate)]
    # Independently express the downwards raster rotation as an active
    # right-handed 3D rotation about seed-world Z.
    q = np.array([[0, 1, 0], [-1, 0, 0], [0, 0, 1.]])
    get = lambda r: {v['frame']: v for v in r['recoveredCameras']}
    cc, aa = get(c), get(a)
    assert set(cc) == set(aa), 'registration survivor sets changed'
    camera_error = 0.
    for name in cc:
        v, w = cc[name], aa[name]
        assert v['intrinsics'] == w['intrinsics'], 'intrinsics changed'
        p0, p1 = [np.array(x['pose']).reshape(4,4,order='F') for x in (v,w)]
        camera_error = max(camera_error, float(np.max(np.abs(q@p0[:3] - p1[:3]))))
    assert camera_error < 1e-10, f'camera basis mismatch {camera_error}'
    assert not c['metric'] and not a['metric']
    # Coordinates are deliberately relative, not metric. Compare both surfaces
    # using the known rotation without fitting, translating or normalizing.
    x, _, cf = mesh(control / 'model.ply')
    y, _, af = mesh(candidate / 'model.ply')
    x = x@q.T
    ve = max(c['voxelSize'], a['voxelSize'])
    r, s = cKDTree(y).query(x)[0]/ve, cKDTree(x).query(y)[0]/ve
    report = dict(cameras=len(cc), cameraMaxAbsError=camera_error,
                  controlVertices=len(x), candidateVertices=len(y),
                  controlFaces=len(cf), candidateFaces=len(af),
                  controlVoxelSize=c['voxelSize'], candidateVoxelSize=a['voxelSize'],
                  controlToCandidateP95Voxels=float(np.quantile(r,.95)),
                  candidateToControlP95Voxels=float(np.quantile(s,.95)),
                  controlToCandidateWithin2Voxels=float((r<=2).mean()),
                  candidateToControlWithin2Voxels=float((s<=2).mean()),
                  verifiedStereoCounts=[c['verifiedStereoSamples'],a['verifiedStereoSamples']],
                  verifiedNeuralCounts=[c['verifiedNeuralSamples'],a['verifiedNeuralSamples']])
    print(json.dumps(report,indent=2))
    # Axis-aligned fusion quantization can differ after a signed axis permutation;
    # reject substantial geometry loss rather than assuming byte-identical meshes.
    assert report['controlToCandidateWithin2Voxels'] >= .95
    assert report['candidateToControlWithin2Voxels'] >= .95


if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__)
    sp = p.add_subparsers(dest='command',required=True)
    g = sp.add_parser('generate')
    g.add_argument('--source',type=Path,default=HERE.parent/'qa'/'painted-vase-photos')
    g.add_argument('--out',type=Path,default=HERE.parent/'qa')
    c = sp.add_parser('compare')
    c.add_argument('control',type=Path)
    c.add_argument('candidate',type=Path)
    a = p.parse_args()
    generate(a.source,a.out) if a.command=='generate' else compare(a.control,a.candidate)
