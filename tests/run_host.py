#!/usr/bin/env python3
"""Run the product's unmodified Java depth-fusion and meshing classes outside Android."""

from pathlib import Path
import numpy as np
from PIL import Image
import json, tempfile, argparse, subprocess, struct

D = Path(__file__).parent.resolve()


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("scan", type=Path)
    a.add_argument("output", type=Path)
    args = a.parse_args()
    scan = args.scan.resolve()
    output = args.output.resolve()
    output.parent.mkdir(exist_ok=True, parents=True)
    src = D.parent / "app/src/main/java/com/samilososami/photorender"
    mode = json.loads((scan / "project.json").read_text())["mode"]
    frames = sorted((scan / "frames").glob("*.json"))
    with tempfile.TemporaryDirectory() as work:
        work = Path(work)
        tmp = work / "package.bin"
        subprocess.run(
            [
                "javac",
                "-d",
                str(work),
                str(src / "ReconScene.java"),
                str(src / "ReconVolume.java"),
                str(D / "HostGeometry.java"),
            ],
            check=True,
        )
        with tmp.open("wb") as f:
            f.write(struct.pack(">i", len(frames)))
            for jf in frames:
                m = json.loads(jf.read_text())
                W, H = m["width"], m["height"]
                w = 200
                h = round(w * H / W)
                scale = [w / W, h / H]
                kx, ky, cx, cy = m["intrinsics"]
                k = [
                    kx * scale[0],
                    ky * scale[1],
                    (cx + 0.5) * scale[0] - 0.5,
                    (cy + 0.5) * scale[1] - 0.5,
                ]
                rgb = np.asarray(
                    Image.open(jf.with_suffix(".jpg"))
                    .convert("RGB")
                    .resize((w, h), Image.Resampling.BICUBIC),
                    "u4",
                )
                colors = rgb[:, :, 0] << 16 | rgb[:, :, 1] << 8 | rgb[:, :, 2]
                z = np.fromfile(jf.parent / m["depthFile"], "<u2").reshape(
                    (m["depthHeight"], m["depthWidth"])
                )
                depth = np.asarray(
                    Image.fromarray(z).resize((w, h), Image.Resampling.NEAREST)
                )
                f.write(struct.pack(">ii20d", w, h, *k, *m["pose"]))
                colors.astype(">u4").tofile(f)
                depth.astype(">u2").tofile(f)
        subprocess.run(
            [
                "java",
                "-Xmx384m",
                "-XX:ActiveProcessorCount=2",
                "-cp",
                str(work),
                "com.samilososami.photorender.HostGeometry",
                str(tmp),
                str(output),
                mode,
            ],
            check=True,
        )


if __name__ == "__main__":
    main()
