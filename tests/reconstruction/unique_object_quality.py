#!/usr/bin/env python3
"""Evaluate relative painted-vase reconstruction against external camera and shape references.
Ground-truth poses are used only in QA, never by reconstruction. One camera-centre similarity
fit is estimated on alternating registered cameras (remaining cameras evaluate pose recovery).
The original exported model remains in its arbitrary units.
"""
from pathlib import Path
import argparse, json, sys
import numpy as np
from scipy.spatial import cKDTree
HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE.parent))
from evaluate import mesh, sample, observed, spatial
from evaluate_untracked import report

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model",type=Path)
    parser.add_argument("--fixtures",type=Path,default=HERE.parent/"qa")
    parser.add_argument("--save",type=Path)
    args=parser.parse_args();ref=args.fixtures/"painted-vase";truth=args.fixtures/"truth"/"painted-vase"/"mesh.npz"
    result=json.loads((args.model.parent/"result.json").read_text())
    res,transform=report(result,ref)
    res["measuredDepthSamples"]=result.get("measuredDepthSamples")
    if transform is not None:
        x,rgb,f=mesh(args.model);scale,R,t=transform;pred=scale*(x@R.T)+t
        rng=np.random.default_rng(945)
        pts,_,_=sample(pred,f,50_000,rng)
        gt=np.load(truth);shape,_,_=sample(gt["xyz"],gt["faces"],120_000,rng)
        surf=np.concatenate([pred,pts]);reference,_=observed(ref);reference=reference[spatial(reference,.003)]
        d=cKDTree(shape).query(surf,k=1)[0]*1000;rev=cKDTree(surf).query(reference,k=1)[0]*1000
        res.update(shapeScope="Evaluation-only camera Sim(3), distances to densely sampled surfaces (not metric scan accuracy).",
                   surfaceMedianMM=float(np.median(d)),surfaceP90MM=float(np.quantile(d,.9)),
                   surfacePrecisionAt12mm=float((d<12).mean()),referenceVisibleCoverageAt12mm=float((rev<12).mean()),
                   reconstructedVertices=len(x),reconstructedTriangles=len(f))
    print(json.dumps(res,indent=2))
    if args.save:
        if args.save.exists():raise SystemExit("Refusing to overwrite previous report")
        args.save.parent.mkdir(exist_ok=True,parents=True);args.save.write_text(json.dumps(res,indent=2)+"\n")
if __name__=="__main__":main()
