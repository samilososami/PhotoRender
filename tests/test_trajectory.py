#!/usr/bin/env python3
"""Independent controls for camera-only alignment, including a withheld-pose error."""

import json, tempfile
from pathlib import Path
import numpy as np
from scipy.spatial.transform import Rotation
from evaluate_untracked import report


def check():
    rng = np.random.default_rng(411)
    gtrot = Rotation.random(10, random_state=rng).as_matrix()
    pos = rng.normal(size=(10, 3))
    rot = Rotation.from_euler("xyz", [0.8, 0.12, -0.9]).as_matrix()
    scale = 0.23
    offset = np.array([1.2, -4.0, 2.3])
    cams = []
    with tempfile.TemporaryDirectory() as work:
        ref = Path(work)
        fd = ref / "frames"
        fd.mkdir()
        for i in range(10):
            g = np.eye(4)
            g[:3, :3] = gtrot[i]
            g[:3, 3] = pos[i]
            p = np.eye(4)
            p[:3, :3] = rot.T @ g[:3, :3]
            p[:3, 3] = rot.T @ (g[:3, 3] - offset) / scale
            key = f"{i:05d}"
            (fd / (key + ".json")).write_text(
                json.dumps({"pose": g.T.ravel().tolist()})
            )
            cams.append({"frame": key + ".jpg", "pose": p.T.ravel().tolist()})
        base = {"metric": False, "recoveredCameras": cams, "sourceFrames": len(cams)}
        ok, _ = report(base, ref)
        assert (
            ok["heldoutTranslationResidualMetres"]["maximum"] < 1e-8
            and ok["heldoutRotationResidualDegrees"]["maximum"] < 1e-4
        )
        assert np.isclose(ok["evaluationOnlyScale"], scale)
        # Camera 1 is withheld from the fit, so its injected error must not be fitted away.
        cams[1]["pose"][12] += 2
        bad, _ = report(base, ref)
        assert (
            bad["fitTranslationResidualMetres"]["maximum"] < 1e-8
            and bad["heldoutTranslationResidualMetres"]["maximum"] > 0.4
        )
        low, _ = report({**base, "recoveredCameras": cams[:4]}, ref)
        assert not low["independentlyAligned"]
    print("PASS: known Sim(3), withheld camera error and insufficient support.")


if __name__ == "__main__":
    check()
