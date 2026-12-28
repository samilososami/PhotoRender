#!/usr/bin/env python3
"""Create a large, explicitly synthetic repeated-frame draft for capture-loading QA.
No device access; no rendering or physical-camera accuracy claims."""
import argparse
import hashlib
from pathlib import Path
import json
import shutil
import uuid
from PIL import Image

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('destination',type=Path)
p.add_argument('--count',type=int,default=2000)
a=p.parse_args()
assert a.count>=3
ident=str(uuid.uuid5(uuid.NAMESPACE_URL,f'photorender.capture.snapshot.synthetic.qa/{a.count}'))
a.destination.mkdir(parents=True,exist_ok=False)
project=a.destination/ident;frames=project/'frames'
frames.mkdir(parents=True,exist_ok=False)
source=Path(__file__).resolve().parents[1]/'qa/pottery/frames/00000.jpg'
with Image.open(source) as im:
    im.resize((80,60)).resize((640,480),Image.Resampling.NEAREST).convert('RGB').save(frames/'00001.jpg',quality=48)
meta={'width':640,'height':480,'source':'synthetic-qa','displayRotationDegrees':0,
      'fixtureProvenance':'Repeated synthetic pottery view for loading test only; never reconstruct this project.',
      'fixturePadding':'x'*20000}
data=json.dumps(meta,separators=(',',':'))
for index in range(1,a.count+1):
    stem=f'{index:05d}'
    (frames/(stem+'.json')).write_text(data)
    if index>1:shutil.copyfile(frames/'00001.jpg',frames/(stem+'.jpg'))
(project/'project.json').write_text(json.dumps({'name':f'QA SYNTHETIC snapshot {a.count}',
    'mode':'object','created':1798426000000,'quality':'balanced','status':'draft',
    'stage':'Synthetic repeated-frame loading fixture. Do not reconstruct.'}))
(a.destination/'snapshot.json').write_text(json.dumps({'id':ident,'count':a.count,'sidecarBytes':len(data),
   'source':'synthetic repeated frames for snapshot loading only',
   'jpegBytes':(frames/'00001.jpg').stat().st_size,
   'jpegSha256':hashlib.sha256((frames/'00001.jpg').read_bytes()).hexdigest(),
   'sidecarSha256':hashlib.sha256((frames/'00001.json').read_bytes()).hexdigest()},indent=2))
print((a.destination/'snapshot.json').read_text())
