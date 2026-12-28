#!/usr/bin/env python3
"""Build original synthetic QA project snapshots for admission UI tests; no device access."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import uuid

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('destination', type=Path)
parser.add_argument('--pottery', type=Path, default=Path(__file__).resolve().parents[1]/'qa/pottery/frames')
a=parser.parse_args()
a.destination.mkdir(parents=True,exist_ok=True)
manifest={}
variants=[
    ('rgb2',2,'same-rgb',True),
    ('split2',2,'split-rgbd',False),
    ('photos2',2,'photos',False),
    ('photos3',3,'photos',True),
]
for label,n,mode,eligible in variants:
    ident=str(uuid.uuid5(uuid.NAMESPACE_URL,'photorender.synthetic.capture-admission.b12/'+label))
    project=a.destination/ident
    frames=project/'frames'
    frames.mkdir(parents=True,exist_ok=False)
    initial=[]
    for i in range(n):
        src=f'{i:05d}'
        dst=f'{i+1:05d}'
        jpeg=a.pottery/(src+'.jpg')
        meta=json.loads((a.pottery/(src+'.json')).read_text())
        shutil.copyfile(jpeg,frames/(dst+'.jpg'))
        out={'width':meta['width'],'height':meta['height'],'displayRotationDegrees':0,
             'fixtureProvenance':'synthetic pottery rasterizer; QA admission only, not a live AR scan'}
        if mode!='photos':
            out.update(intrinsics=meta['intrinsics'],pose=list(meta['pose']),sessionId='synthetic-pass-a')
        if mode=='split-rgbd':
            # Real synthetic ray-traced depth arrays. Second frame is expressed in a translated
            # local origin, rather than pretending its unrelated pass shares the first coordinates.
            if i==1:
                out['sessionId']='synthetic-pass-b'
                out['pose'][12]+=3.0
                out['pose'][14]-=1.5
            out.update(depthWidth=meta['depthWidth'],depthHeight=meta['depthHeight'],depthIntrinsics=meta['depthIntrinsics'],
                       depthFile=dst+'.depth',confidenceFile=dst+'.conf',depthSource='synthetic-fixture')
            for ext in ('depth','conf'):
                shutil.copyfile(a.pottery/meta[('depthFile' if ext=='depth' else 'confidenceFile')],frames/(dst+'.'+ext))
        (frames/(dst+'.json')).write_text(json.dumps(out))
        initial.append({'frame':dst,'sha256':hashlib.sha256(jpeg.read_bytes()).hexdigest()})
    record={'name':'QA SYNTHETIC gate '+label,'mode':'object','created':1798416000000,
            'quality':'balanced','status':'draft','stage':'Synthetic QA fixture. Admission check only; not a live or reconstructed object.',
            'fixtureProvenance':'Original procedural pottery RGB-D fixture, never a hardware scan.'}
    (project/'project.json').write_text(json.dumps(record))
    manifest[label]={'id':ident,'synthetic':True,'initialViews':n,'eligible':eligible,'mode':mode,'initialJpegs':initial}
(a.destination/'manifest.json').write_text(json.dumps(manifest,indent=2))
print(json.dumps({k:{'id':v['id'],'eligible':v['eligible'],'views':v['initialViews']} for k,v in manifest.items()},indent=2))
