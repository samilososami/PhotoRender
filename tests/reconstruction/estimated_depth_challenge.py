#!/usr/bin/env python3
"""Independent synthetic flat wall: texture at true 1 m, identical RGB/poses for all depth labels."""
from pathlib import Path
import argparse, json, random
import numpy as np
from PIL import Image

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parents[1] / "qa")
    which = parser.add_mutually_exclusive_group()
    which.add_argument("--raw-only", action="store_true", help="generate only the new raw-label controls")
    which.add_argument("--sparse-only", action="store_true", help="generate the 4% depth-strip and RGB controls")
    args = parser.parse_args()
    w, h = 100, 80
    rng = random.Random(54321)
    texture = np.array([rng.randrange(256) for _ in range(200*h)], dtype=np.uint8).reshape(h, 200)
    k = [100, 100, 49.5, 39.5]
    profiles = [
        ("estimated-challenge-biased", 2000, True, False, False),
        ("estimated-challenge-good", 1000, True, False, False),
        ("estimated-challenge-blank", 2000, False, False, False),
        ("estimated-challenge-mixed-biased", 2000, True, True, False),
        ("estimated-challenge-mixed-good", 1000, True, True, False),
        ("estimated-challenge-partial", 2000, True, False, True),
        ("estimated-challenge-partial-good", 1000, True, False, True),
        ("estimated-challenge-partial-blank", 2000, False, False, True),
        ("estimated-challenge-partial-mixed", 2000, True, True, True),
        ("estimated-challenge-partial-mixed-good", 1000, True, True, True),
    ]
    if args.raw_only:
        profiles = [
            ("raw-challenge-biased", 2000, True, False, False),
            ("raw-challenge-good", 1000, True, False, False),
            ("raw-challenge-blank", 2000, False, False, False),
        ]
    if args.sparse_only:
        profiles = [
            ("estimated-sparse-biased", 2000, True, False, True),
            ("estimated-sparse-good", 1000, True, False, True),
            ("estimated-sparse-rgb", 0, True, False, False),
            ("estimated-sparse-raw-biased", 2000, True, False, True),
        ]
    for name, mm, textured, mixed, partial in profiles:
        directory = args.out / name
        frames = directory / "frames"
        frames.mkdir(parents=True, exist_ok=False)
        (directory / "project.json").write_text(json.dumps({
            "name": "Synthetic estimated-depth control: " + name, "mode": "room",
            "created": 1704067200000, "status": "draft", "quality": "balanced",
            "synthetic": True, "reconstructionSource": "tracked:estimated-challenge"
        }, indent=2))
        for idx, shift in enumerate([-12, 0, 12]):
            stem = f"{idx:05}"
            raster = texture[:, 40+shift:40+shift+w] if textured else np.full((h,w), 128, np.uint8)
            Image.fromarray(raster).convert("RGB").save(frames / (stem + ".jpg"), quality=100)
            raw = mixed and shift == 0
            depth = np.full((h,w), 1000 if raw else mm, dtype="<u2")
            if args.sparse_only and partial:
                # The same world strip at the claimed depth, including the biased
                # 2m hypothesis. Unlike a fixed image stripe, it genuinely overlaps.
                offset = shift if mm == 1000 else shift // 2
                depth[:, :47-offset] = 0
                depth[:, 51-offset:] = 0
            elif partial and not raw:
                # A physically correct sparse positive must retain the same world
                # strip in all three views; at Z=1 m the image displacement is shift.
                # Preserve the historical biased image-centered strip exactly.
                offset = shift if mm == 1000 else 0
                depth[:, :46-offset] = 0
                depth[:, 54-offset:] = 0
            depth.tofile(frames / (stem + ".depth"))
            info = {
                "width": w, "height": h, "intrinsics": k,
                "pose": [1,0,0,0,0,1,0,0,0,0,1,0,shift*.01,0,0,1],
                "source": "synthetic", "sessionId": "estimated-challenge",
                "depthWidth": w, "depthHeight": h, "depthIntrinsics": k,
                "depthFile": stem + ".depth",
                "depthSource": "synthetic-reference" if raw else (
                    "arcore-raw" if args.raw_only else "arcore-automatic")
            }
            if mm == 0:
                # The RGB-only control keeps the exact tracked camera calibration
                # while carrying no valid depth observations or provenance claims.
                (frames / (stem + ".depth")).unlink()
                for key in ("depthWidth", "depthHeight", "depthIntrinsics", "depthFile", "depthSource"):
                    del info[key]
            if args.raw_only or "sparse-raw" in name:
                info["depthSource"] = "arcore-raw"
                # A fresh-looking, maximum-confidence artificial raw map; even full
                # confidence cannot establish independent physical measurement.
                confidence = stem + ".conf"
                np.full((h,w), 255, np.uint8).tofile(frames / confidence)
                info["confidenceFile"] = confidence
                info["depthTimestamp"] = 1000000000 + idx * 1000000
            (frames / (stem + ".json")).write_text(json.dumps(info, indent=2))
        print(directory)

if __name__ == "__main__":
    main()
