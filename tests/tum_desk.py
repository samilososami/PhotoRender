#!/usr/bin/env python3
"""Stream one licensed public TUM sequence; retain a small paired subset only. No human photos are published."""

from pathlib import Path
import numpy as np
from scipy.spatial.transform import Rotation, Slerp
from PIL import Image
import argparse, requests, tarfile, io, json, time
from generate import jwrite

URL = "https://webshare.cvg.cit.tum.de/g/rgbd/dataset/freiburg1/rgbd_dataset_freiburg1_desk.tgz"
SOURCE = "https://cvg.cit.tum.de/data/datasets/rgbd-dataset"


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("--out", type=Path, default=Path(__file__).parent / "qa")
    a.add_argument(
        "--archive", type=Path, help="Optional existing official .tgz, instead of HTTP"
    )
    x = a.parse_args()
    out = x.out.resolve()
    dest = out / "tum-fr1-desk"
    hold = out / "tum-fr1-desk-heldout"
    targets = 1305031453.6 + np.arange(36) * 0.48
    rgb = {}
    dep = {}
    gt = None
    start = time.time()
    # A gzip tar is not randomly seekable. No full-size dataset is stored or extracted.
    if x.archive:
        reader = x.archive.open("rb")
    else:
        response = requests.get(
            URL,
            stream=True,
            timeout=(12, 45),
            headers={
                "User-Agent": "PhotoRender reproducibility audit/1.0",
                "Accept-Encoding": "identity",
            },
        )
        response.raise_for_status()
        reader = response.raw
        if response.status_code != 200:
            raise RuntimeError(
                "Expected complete official archive, got " + str(response.status_code)
            )
    try:
        with tarfile.open(fileobj=reader, mode="r|gz", bufsize=65536) as tf:
            for item in tf:
                name = Path(item.name)
                if name.name == "groundtruth.txt":
                    gt = tf.extractfile(item).read()
                if (
                    not item.isfile()
                    or name.suffix != ".png"
                    or name.parent.name not in ["rgb", "depth"]
                ):
                    continue
                t = float(name.stem)
                if np.min(abs(t - targets)) > 0.052:
                    continue
                (rgb if name.parent.name == "rgb" else dep)[t] = tf.extractfile(
                    item
                ).read()
    finally:
        reader.close()
    if gt is None:
        raise ValueError("No motion-capture file")
    gt = np.loadtxt(io.BytesIO(gt))
    ts = gt[:, 0]
    slerp = Slerp(ts, Rotation.from_quat(gt[:, 4:8]))
    seq = []
    hseq = []
    validRecords = []
    camera_world = np.array(
        [[1.0, 0, 0], [0, 0, 1], [0, -1, 0]]
    )  # mocap +Z-up to +Y-up
    for i, tar in enumerate(targets):
        if not rgb or not dep:
            continue
        rt = min(rgb, key=lambda t: abs(t - tar))
        dt = min(dep, key=lambda t: abs(t - rt))
        if abs(rt - tar) > 0.04 or abs(rt - dt) > 0.024 or not ts[0] <= rt <= ts[-1]:
            continue
        left = ts.searchsorted(rt) - 1
        if left < 0 or left + 1 >= len(ts) or ts[left + 1] - ts[left] > 0.1:
            continue
        mat = np.eye(4)
        mat[:3, :3] = (
            camera_world @ slerp([rt]).as_matrix()[0] @ np.diag([1.0, -1.0, -1.0])
        )
        mat[:3, 3] = camera_world @ np.array(
            [np.interp(rt, ts, gt[:, k]) for k in [1, 2, 3]]
        )
        test = i % 4 == 2
        seq_ = hseq if test else seq
        folder = (hold if test else dest) / "frames"
        folder.mkdir(exist_ok=True, parents=True)
        pref = folder / f"{len(seq_):05d}"
        src = Image.open(io.BytesIO(rgb[rt])).convert("RGB")
        w, h = src.size
        src.save(pref.with_suffix(".jpg"), quality=94, subsampling=0)
        z = np.asarray(Image.open(io.BytesIO(dep[dt])), dtype=float)
        mm = np.uint16(np.rint(z / 5.0))
        mm.astype("<u2").tofile(pref.with_suffix(".depth"))
        K = [525.0, 525.0, 319.5, 239.5]
        meta = dict(
            width=w,
            height=h,
            intrinsics=K,
            pose=mat.T.ravel().tolist(),
            sessionId="fixture-tum-fr1-desk",
            depthSource="physical",
            depthWidth=w,
            depthHeight=h,
            depthIntrinsics=K,
            depthFile=pref.name + ".depth",
            timestampRGB=rt,
            timestampDepth=dt,
        )
        jwrite(pref.with_suffix(".json"), meta)
        pair = dict(
            frame=pref.name,
            rgbTime=rt,
            depthTime=dt,
            deltaMilliseconds=round((rt - dt) * 1000, 3),
        )
        seq_.append(pair)
        validRecords.append(pair)
    if len(seq) < 15 or len(hseq) < 4:
        raise RuntimeError("Insufficient RGB/depth/motion-capture associations")
    attribution = "J. Sturm, N. Engelhard, F. Endres, W. Burgard, D. Cremers, A Benchmark for the Evaluation of RGB-D SLAM Systems, IROS 2012. TUM RGB-D Benchmark, freiburg1_desk. CC BY 4.0."
    for path, rows in [(dest, seq), (hold, hseq)]:
        jwrite(
            path / "project.json",
            dict(
                name="TUM Freiburg 1 / desk" + (" (held-out)" if path == hold else ""),
                mode="room",
                created=int(rows[0]["rgbTime"] * 1000),
                status="draft",
                quality="balanced",
            ),
        )
        jwrite(
            path / "provenance.json",
            dict(
                source=SOURCE,
                sequence=URL,
                license="https://creativecommons.org/licenses/by/4.0/",
                attribution=attribution,
                subset="held-out" if path == hold else "fusion",
                operation="Subset of real Kinect scene; RGB reencoded to JPEG; registered PNG depth divided by 5 for millimetres; motion-capture pose linearly interpolated in translation/SLERP rotation at RGB time; Y-up world + camera OpenGL. Default intrinsics per TUM recommendation. No invented confidence.",
                frames=rows,
            ),
        )
    photo_subset(dest, out / "tum-fr1-desk-photos")
    print(
        f"{len(seq)} fusion + {len(hseq)} held-out real captures. Max RGB/depth delta: {max(abs(r['deltaMilliseconds']) for r in validRecords)} ms. Elapsed: {time.time() - start:.1f} s.",
        flush=True,
    )


def photo_subset(dest, out):
    import shutil

    fd = out / "frames"
    fd.mkdir(exist_ok=True, parents=True)
    for jf in sorted((dest / "frames").glob("*.json")):
        m = json.loads(jf.read_text())
        jwrite(fd / jf.name, {k: m[k] for k in ("width", "height")})
        shutil.copyfile(jf.with_suffix(".jpg"), (fd / jf.name).with_suffix(".jpg"))
    j = json.loads((dest / "project.json").read_text())
    j["name"] = "TUM Freiburg 1 / desk (untracked RGB only)"
    jwrite(out / "project.json", j)
    j = json.loads((dest / "provenance.json").read_text())
    j["operation"] += (
        " RGB-only variant strips poses, intrinsics, metric scale and all depth from app inputs."
    )
    jwrite(out / "provenance.json", j)


if __name__ == "__main__":
    main()
