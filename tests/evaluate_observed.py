#!/usr/bin/env python3
"""Compare exported triangles to held-out physical depth observations, not a GT surface."""

from pathlib import Path
import numpy as np
from evaluate import mesh
from generate import D, jwrite
import json, tempfile, argparse, subprocess


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("model", type=Path)
    a.add_argument("--test", type=Path, default=D / "qa/tum-fr1-desk-heldout")
    a.add_argument("--save", type=Path)
    a.add_argument("--max-depth", type=float, default=5.0)
    o = a.parse_args()
    xyz, rgb, faces = mesh(o.model)
    errors = []
    valid0 = validBoth = match50 = match100 = 0
    per = []
    with tempfile.TemporaryDirectory() as work:
        w = Path(work)
        bin = w / "r"
        subprocess.run(
            ["g++", "-O2", "-std=c++17", str(D / "raster.cpp"), "-o", str(bin)],
            check=True,
        )
        mf = w / "geometry"
        tf = w / "tex"
        base = w / "out"
        tf.write_bytes(bytes([255, 255, 255]))
        v = np.zeros((len(xyz), 8), "f4")
        v[:, :3] = xyz
        v[:, 4] = 1
        with mf.open("wb") as f:
            np.array([len(xyz), len(faces)], "<i4").tofile(f)
            v.astype("<f4").tofile(f)
            faces.astype("<u4").tofile(f)
        for jf in sorted((o.test / "frames").glob("*.json")):
            m = json.loads(jf.read_text())
            W, H = m["depthWidth"], m["depthHeight"]
            K = m["depthIntrinsics"]
            p = np.array(m["pose"]).reshape(4, 4).T
            subprocess.run(
                [str(bin), str(mf), str(tf), str(base), str(W), str(H), "1", "1", "1"],
                input=" ".join(map(str, [*p.ravel(), *K])),
                check=True,
                text=True,
            )
            pred = np.fromfile(base.with_suffix(".depth"), "<u2").astype("i4")
            obs = np.fromfile(jf.parent / m["depthFile"], "<u2").astype("i4")
            gt = (obs >= 200) & (obs <= o.max_depth * 1000)
            both = gt & (pred > 0)
            e = abs(pred[both] - obs[both])
            valid0 += np.count_nonzero(gt)
            validBoth += np.count_nonzero(both)
            match50 += np.count_nonzero(e <= 50)
            match100 += np.count_nonzero(e <= 100)
            errors.append(e)
            per.append(
                dict(
                    frame=jf.stem,
                    referencePixels=int(gt.sum()),
                    overlapPixels=int(both.sum()),
                    medianPairedZDifferenceMM=float(np.median(e)) if len(e) else None,
                )
            )
    if not validBoth:
        raise ValueError("No overlapping nonzero model and observed pixels")
    e = np.concatenate(errors)
    r = dict(
        kind="Held-out observed depth comparison, not independent ground-truth surface accuracy.",
        faces=len(faces),
        vertices=len(xyz),
        heldoutViews=len(per),
        validSensorPixels=int(valid0),
        rangeMetres=[0.2, o.max_depth],
        projectedCoverage=float(validBoth / valid0),
        fractionOfValidSensorPixelsWithin50mm=float(match50 / valid0),
        fractionOfValidSensorPixelsWithin100mm=float(match100 / valid0),
        medianAbsoluteZDifferenceMMOnOverlap=float(np.median(e)),
        p90AbsoluteZDifferenceMMOnOverlap=float(np.quantile(e, 0.9)),
        perFrame=per,
    )
    print(json.dumps(r, indent=2))
    if o.save:
        jwrite(o.save, r)


if __name__ == "__main__":
    main()
