#!/usr/bin/env python3
"""Clone known QA fixtures with explicit source provenance. Never infer origin for user data.

These labels are justified only by the deterministic generator or TUM importer
which created these particular local QA inputs. The original fixture folders
are untouched; this tool does not migrate real user projects.
"""
from pathlib import Path
import json, shutil
root = Path(__file__).parent / "qa"
names = [
    "pottery", "room", "pottery-degraded", "pottery-sparse8", "tum-fr1-desk",
    "pottery-tracked-rgb", "painted-vase-photos", "tum-fr1-desk-photos",
    "pottery-provenance-raw", "pottery-provenance-smooth", "reject-identical",
    "reject-textureless-zero", "pottery-photos", "mixed-tum-auto", "mixed-tum-missing",
    "mixed-tum-tracked", "mixed-tum-photos"
]
def write(path, obj):
    path.write_text(json.dumps(obj, indent=2) + "\n")
def clone(name, dest):
    src = root / name
    dst = root / dest
    if dst.exists():
        raise SystemExit(f"Refusing to overwrite {dst}")
    shutil.copytree(src, dst)
    return dst
def explicit(name):
    dst = clone(name, "explicit-" + name)
    for p in (dst / "frames").glob("*.json"):
        m = json.loads(p.read_text())
        if "pose" not in m:
            continue
        if not m.get("sessionId"):
            m["sessionId"] = "fixture-tum-fr1-desk" if name.startswith("tum-") else "fixture-" + ("room" if name == "room" else "pottery")
        if "depthFile" in m and not m.get("depthSource"):
            m["depthSource"] = "physical" if name.startswith(("tum-", "mixed-tum-")) else "synthetic-reference"
        write(p, m)
    return dst
for name in names:
    explicit(name)
# Unknown tracking origin must NOT be treated as one coherent coordinate system.
# An explicitly requested legacy pass should be rejected before geometry is attempted.
dst = clone("pottery", "explicit-unknown-origin")
for p in (dst / "frames").glob("*.json"):
    m = json.loads(p.read_text())
    m.pop("sessionId", None)
    if "depthFile" in m:
        m["depthSource"] = "synthetic-reference"
    write(p, m)
j = json.loads((dst/"project.json").read_text())
j["reconstructionSource"] = "tracked:legacy"
j["name"] = "Synthetic control / no tracking origin"
write(dst/"project.json", j)
# Removing only the depth label must give estimated (not independent) weight
# with the same known coherent origin as the deliberately smoothed control.
dst = clone("pottery", "explicit-unknown-depth")
for p in (dst / "frames").glob("*.json"):
    m = json.loads(p.read_text())
    m["sessionId"] = "fixture-pottery"
    m.pop("depthSource", None)
    write(p, m)
j = json.loads((dst/"project.json").read_text())
j["name"] = "Synthetic control / unlabelled depth"
write(dst/"project.json", j)
# A genuinely textured photo set with saved—but unlabeled—poses and depth.
# Auto may recover valid relative RGB geometry or reject; it must not use measured depth.
dst = clone("painted-vase", "explicit-unknown-origin-auto")
for p in (dst / "frames").glob("*.json"):
    m = json.loads(p.read_text())
    m.pop("sessionId", None)
    if "depthFile" in m:
        m["depthSource"] = "synthetic-reference"
    write(p, m)
j = json.loads((dst/"project.json").read_text())
j["name"] = "Synthetic control / auto without tracking origin"
j["reconstructionSource"] = "auto"
write(dst/"project.json", j)

print("Created explicit source fixtures and three conservative-provenance controls.")
