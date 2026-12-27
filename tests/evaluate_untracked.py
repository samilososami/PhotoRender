#!/usr/bin/env python3
"""Evaluate relative SfM without pretending it recovered metres.
Fit one proper similarity to training camera centres only; evaluate poses excluded
from that fit. No alignment to the reference mesh and no geometry-only ICP.
"""

import argparse, json
from pathlib import Path
import numpy as np
from evaluate import mesh


def sim3(src, dst):
    if len(src) < 3:
        raise ValueError(
            "Need at least three reference camera centres for a similarity fit"
        )
    sx, sy = src.mean(axis=0), dst.mean(axis=0)
    x, y = src - sx, dst - sy
    u, d, v = np.linalg.svd(y.T @ x / len(src))
    if d[0] < 1e-12 or d[1] / d[0] < 1e-4:
        raise ValueError(
            "Training camera centres are effectively collinear; rotation is underdetermined"
        )
    flip = np.eye(3)
    flip[-1, -1] = np.sign(np.linalg.det(u @ v))
    rot = u @ flip @ v
    scale = np.sum(d * np.diag(flip)) / np.mean((x * x).sum(axis=1))
    if scale <= 0:
        raise ValueError("Invalid similarity scale")
    return scale, rot, sy - scale * (rot @ sx)


def summary(values):
    return dict(
        median=float(np.median(values)),
        p90=float(np.quantile(values, 0.9)),
        maximum=float(np.max(values)),
        rmse=float(np.sqrt(np.mean(np.square(values)))),
    )


def save_eval(p, xyz, rgb, faces):
    p.parent.mkdir(parents=True, exist_ok=True)
    with p.open("w") as f:
        f.write(
            f"ply\nformat ascii 1.0\ncomment EVALUATION ONLY: arbitrary PhotoRender scale aligned to known external cameras, not device metric output\nelement vertex {len(xyz)}\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nelement face {len(faces)}\nproperty list uchar int vertex_indices\nend_header\n"
        )
        np.savetxt(
            f, np.column_stack([xyz, rgb.astype(int)]), fmt="%.8f %.8f %.8f %d %d %d"
        )
        np.savetxt(f, np.column_stack([np.full(len(faces), 3), faces]), fmt="%d")


def report(result, reference):
    if result.get("metric") is not False:
        raise ValueError("This comparator accepts only arbitrary-scale outputs")
    rec = sorted(result.get("recoveredCameras", []), key=lambda c: c["frame"])
    pairs = []
    for c in rec:
        grade = reference / "frames" / Path(c["frame"]).with_suffix(".json").name
        if not grade.is_file():
            continue
        qr = json.loads(grade.read_text())
        a = np.array(c["pose"]).reshape(4, 4).T
        b = np.array(qr["pose"]).reshape(4, 4).T
        if not (
            np.allclose(a[3], [0, 0, 0, 1])
            and np.allclose(b[3], [0, 0, 0, 1])
            and np.isclose(np.linalg.det(a[:3, :3]), 1.0, atol=0.001)
            and np.isclose(np.linalg.det(b[:3, :3]), 1.0, atol=0.001)
        ):
            raise ValueError("Non-rigid camera pose")
        pairs.append((c["frame"], a, b))
    n = len(pairs)
    res = dict(
        sourceFrames=result.get("sourceFrames"),
        registeredCameras=len(rec),
        matchedExternalCameras=n,
        metric=False,
        scope="Images may participate in SfM; held-out camera centres and orientations never participate in the QA similarity fit. Translation errors are in external reference coordinates only.",
    )
    if n < 5:
        return {
            **res,
            "independentlyAligned": False,
            "reason": "Fewer than five matching camera poses; insufficient support for separate fit and evaluation.",
        }, None
    # Fit on alternating angular/temporal positions, reserve the other positions even for small trajectories.
    idx = np.arange(n)
    train = idx % 2 == 0
    test = ~train
    ar = np.array([p[1] for p in pairs])
    br = np.array([p[2] for p in pairs])
    ap, bp = ar[:, :3, 3], br[:, :3, 3]
    try:
        s, R, t = sim3(ap[train], bp[train])
    except ValueError as exc:
        return {**res, "independentlyAligned": False, "reason": str(exc)}, None
    pred = s * (ap @ R.T) + t
    te = np.linalg.norm(pred - bp, axis=1)
    delta = np.einsum(
        "nij,njk->nik", br[:, :3, :3].transpose(0, 2, 1), R @ ar[:, :3, :3]
    )
    ang = np.degrees(
        np.arccos(np.clip((np.trace(delta, axis1=1, axis2=2) - 1) / 2, -1, 1))
    )
    extent = float(np.max(np.linalg.norm(bp[:, None] - bp[None, :], axis=2)))
    res.update(
        independentlyAligned=True,
        fitCameraIds=[pairs[i][0] for i in idx[train]],
        evaluationCameraIds=[pairs[i][0] for i in idx[test]],
        referenceTrajectoryDiameterMetres=extent,
        fitTranslationResidualMetres=summary(te[train]),
        heldoutTranslationResidualMetres=summary(te[test]),
        heldoutRotationResidualDegrees=summary(ang[test]),
        heldoutTranslationRMSEfractionOfTrajectoryDiameter=float(
            np.sqrt(np.mean(te[test] ** 2)) / extent
        ),
        evaluationOnlyScale=float(s),
    )
    return res, (s, R, t)


if __name__ == "__main__":
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("model", type=Path)
    a.add_argument(
        "--reference",
        type=Path,
        required=True,
        help="Matching scene with known external camera-to-world poses, never supplied to untracked scan",
    )
    a.add_argument("--save", type=Path)
    a.add_argument(
        "--aligned-output",
        type=Path,
        help="Optional transformed, clearly labeled evaluation-only PLY for novel-view comparison; may not replace app output",
    )
    opt = a.parse_args()
    result = json.loads((opt.model.parent / "result.json").read_text())
    res, transform = report(result, opt.reference)
    if transform is not None and opt.aligned_output is not None:
        if opt.aligned_output.resolve() == opt.model.resolve():
            raise ValueError("Refusing to overwrite the original untracked app output")
        xyz, rgb, ff = mesh(opt.model)
        s, R, t = transform
        save_eval(opt.aligned_output, s * (xyz @ R.T) + t, rgb, ff)
    text = json.dumps(res, indent=2)
    print(text)
    if opt.save:
        opt.save.parent.mkdir(exist_ok=True, parents=True)
        opt.save.write_text(text + "\n")
