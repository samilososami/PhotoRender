#!/usr/bin/env python3
"""Compare novel-view silhouettes and z against independently rendered synthetic ground truth."""

import argparse, tempfile, subprocess, json, math
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw
from evaluate import mesh
from generate import D, look


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("model", type=Path)
    a.add_argument("--out", type=Path, default=D / "qa")
    a.add_argument("--save", type=Path)
    a.add_argument(
        "--overlay",
        type=Path,
        help="PNG showing known silhouette vs actual exported surface at view 0",
    )
    opt = a.parse_args()
    xyz, _, ff = mesh(opt.model)
    truth_mesh = np.load(opt.out / "truth/pottery/mesh.npz")
    ctr = np.array([0.12, 0.025, -0.28])
    W, H = 448, 336
    K = [392, 392, (W - 1) / 2, (H - 1) / 2]
    res = []
    with tempfile.TemporaryDirectory() as work:
        w = Path(work)
        tf = w / "texture"
        tf.write_bytes(bytes([255, 255, 255]))
        bin = w / "r"
        subprocess.run(
            ["g++", "-O2", "-std=c++17", str(D / "raster.cpp"), "-o", str(bin)],
            check=True,
        )
        for tag, V, F in [
            ("output", xyz, ff),
            ("truth", truth_mesh["xyz"], truth_mesh["faces"]),
        ]:
            v = np.zeros((len(V), 8), "f4")
            v[:, :3] = V
            v[:, 4] = 1
            with (w / tag).open("wb") as f:
                np.array([len(v), len(F)], "<i4").tofile(f)
                v.astype("<f4").tofile(f)
                F.astype("<u4").tofile(f)
        for i in range(12):
            ang = 2 * math.pi * (i + 0.37) / 12
            eye = ctr + [
                0.575 * math.sin(ang),
                0.305 + 0.027 * math.cos(3 * ang),
                0.575 * math.cos(ang),
            ]
            pose = look(eye, ctr + [0, 0.17, 0])
            args = " ".join(map(str, [*pose.ravel(), *K]))
            ds = []
            for tag in ["output", "truth"]:
                pre = w / "view"
                subprocess.run(
                    [
                        str(bin),
                        str(w / tag),
                        str(tf),
                        str(pre),
                        str(W),
                        str(H),
                        "1",
                        "1",
                        "1",
                    ],
                    check=True,
                    text=True,
                    input=args,
                )
                ds.append(np.fromfile(pre.with_suffix(".depth"), "<u2").astype("i4"))
            pred, truth = ds
            pm, gt = pred > 0, truth > 0
            both = pm & gt
            union = pm | gt
            err = abs(pred[both] - truth[both])
            if i == 0 and opt.overlay:
                colors = np.zeros((H * W, 3), dtype="u1")
                colors[:] = (20, 26, 24)
                colors[both] = (196, 209, 190)
                colors[pm & ~gt] = (255, 116, 95)
                colors[~pm & gt] = (110, 211, 240)
                overlay = Image.new("RGB", (W, H + 50), (20, 26, 24))
                overlay.paste(Image.fromarray(colors.reshape((H, W, 3))), (0, 0))
                pen = ImageDraw.Draw(overlay)
                pen.text(
                    (9, H + 4),
                    "SYNTHETIC / novel view   |   silhouette comparison",
                    fill=(235, 235, 222),
                )
                for x, col, label in [
                    (9, (196, 209, 190), "overlap"),
                    (120, (255, 116, 95), "excess geometry"),
                    (273, (110, 211, 240), "missed object"),
                ]:
                    pen.rectangle((x, H + 28, x + 7, H + 35), fill=col)
                    pen.text((x + 12, H + 24), label, fill=col)
                opt.overlay.parent.mkdir(exist_ok=True, parents=True)
                overlay.save(opt.overlay)
            res.append(
                dict(
                    view=i,
                    silhouetteIoU=float(both.sum() / max(1, union.sum())),
                    overdrawFractionOfObjectPixels=float(
                        (pm & ~gt).sum() / max(1, gt.sum())
                    ),
                    missedFractionOfObjectPixels=float(
                        (~pm & gt).sum() / max(1, gt.sum())
                    ),
                    medianDepthDifferenceMM=float(np.median(err)) if len(err) else None,
                    p90DepthDifferenceMM=float(np.quantile(err, 0.9))
                    if len(err)
                    else None,
                )
            )
    result = dict(
        description="12 novel optical views of the synthetic pottery. Known exterior counted as background only because the renderer defines it exactly. Not a real phone measurement.",
        meanSilhouetteIoU=float(np.mean([r["silhouetteIoU"] for r in res])),
        meanOverdrawFraction=float(
            np.mean([r["overdrawFractionOfObjectPixels"] for r in res])
        ),
        meanMissedFraction=float(
            np.mean([r["missedFractionOfObjectPixels"] for r in res])
        ),
        meanOfPerViewMediansMM=float(
            np.mean(
                [
                    r["medianDepthDifferenceMM"]
                    for r in res
                    if r["medianDepthDifferenceMM"] is not None
                ]
            )
        ),
        meanOfPerViewP90sMM=float(
            np.mean(
                [
                    r["p90DepthDifferenceMM"]
                    for r in res
                    if r["p90DepthDifferenceMM"] is not None
                ]
            )
        ),
        views=res,
    )
    print(json.dumps(result, indent=2))
    if opt.save:
        opt.save.parent.mkdir(exist_ok=True, parents=True)
        opt.save.write_text(json.dumps(result, indent=2) + "\n")


if __name__ == "__main__":
    main()
