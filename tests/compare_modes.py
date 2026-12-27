#!/usr/bin/env python3
"""Compare two actual Android outputs from identical fixture bytes, without shape alignment."""

from pathlib import Path
import argparse, hashlib, os, json, shutil
from evaluate import evalit


def digest(scan):
    h = hashlib.sha256()
    for p in sorted((scan / "frames").iterdir()):
        if not p.is_file():
            continue
        h.update(p.name.encode() + b"\0")
        h.update(p.read_bytes())
    return h.hexdigest()


def clone(src, dest):
    fd = dest / "frames"
    fd.mkdir(exist_ok=True, parents=True)
    for p in [src / "project.json", *sorted((src / "frames").iterdir())]:
        if not p.is_file():
            continue
        dst = fd / p.name if p.parent.name == "frames" else dest / p.name
        if dst.exists():
            if dst.read_bytes() != p.read_bytes():
                raise ValueError(f"Existing clone differs: {dst}")
        else:
            try:
                os.link(p, dst)
            except OSError:
                shutil.copyfile(p, dst)


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("--out", type=Path, default=Path(__file__).parent / "qa")
    a.add_argument("--scene", choices=["room", "pottery"], default="pottery")
    a.add_argument(
        "--fixture",
        help="Input capture directory under --out, e.g. pottery-degraded. Defaults to --scene.",
    )
    a.add_argument("--prepare", action="store_true")
    a.add_argument(
        "--sensor",
        type=Path,
        help="directory containing measured-only Android model.ply + result.json",
    )
    a.add_argument(
        "--hybrid",
        type=Path,
        help="directory containing hybrid Android model.ply + result.json",
    )
    a.add_argument("--save", type=Path)
    o = a.parse_args()
    src = o.out / (o.fixture or o.scene)
    clones = {key: o.out / f"{src.name}-audit-{key}" for key in ["sensor", "hybrid"]}
    if o.prepare:
        for folder in clones.values():
            clone(src, folder)
    source = digest(src)
    if any(not (p / "frames").is_dir() or digest(p) != source for p in clones.values()):
        raise ValueError("Prepare both identical inputs first using --prepare.")
    if not o.sensor and not o.hybrid:
        print("Identical frame trees:", source)
        return
    if not o.sensor or not o.hybrid:
        a.error("Both --sensor and --hybrid needed.")
    res = {
        "fixture": src.name,
        "referenceScene": o.scene,
        "frameTreeSha256": source,
        "description": "Two Android outputs requested from byte-identical input frame directories. No similarity fitting; compare against the same source surface and same visible reference.",
    }
    summ = {}
    for key in ["sensor", "hybrid"]:
        folder = getattr(o, key)
        model = folder / "model.ply"
        result = folder / "result.json"
        report = evalit(
            argparse.Namespace(
                model=model, result=result, out=o.out, scene=o.scene, untracked=False
            )
        )
        l = report["result"]
        if not l or not isinstance(l.get("neuralFramesEvaluated"), int):
            raise ValueError(f"Missing Android evidence in {result}")
        if l.get("neuralEnabled") is not (key == "hybrid"):
            raise ValueError(f"{result} does not identify the expected neural mode.")
        if key == "sensor" and (
            l.get("verifiedNeuralSamples") != 0 or l.get("neuralFramesEvaluated") != 0
        ):
            raise ValueError("Requested measured-only run actually used neural depth.")
        summ[key] = {
            "plySha256": hashlib.sha256(model.read_bytes()).hexdigest(),
            "vertices": report["vertices"],
            "faces": report["faces"],
            "neuralSamples": l["verifiedNeuralSamples"],
            "neuralAddedVoxels": l.get("neuralAddedVoxels"),
            "verifiedStereoSamples": l.get("verifiedStereoSamples"),
            "method": l.get("method"),
            "neuralFramesEvaluated": l["neuralFramesEvaluated"],
            "sensorSamples": l["measuredDepthSamples"],
            "precisionAtTolerance": report["precisionAtTolerance"],
            "visibleCoverageAtTolerance": report["visibleCoverageAtTolerance"],
            "medianSurfaceErrorMM": report["surfaceToGroundTruthMM"]["median"],
            "p90SurfaceErrorMM": report["surfaceToGroundTruthMM"]["p90"],
            "medianRGBMAE": report["medianRGBMeanAbsoluteError"],
            "geometryPass": report["checks"]["worldFrameAndUnitPrecision"],
            "allChecksPass": all(report["checks"].values()),
        }
    res["modes"] = summ
    res["hybridMinusSensor"] = {
        k: summ["hybrid"][k] - summ["sensor"][k]
        for k in [
            "vertices",
            "faces",
            "precisionAtTolerance",
            "visibleCoverageAtTolerance",
            "medianSurfaceErrorMM",
            "p90SurfaceErrorMM",
            "medianRGBMAE",
        ]
    }
    s = json.dumps(res, indent=2)
    print(s)
    if o.save:
        o.save.parent.mkdir(exist_ok=True, parents=True)
        o.save.write_text(s + "\n")


if __name__ == "__main__":
    main()
