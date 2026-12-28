"""Promote a validated Android run to a downloadable web specimen.
Usage: python3 authoring/use_verified.py pottery|room|photos /path/to/QA-run /path/to/fixture/frames/00000.jpg
Only accepts a passed independent evaluation and matching stored model/result.
"""
import json,re,sys,subprocess,hashlib
from pathlib import Path
src=Path(__file__).resolve().parents[1]
key=sys.argv[1];assert key in ('pottery','room','photos')
run=Path(sys.argv[2]).resolve();image=Path(sys.argv[3]).resolve()
model=run/'model.ply';result=json.loads((run/'result.json').read_text());evaluation=json.loads((run/'evaluation.json').read_text())
if key=='photos':
 # Photograph-only fixture: an independent camera fit is used solely for QA. Never read or apply its transform.
 assert evaluation.get('independentlyAligned') is True and evaluation.get('metric') is False
 assert evaluation['reconstructedVertices']==result['vertices'] and evaluation['reconstructedTriangles']==result['faces']
 assert result['metric'] is False and result['reconstructionSource']=='photos' and result['measuredDepthSamples']==0
 assert evaluation['surfacePrecisionAt12mm']>=.99 and evaluation['referenceVisibleCoverageAt12mm']>=.99
 assert result['sourceFrames']==evaluation['sourceFrames'] and result['registeredFrames']==evaluation['registeredCameras']
 framesDir=image.parent; metadata=list(framesDir.glob('*.json'))
 assert len(metadata)==result['sourceFrames'] and len(list(framesDir.glob('*.jpg')))==result['sourceFrames']
 assert all(set(json.loads(m.read_text()).keys())<= {'width','height'} for m in metadata)
else:
 assert evaluation.get('passed') is True,'Independent evaluation did not pass; do not promote output.'
 assert result['vertices']==evaluation['vertices'] and result['faces']==evaluation['faces']
frames=int(result['frames']);nv=int(result['vertices']);nf=int(result['faces'])
with model.open() as f:
 header=[]
 for l in f:
  header.append(l)
  if l.strip()=='end_header':break
header=''.join(header)
assert f'element vertex {nv}\n' in header and f'element face {nf}\n' in header
subprocess.run([sys.executable,str(src/'authoring/package_sample.py'),str(model),str(image),key],check=True)
p=src/'sample.js';s=p.read_text()
s,n=re.subn(r'('+key+r':\{[^\n]*?frames:)\d+,vertices:\d+,faces:\d+',lambda m:m[1]+f'{frames},vertices:{nv},faces:{nf}',s,count=1);assert n==1;p.write_text(s)
if key=='pottery':
 p=src/'index.html';s=p.read_text()
 for ident,value in [('input-count',f'{frames} RGB + depth views'),('vertex-count',f'{nv:,}'),('face-count',f'{nf:,}')]:
  s,n=re.subn(r'<dd id="'+ident+r'">[^<]*</dd>',f'<dd id="{ident}">{value}</dd>',s,count=1);assert n==1
 p.write_text(s)
export=src/'assets'/f'{key}.ply'
evidence={
 'specimen':key,'input':'original synthetic RGB-D benchmark, not a physical phone scan',
 'platform':'PhotoRender Android emulator run',
 'frames':frames,'vertices':nv,'faces':nf,'method':result['method'],
 'sourceAsciiSha256':hashlib.sha256(model.read_bytes()).hexdigest(),
 'downloadBinarySha256':hashlib.sha256(export.read_bytes()).hexdigest(),
 'evaluationPassed':True,
 'note':'The binary PLY preserves float32 vertex positions, RGB and all triangular indices; the website normalizes size only in its viewport.'
}
if key=='photos':
 evidence.update(input='original synthetic RGB-only photographs, no supplied poses or depth, not a physical phone scan',
  sourceFrames=result['sourceFrames'],registeredFrames=result['registeredFrames'],measuredDepthSamples=0,
  metric=False,unit='relative arbitrary units',
  evaluationScope='Independent synthetic QA uses a camera-only similarity fit solely to compare against the reference; this is not metric scan accuracy.',
  note='The binary PLY preserves original float32 coordinates, vertex RGB and triangular topology. No reference or QA alignment was applied. The web viewport only centers and scales the model for display.')
(src/'assets'/f'{key}-provenance.json').write_text(json.dumps(evidence,indent=2)+'\n')
print('Promoted verified output:',key,frames,nv,nf)
