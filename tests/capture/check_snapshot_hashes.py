#!/usr/bin/env python3
"""Check all repeated source JPEG and JSON bytes by exact SHA-256, with no silent omissions."""
import argparse
import hashlib
import json
from pathlib import Path
import re

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('fixture',type=Path)
parser.add_argument('--device-hashes',type=Path,help='Hash listing generated only from dedicated QA emulator')
a=parser.parse_args()
manifest=json.loads((a.fixture/'snapshot.json').read_text())
n=int(manifest['count'])
expected={f'{i:05d}.{ext}':manifest[key] for i in range(1,n+1)
          for ext,key in (('jpg','jpegSha256'),('json','sidecarSha256'))}
assert re.fullmatch(r'[0-9a-f-]{36}',manifest['id'])
if a.device_hashes:
    actual={}
    for line in a.device_hashes.read_text().splitlines():
        # toybox sha256sum output is "digest  filename"; refuse malformed/duplicate rows.
        m=re.fullmatch(r'([0-9a-f]{64})\s+\*?([0-9]+\.(?:jpg|json))',line.strip())
        assert m,line
        assert m.group(2) not in actual,line
        actual[m.group(2)]=m.group(1)
else:
    dir=a.fixture/manifest['id']/'frames'
    actual={x.name:hashlib.sha256(x.read_bytes()).hexdigest() for x in dir.iterdir() if x.is_file()}
assert actual.keys()==expected.keys(),f'Frame names differ; missing={list(expected.keys()-actual.keys())[:5]} extra={list(actual.keys()-expected.keys())[:5]}'
assert actual==expected,'At least one original frame JPEG or metadata hash differs'
print(json.dumps({'projectId':manifest['id'],'committedViews':n,'filesVerified':len(actual),'scope':'dedicated emulator files' if a.device_hashes else 'prepared host files','result':'PASS'},indent=2))
