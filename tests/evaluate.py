#!/usr/bin/env python3
"""Evaluate an ASCII PLY independently against generated triangle surface and visible RGB-D.
No fitted transformations, recentering, or scale changes are allowed for metric scans.
Runtime dependencies: numpy, scipy, Pillow. Distances are in millimetres in reports.
"""

from pathlib import Path
import argparse, json, numpy as np
from PIL import Image
from scipy.spatial import cKDTree


def mesh(path):
    with open(path) as f:
        if f.readline().strip() != "ply" or f.readline().strip() != "format ascii 1.0":
            raise ValueError("Expected ASCII PLY 1.0")
        elem = ""
        props = []
        nv = nf = 0
        for line in f:
            a = line.split()
            if a[:1] == ["end_header"]:
                break
            if a[:1] == ["element"]:
                elem = a[1]
                if elem == "vertex":
                    nv = int(a[2])
                if elem == "face":
                    nf = int(a[2])
            if a[:1] == ["property"] and elem == "vertex":
                props.append(a[-1])
        if nv < 1:
            raise ValueError("No vertices")
        arr = np.array([list(map(float, f.readline().split())) for _ in range(nv)])
        ix = lambda ks: [props.index(k) for k in ks.split()]
        xyz = arr[:, ix("x y z")]
        rgb = arr[:, ix("red green blue")]
        ff = []
        for _ in range(nf):
            r = list(map(int, f.readline().split()))
            if len(r) != 4 or r[0] != 3:
                raise ValueError("Face not a triangle")
            ff.append(r[1:])
        if (
            not np.isfinite(xyz).all()
            or not np.isfinite(rgb).all()
            or np.any((rgb < 0) | (rgb > 255))
        ):
            raise ValueError("Invalid vertex/color")
        ff = np.array(ff, dtype=int).reshape(-1, 3)
        if ff.size and (ff.min() < 0 or ff.max() >= nv):
            raise ValueError("Invalid face index")
        return xyz, rgb, ff


def observed(scan):
    vs = []
    cs = []
    for jf in sorted((scan / "frames").glob("*.json")):
        m = json.loads(jf.read_text())
        w, h = m["depthWidth"], m["depthHeight"]
        dep = np.fromfile(jf.parent / m["depthFile"], "<u2").reshape((h, w))
        yy, xx = np.nonzero(dep)
        xx, yy = xx[::3], yy[::3]
        z = dep[yy, xx] * 0.001
        fx, fy, cx, cy = m["depthIntrinsics"]
        cam = np.column_stack([(xx - cx) * z / fx, -(yy - cy) * z / fy, -z])
        pose = np.array(m["pose"]).reshape(4, 4).T
        if not np.allclose(pose[3], [0, 0, 0, 1]) or not np.allclose(
            np.linalg.det(pose[:3, :3]), 1
        ):
            raise ValueError("Bad fixture camera matrix")
        vs.append(cam @ pose[:3, :3].T + pose[:3, 3])
        img = np.array(Image.open(jf.with_suffix(".jpg")))
        u = np.clip(
            np.rint((xx + 0.5) * m["width"] / w - 0.5).astype(int), 0, m["width"] - 1
        )
        v = np.clip(
            np.rint((yy + 0.5) * m["height"] / h - 0.5).astype(int), 0, m["height"] - 1
        )
        cs.append(img[v, u])
    return np.concatenate(vs), np.concatenate(cs)


def spatial(pts, voxel):
    return np.unique(np.floor(pts / voxel).astype("i4"), axis=0, return_index=True)[1]


def sample(xyz, ff, num, rng):
    tri = xyz[ff]
    weights = np.linalg.norm(
        np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0]), axis=1
    )
    if not len(weights) or not weights.sum():
        return xyz[:0], np.empty(0, dtype=int), np.empty((0, 3))
    ix = rng.choice(len(ff), num, p=weights / weights.sum())
    ab = rng.random((num, 2))
    ab[ab.sum(axis=1) > 1] = 1 - ab[ab.sum(axis=1) > 1]
    w = np.column_stack([1 - ab.sum(axis=1), ab])
    return np.einsum("ij,ijk->ik", w, tri[ix]), ix, w


