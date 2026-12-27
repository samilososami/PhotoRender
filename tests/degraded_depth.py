#!/usr/bin/env python3
"""Deterministic sparse lower-res RGB-D stress fixture; not a model of any specific phone sensor."""

from pathlib import Path
import argparse, json, shutil
import numpy as np
from scipy.ndimage import binary_erosion, gaussian_filter
from generate import D, jwrite


def build(out, sparse=False):
    src = out / "pottery"
    dst = out / ("pottery-sparse8" if sparse else "pottery-degraded")
    fd = dst / "frames"
    fd.mkdir(exist_ok=True, parents=True)
    p = json.loads((src / "project.json").read_text())
    p["name"] = (
        "Synthetic / pottery ("
        + ("eight sparse views" if sparse else "degraded depth")
        + ")"
    )
    jwrite(dst / "project.json", p)
    cuts = []
    for i, jf in enumerate(sorted((src / "frames").glob("*.json"))):
        if sparse and i not in (0, 5, 10, 15, 22, 27, 32, 37):
            continue
        m = json.loads(jf.read_text())
        w, h = m["depthWidth"], m["depthHeight"]
        z = np.fromfile(jf.parent / m["depthFile"], "<u2").reshape((h, w))
        rng = np.random.default_rng(20261227 + i)
        z = z[1::2, 1::2].copy()
        h, w = z.shape
        valid = z > 0
        # The retained sample is exactly original (2x+1, 2y+1), not the mean of four samples.
        k = m["depthIntrinsics"]
        m["depthWidth"] = w
        m["depthHeight"] = h
        m["depthIntrinsics"] = [k[0] / 2, k[1] / 2, (k[2] - 1) / 2, (k[3] - 1) / 2]
        noise = gaussian_filter(rng.normal(size=z.shape), 2.4 if sparse else 3.7)
        hole = noise < np.quantile(noise[valid], 0.56 if sparse else 0.48)
        valid2 = (
            binary_erosion(valid, iterations=1)
            & (~hole)
            & (rng.random(z.shape) > (0.62 if sparse else 0.035))
        )
        mm = np.uint16(
            np.clip(
                2 * np.rint((z.astype(float) + rng.normal(0, 2, z.shape)) / 2), 0, 65535
            )
        )
        mm[~valid2] = 0
        cf = np.uint8(
            np.where(valid2, np.clip(203 + rng.normal(0, 22, z.shape), 0, 255), 0)
        )
        mm.astype("<u2").tofile(fd / m["depthFile"])
        cf.tofile(fd / m["confidenceFile"])
        jwrite(fd / jf.name, m)
        shutil.copyfile(jf.with_suffix(".jpg"), (fd / jf.name).with_suffix(".jpg"))
        cuts.append(float(valid2.sum() / valid.sum()))
    jwrite(
        dst / "degradation.json",
        dict(
            derivedFrom="pottery",
            viewpoints=len(cuts),
            width=w,
            height=h,
            perturbations="2 mm Gaussian noise, 2 mm quantization, irregular per-frame local dropouts, eroded silhouette, sparse random dropouts, variable valid confidence; pose unchanged",
            meanRetainedFractionAtReducedSize=float(np.mean(cuts)),
            scope="Synthetic stress test only; not a measured model of an ARCore device.",
        ),
    )


if __name__ == "__main__":
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("--out", type=Path, default=D / "qa")
    a.add_argument(
        "--sparse",
        action="store_true",
        help="Eight varied views, about 15% remaining foreground depth",
    )
    args = a.parse_args()
    build(args.out, args.sparse)
