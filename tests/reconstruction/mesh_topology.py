#!/usr/bin/env python3
"""Describe topology of a reconstructed ASCII PLY without repairing or transforming it."""
import argparse
import json
from pathlib import Path
import sys
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from evaluate import mesh


def describe(path):
    xyz, _, f = mesh(path)
    f = np.asarray(f, dtype=np.int64)
    if f.ndim != 2 or f.shape[1] != 3 or f.size == 0:
        raise ValueError(f'{path}: expected triangle mesh')
    if f.min() < 0 or f.max() >= len(xyz):
        raise ValueError(f'{path}: invalid triangle indices')
    directed = np.concatenate((f[:, [0, 1]], f[:, [1, 2]], f[:, [2, 0]]))
    undirected = np.sort(directed, axis=1)
    _, counts = np.unique(undirected, axis=0, return_counts=True)
    cross = np.cross(xyz[f[:, 1]] - xyz[f[:, 0]], xyz[f[:, 2]] - xyz[f[:, 0]])
    return {'path': str(path), 'vertices': len(xyz), 'triangles': len(f),
            'finiteCoordinates': bool(np.isfinite(xyz).all()),
            'zeroAreaTriangles': int(np.count_nonzero(np.sum(cross * cross, axis=1) == 0)),
            'boundaryEdges': int(np.count_nonzero(counts == 1)),
            'nonManifoldEdges': int(np.count_nonzero(counts > 2)),
            'maximumEdgeIncidence': int(counts.max())}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('ply', nargs='+', type=Path)
    args = p.parse_args()
    print(json.dumps([describe(v) for v in args.ply], indent=2))

if __name__ == '__main__':
    main()