def evalit(args):
    xyz, rgb, ff = mesh(args.model)
    rng = np.random.default_rng(515)
    m = {} if not args.result.is_file() else json.loads(args.result.read_text())
    report = dict(
        vertices=len(xyz),
        faces=len(ff),
        extentsXYZ=np.ptp(xyz, axis=0).round(5).tolist(),
        result=m,
        checks={},
    )
    check = report["checks"]
    check["verticesAndFaces"] = len(xyz) >= 40 and len(ff) > 0
    check["matchesResultCounts"] = m.get("vertices") == len(xyz) and m.get(
        "faces"
    ) == len(ff)
    check["metricFlagIsAppropriate"] = m.get("metric") == (not args.untracked)
    check["colorsVary"] = bool(np.max(np.ptp(rgb, axis=0)) > 18)
    if len(ff):
        tri = xyz[ff]
        area = np.linalg.norm(
            np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0]), axis=1
        )
        report["degenerateFraction"] = float(np.mean(area <= 1e-12))
        check["facesNotDegenerate"] = report["degenerateFraction"] < 0.01
    if args.untracked:
        return report
    obj = args.scene == "pottery"
    tol = 0.008 if obj else 0.055
    vox = 0.002 if obj else 0.022
    gt = np.load(args.out / "truth" / args.scene / "mesh.npz")
    actual, idx, weights = sample(xyz, ff, 100_000, rng)
    ground, _, _ = sample(gt["xyz"], gt["faces"], 500_000, rng)
    xyz2 = np.concatenate([xyz, actual])
    ref, c = observed(args.out / args.scene)
    sub = spatial(ref, vox)
    ref, c = ref[sub], c[sub]
    # Clip distances beyond the metric scope; a grossly mis-scaled negative control
    # should fail quickly rather than spending minutes proving it is kilometres away.
    cap = tol * 30

    def dist(a, b):
        return np.minimum(cKDTree(a).query(b, k=1, distance_upper_bound=cap)[0], cap)

    gd = dist(ground, xyz2)
    rd = dist(xyz2, ref)
    cd, ci = cKDTree(ref).query(xyz, k=1, distance_upper_bound=tol)
    mask = cd < tol
    color = (
        float(np.median(np.mean(abs(rgb[mask] - c[ci[mask]]), axis=1)))
        if mask.any()
        else None
    )

    def qs(d):
        return dict(
            median=float(np.median(d) * 1000),
            p90=float(np.quantile(d, 0.9) * 1000),
            p99=float(np.quantile(d, 0.99) * 1000),
        )

    report.update(
        distancePercentilesCappedAtMM=cap * 1000,
        toleranceMM=tol * 1000,
        surfaceToGroundTruthMM=qs(gd),
        visibleGroundTruthToSurfaceMM=qs(rd),
        precisionAtTolerance=float(np.mean(gd <= tol)),
        visibleCoverageAtTolerance=float(np.mean(rd <= tol)),
        medianRGBMeanAbsoluteError=color,
        unit="metres, original world coordinates; no registration",
        visibleReferenceVoxels=len(ref),
        referenceObservedExtents=np.ptp(ref, axis=0).round(5).tolist(),
        surfaceSampleCount=len(actual),
    )
    check["worldFrameAndUnitPrecision"] = report["precisionAtTolerance"] >= 0.90
    check["observedCoverage"] = report["visibleCoverageAtTolerance"] >= 0.70
    check["colorsMatchRGB"] = bool(color is not None and color <= 40)
    return report


if __name__ == "__main__":
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("model", type=Path)
    a.add_argument("--result", type=Path)
    a.add_argument("--scene", choices=["room", "pottery"], default="pottery")
    a.add_argument("--out", type=Path, default=Path(__file__).parent / "qa")
    a.add_argument("--untracked", action="store_true")
    a.add_argument("--save", type=Path)
    args = a.parse_args()
    args.result = args.result or args.model.parent / "result.json"
    report = evalit(args)
    report["passed"] = all(report["checks"].values())
    s = json.dumps(report, indent=2)
    print(s)
    if args.save:
        args.save.parent.mkdir(exist_ok=True, parents=True)
        args.save.write_text(s + "\n")
    raise SystemExit(0 if report["passed"] else 1)
