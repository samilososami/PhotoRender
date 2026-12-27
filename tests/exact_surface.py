#!/usr/bin/env python3
"""Independent exact point-to-triangle distances for the sampled geometry audit."""

from pathlib import Path
import argparse, subprocess, tempfile, json
import numpy as np
from evaluate import mesh, observed, spatial, sample
from generate import D


def exact(bin, v, ff, q):
    data = b"".join(
        (
            np.asarray([len(v), len(ff), len(q)], "<u4").tobytes(),
            np.asarray(v, "<f4").tobytes(),
            np.asarray(ff, "<u4").tobytes(),
            np.asarray(q, "<f4").tobytes(),
        )
    )
    out = subprocess.run([str(bin)], input=data, capture_output=True, check=True)
    return np.frombuffer(out.stdout, dtype="<f8")


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("model", type=Path)
    a.add_argument("--scene", choices=["room", "pottery"], default="pottery")
    a.add_argument("--out", type=Path, default=D / "qa")
    a.add_argument("--save", type=Path)
    opt = a.parse_args()
    xyz, _, ff = mesh(opt.model)
    gt = np.load(opt.out / "truth" / opt.scene / "mesh.npz")
    points, _, _ = sample(xyz, ff, 100_000, np.random.default_rng(515))
    ref, _ = observed(opt.out / opt.scene)
    ref = ref[spatial(ref, 0.002 if opt.scene == "pottery" else 0.022)]
    tol = 0.008 if opt.scene == "pottery" else 0.055
    with tempfile.TemporaryDirectory() as work:
        bin = Path(work) / "nearest"
        subprocess.run(
            ["g++", "-std=c++17", "-O2", str(D / "nearest.cpp"), "-o", str(bin)],
            check=True,
        )
        tri = [[0, 0, 0], [1, 0, 0], [0, 1, 0]]
        probe = exact(
            bin,
            tri,
            [[0, 1, 2]],
            [[0.2, 0.3, 0.1], [0.3, 0.3, 0], [1, 1, 0], [-0.2, 0, 0]],
        )
        assert np.allclose(probe, [0.1, 0, np.sqrt(0.5), 0.2], atol=1e-6)
        forward = exact(bin, gt["xyz"], gt["faces"], np.concatenate([xyz, points]))
        reverse = exact(bin, xyz, ff, ref)

    def qs(x):
        return dict(
            median=float(np.median(x) * 1000),
            p90=float(np.quantile(x, 0.9) * 1000),
            p99=float(np.quantile(x, 0.99) * 1000),
        )

    r = dict(
        scope="True point-to-triangle distance at a finite set of query locations. No point-cloud approximation of the target surface, no registration. Synthetic data only.",
        outputVertexAndAreaWeightedQueries=len(forward),
        observedReferenceVoxels=len(reverse),
        toleranceMM=1000 * tol,
        surfaceToGroundTruthMM=qs(forward),
        visibleGroundTruthToSurfaceMM=qs(reverse),
        precisionAtTolerance=float(np.mean(forward <= tol)),
        visibleCoverageAtTolerance=float(np.mean(reverse <= tol)),
    )
    print(json.dumps(r, indent=2))
    if opt.save:
        opt.save.parent.mkdir(exist_ok=True, parents=True)
        opt.save.write_text(json.dumps(r, indent=2) + "\n")


if __name__ == "__main__":
    main()
