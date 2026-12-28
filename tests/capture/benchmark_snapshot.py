#!/usr/bin/env python3
"""Metadata traversal analogue on the host. Measures the old two-pass vs one-pass work,
not Android latency. Creates only temporary generated sidecars and JPEG stand-ins."""
import argparse
import json
import random
import tempfile
import time
from pathlib import Path

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--counts',nargs='+',type=int,default=[500,1500,3000])
a=p.parse_args()
rng=random.Random(12)
meta={'width':1280,'height':960,'intrinsics':[880,880,639.5,479.5],
      'pose':[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
      'sessionId':'synthetic-host-benchmark','points':[[rng.random(),rng.random(),rng.random(),rng.random()] for _ in range(256)]}
data=json.dumps(meta,separators=(',',':'))
results=[]
with tempfile.TemporaryDirectory(prefix='photorender-capture-bench-') as tmp:
    root=Path(tmp)
    for n in a.counts:
        d=root/str(n);d.mkdir()
        for i in range(n):
            (d/f'{i:05d}.json').write_text(data)
            (d/f'{i:05d}.jpg').write_bytes(b'') # no image decode in metadata inventory
        def traversal():
            total=0
            for f in d.iterdir():
                if f.suffix=='.json' and f.with_suffix('.jpg').is_file():
                    m=json.loads(f.read_text());total+=int(m['width']>=32 and m['height']>=32)
            return total
        t=time.perf_counter();assert traversal()==n and traversal()==n;old=time.perf_counter()-t
        t=time.perf_counter();assert traversal()==n;new=time.perf_counter()-t
        results.append({'frames':n,'sidecarBytes':len(data),'oldTwoPassSeconds':round(old,3),
                        'newOnePassSeconds':round(new,3), 'metadataReadsBefore':n*2,'metadataReadsAfter':n})
print(json.dumps({'measurement':'Razer host analogue; Python JSON parser, warm cache; not Android runtime benchmark','results':results},indent=2))
