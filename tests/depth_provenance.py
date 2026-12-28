#!/usr/bin/env python3
"""Create local source-label provenance regression inputs from a calibrated synthetic fixture.
These are controlled data identical to the original, not measurements from an ARCore phone.
"""
from pathlib import Path
import json,shutil
root=Path(__file__).parent/'qa'; source=root/'pottery'
for suffix,label in [('raw','arcore-raw'),('smooth','arcore-automatic')]:
    out=root/('pottery-provenance-'+suffix)
    if out.exists(): raise SystemExit(f'Refusing to overwrite {out}')
    shutil.copytree(source,out)
    for p in (out/'frames').glob('*.json'):
        m=json.loads(p.read_text());m['depthSource']=label;p.write_text(json.dumps(m,indent=2)+'\n')
    p=out/'project.json'; m=json.loads(p.read_text());m['name']='Synthetic provenance control '+suffix;p.write_text(json.dumps(m,indent=2)+'\n')
    print(out)
