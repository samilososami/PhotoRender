#!/usr/bin/env python3
"""Positive and negative controls for the evaluator. These are ORACLES, not app outputs."""

import argparse, json
from pathlib import Path
import numpy as np
from scipy.spatial import cKDTree
from evaluate import observed, evalit


def write(p, xyz, rgb, faces):
    with p.open("w") as f:
        f.write(
            f"ply\nformat ascii 1.0\ncomment EVALUATOR ORACLE - not PhotoRender reconstruction\nelement vertex {len(xyz)}\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nelement face {len(faces)}\nproperty list uchar int vertex_indices\nend_header\n"
        )
        np.savetxt(f, np.column_stack([xyz, rgb]), fmt="%.7f %.7f %.7f %d %d %d")
        np.savetxt(f, np.column_stack([np.full(len(faces), 3), faces]), fmt="%d")


if __name__ == "__main__":
    a = argparse.ArgumentParser()
    a.add_argument("--out", type=Path, default=Path(__file__).parent / "qa")
    args = a.parse_args()
    out = args.out
    ref, c = observed(out / "pottery")
    truth = np.load(out / "truth/pottery/mesh.npz")
    xyz, ff = truth["xyz"], truth["faces"]
    rgb = c[cKDTree(ref).query(xyz)[1]]
    # Remove tiny/degenerate pole triangles from analytical lathe before structure control.
    p = out / "oracle-controls"
    p.mkdir(exist_ok=True)
    res = p / "result.json"
    res.write_text(
        json.dumps(
            {
                "metric": True,
                "vertices": len(xyz),
                "faces": len(ff),
                "method": "EVALUATOR ORACLE, NOT APP OUTPUT",
            }
        )
    )
    args = argparse.Namespace(
        out=out,
        scene="pottery",
        untracked=False,
        result=res,
        model=p / "known-correct.ply",
    )
    write(args.model, xyz, rgb, ff)
    good = evalit(args)
    print("good:", good["checks"], flush=True)
    assert all(good["checks"].values())
    args.model = p / "wrong-units.ply"
    write(args.model, xyz * 1000, rgb, ff)
    bad = evalit(args)
    print("wrong units:", bad["checks"], flush=True)
    assert (
        not bad["checks"]["worldFrameAndUnitPrecision"]
        and not bad["checks"]["observedCoverage"]
    )
    (p / "control-results.json").write_text(
        json.dumps({"positive": good, "negative": bad}, indent=2)
    )
