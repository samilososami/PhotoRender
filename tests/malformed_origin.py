#!/usr/bin/env python3
"""Known synthetic cases where malformed session identifiers must never form a metric pass.
Separate new QA-only copies; no user scan or historical fixture is modified."""
from pathlib import Path
import json,shutil
root=Path(__file__).parent/'qa'
source=root/'pottery'
for label,value in [('false',False),('null',None),('number',123)]:
    dst=root/('malformed-origin-'+label)
    if dst.exists(): raise SystemExit(f'Refusing to overwrite {dst}')
    frames=dst/'frames';frames.mkdir(parents=True)
    records=sorted((source/'frames').glob('*.json'))[:6]
    for p in records:
        j=json.loads(p.read_text());j['sessionId']=value;j['depthSource']='synthetic-reference'
        (frames/p.name).write_text(json.dumps(j,indent=2)+'\n')
        for ext in ('.jpg','.depth','.conf'):
            f=p.with_suffix(ext)
            if f.is_file():shutil.copy2(f,frames/f.name)
    j=json.loads((source/'project.json').read_text())
    j['name']='Synthetic malformed origin control '+label
    j['reconstructionSource']='tracked:'+('123' if label=='number' else label)
    (dst/'project.json').write_text(json.dumps(j,indent=2)+'\n')
    print(dst)
