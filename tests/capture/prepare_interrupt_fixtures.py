#!/usr/bin/env python3
"""Make isolated, non-reference completed QA copies of an actual B14 synthetic reconstruction."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import uuid

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('destination',type=Path)
parser.add_argument('--scan',type=Path,default=Path(__file__).resolve().parents[1]/'qa/explicit-pottery')
parser.add_argument('--variant',default='explicit',choices=['explicit','historical'])
parser.add_argument('--model',type=Path,default=Path(__file__).resolve().parents[2]/'qa/b14-pottery')
a=parser.parse_args()
a.destination.mkdir(parents=True,exist_ok=False)
def hashfile(p):return hashlib.sha256(p.read_bytes()).hexdigest()
raw=json.loads((a.model/'result.json').read_text())
assert raw['sourceFrames']==40 and raw['registeredFrames']==40 and raw['vertices']==34242 and raw['faces']==67654
assert len(list((a.scan/'frames').glob('*.json')))==40
if a.variant=='explicit':
    for path in (a.scan/'frames').glob('*.json'):
        info=json.loads(path.read_text())
        assert info.get('sessionId')=='fixture-pottery' and info.get('depthSource')=='synthetic-reference',path
original={str(x.relative_to(a.scan)):hashfile(x) for x in sorted((a.scan/'frames').iterdir()) if x.is_file()}
for name in ['model.ply','result.json']:original[name]=hashfile(a.model/name)
provenance=('Explicit-session procedural pottery clone (session fixture-pottery, synthetic-reference depth); original image/depth/confidence and pose/intrinsic values match historical pottery, metadata adds only identity and provenance tags. ' if a.variant=='explicit' else 'Historical original procedural pottery source. ')
provenance+='Exact untouched actual Android B14 PLY/result from historical pottery; its prior reconstructionSource tracked:legacy is preserved, not reclassified or regenerated. QA-only completed model, not physical hardware or a reference-library example.'
manifest={'source':provenance,'variant':a.variant,'views':40,'originalHashes':original,'cases':{}}
for case in ('noappend','append'):
    ident=str(uuid.uuid5(uuid.NAMESPACE_URL,'photorender.capture.interrupt-recovery.b16/'+a.variant+'/'+case))
    out=a.destination/ident;out.mkdir()
    shutil.copytree(a.scan/'frames',out/'frames')
    for name in ('model.ply','result.json'):shutil.copyfile(a.model/name,out/name)
    record={'name':'QA SYNTHETIC capture '+case,'mode':'object','created':1798427800000,'status':'complete','quality':'balanced','synthetic':True,'reference':False,
        'stage':'Prior Android B14 synthetic pottery model; interrupted-capture QA only. Do not reconstruct.',
        'fixtureProvenance':manifest['source']}
    (out/'project.json').write_text(json.dumps(record))
    assert {name:hashfile(out/name) for name in original}==original
    manifest['cases'][case]={'id':ident,'initialStatus':'complete','sourceViews':40}
(a.destination/'manifest.json').write_text(json.dumps(manifest,indent=2))
print(json.dumps({'cases':manifest['cases'],'sourceFilesPerCase':len(original),'modelSha256':original['model.ply'],'resultSha256':original['result.json']},indent=2))
