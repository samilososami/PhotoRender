#!/usr/bin/env python3
"""Verify all original source/model bytes and exact app project status in interrupted-capture QA."""
import argparse
import hashlib
import json
from pathlib import Path
from PIL import Image

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('fixture',type=Path)
p.add_argument('actual',type=Path)
p.add_argument('--case',choices=['noappend','append'],required=True)
p.add_argument('--phase',choices=['initial','opened','committed','recovered'],required=True)
a=p.parse_args()
m=json.loads((a.fixture/'manifest.json').read_text())
j=json.loads((a.actual/'project.json').read_text())
assert j['name']=='QA SYNTHETIC capture '+a.case and not j.get('reference',False)
for path,digest in m['originalHashes'].items():
    assert hashlib.sha256((a.actual/path).read_bytes()).hexdigest()==digest,f'Changed original file: {path}'
files={str(x.relative_to(a.actual)) for x in (a.actual/'frames').iterdir() if x.is_file()}
old={x for x in m['originalHashes'] if x.startswith('frames/')}
extra=files-old
added=a.case=='append' and a.phase in ('committed','recovered')
assert extra==({'frames/00040.jpg','frames/00040.json'} if added else set()),extra
if added:
    info=json.loads((a.actual/'frames/00040.json').read_text())
    assert info['source']=='camera-photo' and info['sensorTimestampNs']>0
    assert 'pose' not in info and 'depthFile' not in info
    with Image.open(a.actual/'frames/00040.jpg') as im:
        im.load()
        assert im.format=='JPEG' and im.size==(info['width'],info['height'])
checkpoint=['captureBaseline','captureBaselineRevision','captureProcess']
if a.phase in ('opened','committed'):
    assert all(k in j for k in checkpoint),j
    assert j['captureBaseline']==40
else:
    assert not any(k in j for k in checkpoint),j
expected='draft' if added else 'complete'
assert j['status']==expected,j
print(json.dumps({'case':a.case,'phase':a.phase,'status':j['status'],'sourceViews':41 if added else 40,
 'originalFilesVerified':len(m['originalHashes']),'modelSha256':m['originalHashes']['model.ply'],
 'resultSha256':m['originalHashes']['result.json'],'checkpointPresent':all(k in j for k in checkpoint),
 'cameraAppended':added,'result':'PASS'},indent=2))
