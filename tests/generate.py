#!/usr/bin/env python3
"""Original, deterministic, synthetic RGB-D fixtures. No network, models, or phone input."""

from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw
from scipy.interpolate import PchipInterpolator
import argparse, json, subprocess, tempfile, shutil

D = Path(__file__).parent.resolve()
OUT = D / "qa"


def norm(a):
    return a / (np.linalg.norm(a, axis=-1, keepdims=True) + 1e-14)


def look(eye, at):
    back = norm(np.array(eye) - at)
    right = norm(np.cross([0, 1, 0], back))
    up = np.cross(back, right)
    p = np.eye(4)
    p[:3, :3] = np.column_stack([right, up, back])
    p[:3, 3] = eye
    return p


def pottery_texture():
    W, H = 2048, 1024
    y, x = np.mgrid[:H, :W]
    s = y / H
    th = x * 2 * np.pi / W
    rng = np.random.default_rng(4652)
    variation = (
        rng.normal(0, 2.1, (H, W))
        + 2.5 * np.sin(y * 0.62 + 1.6 * np.sin(th))
        + 1.8 * np.sin(th * 7 + np.cos(y * 0.014) * 3)
    )
    clay = np.zeros((H, W, 3)) + [199, 112, 71]
    ink = [40, 58, 56]
    paper = [238, 213, 167]
    yellow = [226, 170, 77]

    def band(mask, col):
        clay[mask] = col

    warp = 0.002 * np.sin(4 * th + 0.5) + 0.0015 * np.sin(9 * th + 4)
    for l, h, col in [
        (0, 0.1, ink),
        (0.115, 0.121, paper),
        (0.14, 0.155, ink),
        (0.22, 0.246, paper),
        (0.255, 0.275, ink),
        (0.292, 0.304, paper),
        (0.34, 0.72, paper),
        (0.76, 0.776, paper),
        (0.79, 0.807, ink),
        (0.83, 0.9, ink),
        (0.873, 0.88, yellow),
        (0.947, 0.968, paper),
        (0.982, 1, ink),
    ]:
        band((s + warp > l) & (s + warp < h), col)
    band((s + warp > 0.373) & (s + warp < 0.688), [52, 75, 68])
    im = Image.fromarray(np.uint8(clay))
    d = ImageDraw.Draw(im)
    # Sgraffito frieze. Each plant has its own scaffold and leaf arrangement.
    for j in range(24):
        xx = (j + 0.5) * W / 24
        cy = rng.integers(464, 500)
        lean = rng.uniform(-12, 13)
        d.line(
            [(xx - lean, 665), (xx, 593), (xx + lean, cy + 4)],
            fill=tuple(paper),
            width=4,
        )
        for k in range(3):
            yy = 551 + k * 33
            side = 1 if (k + j) % 2 else -1
            b = xx + (k - 1) * lean * 0.24
            span = rng.uniform(18, 30) * side
            d.polygon(
                [
                    (b, yy + 22),
                    (b + span * 0.85, yy + 9),
                    (b + span, yy - 9),
                    (b + span * 0.4, yy - 3),
                ],
                fill=tuple(paper if k != 1 else yellow),
            )
        petals = 3 + j % 5
        for k in range(petals):
            a = 2 * np.pi * k / petals + j * 0.6
            px = xx + lean + np.cos(a) * 11
            py = cy + np.sin(a) * 11
            rad = 5 + j % 3
            d.ellipse(
                (px - rad, py - rad, px + rad, py + rad),
                fill=tuple(yellow if j % 3 else paper),
            )
        d.ellipse((xx + lean - 5, cy - 5, xx + lean + 5, cy + 5), fill=(200, 106, 65))
        d.polygon([(xx - 22, 330), (xx - 5, 312), (xx + 13, 331)], fill=tuple(ink))
    for j in range(140):
        xx = rng.integers(W)
        yy = rng.choice([rng.integers(158, 225), rng.integers(910, 946)])
        rr = rng.integers(2, 7)
        d.ellipse((xx, yy, xx + rr * 2, yy + rr), fill=tuple(paper if j % 2 else ink))
    arr = np.array(im, dtype=float)
    arr += variation[:, :, None]
    return np.uint8(np.clip(arr, 0, 255))


def pot():
    # Outer silhouette and thickness are independently known, in metres; open mouth and real hollow interior.
    ctr = np.array([0.12, 0.025, -0.28])
    yy = [
        0,
        0.006,
        0.013,
        0.024,
        0.062,
        0.105,
        0.15,
        0.198,
        0.238,
        0.264,
        0.282,
        0.294,
        0.307,
        0.324,
        0.331,
        0.337,
    ]
    rr = [
        0.055,
        0.065,
        0.067,
        0.067,
        0.084,
        0.103,
        0.112,
        0.11,
        0.099,
        0.085,
        0.066,
        0.059,
        0.058,
        0.06,
        0.065,
        0.064,
    ]
    z = np.linspace(0, yy[-1], 116)
    base = PchipInterpolator(yy, rr)(z)
    outer = np.column_stack([base, z, np.clip(z / yy[-1], 0, 0.999)])
    inner = np.column_stack(
        [
            base[::-1][:-6] - 0.007,
            z[::-1][:-6] - 0.002,
            np.clip(z[::-1][:-6] / yy[-1], 0, 0.999),
        ]
    )
    profile = np.vstack(
        [
            [0.00001, 0, 0],
            [0.052, 0, 0.002],
            outer,
            [0.062, 0.339, 0.996],
            [0.059, 0.339, 0.993],
            inner,
            [0.00001, 0.014, 0.01],
        ]
    )
    n = 160
    A = np.linspace(0, 2 * np.pi, n + 1)
    pos = []
    uv = []
    for rad, h, vt in profile:
        radius = rad * (
            1 + 0.012 * np.sin(3 * A + 0.4) + 0.007 * np.cos(5 * A + h * 11)
        ) + 0.00045 * np.cos(h * 810 + np.sin(2 * A)) * (rad / 0.1)
        pos.append(
            np.column_stack([radius * np.cos(A), np.full(n + 1, h), radius * np.sin(A)])
            + ctr
        )
        uv.append(np.column_stack([A / (2 * np.pi), np.full(n + 1, vt)]))
    pos = np.array(pos)
    du = np.gradient(pos, axis=1)
    dv = np.gradient(pos, axis=0)
    nor = norm(np.cross(dv, du))
    ids = np.arange(pos.shape[0] * (n + 1)).reshape(-1, n + 1)
    a, b, c, e = ids[:-1, :-1], ids[1:, :-1], ids[1:, 1:], ids[:-1, 1:]
    faces = np.concatenate(
        [np.stack([a, b, c], -1).reshape(-1, 3), np.stack([a, c, e], -1).reshape(-1, 3)]
    )
    # vertex winding matches outward normals
    return (
        np.concatenate([pos, nor, uv], axis=-1).reshape(-1, 8),
        faces,
        pottery_texture(),
        ctr,
    )


def room():
    # A three-sided study with floor, worktable, shelving and original graphic panels.
    verts = []
    faces = []
    rng = np.random.default_rng(884)
    W = 1024
    tex = np.zeros((W, W, 3), np.uint8)
    colors = [
        [164, 154, 129],
        [112, 129, 111],
        [171, 113, 77],
        [197, 178, 142],
        [90, 93, 76],
        [67, 79, 73],
        [184, 145, 78],
        [197, 185, 158],
        [64, 75, 84],
        [129, 156, 141],
        [140, 88, 67],
        [197, 191, 169],
        [218, 192, 137],
        [128, 133, 121],
        [102, 103, 87],
        [150, 144, 122],
    ]
    for j, col in enumerate(colors):
        y, x = np.mgrid[:256, :256]
        pat = 3 * np.sin(
            (x if j % 2 else y) * 0.19 + np.sin(y * 0.11) * 0.5
        ) + rng.normal(0, 2, x.shape)
        if j in [0, 2, 3, 6]:
            pat += (x % 64 < 2) * -19
        tex[j // 4 * 256 : (j // 4 + 1) * 256, j % 4 * 256 : (j % 4 + 1) * 256] = (
            np.uint8(np.clip(np.array(col) + pat[..., None], 0, 255))
        )

    def box(lo, hi, mat):
        lo, hi = np.array(lo), np.array(hi)
        ds = hi - lo
        for a, b, c in [(0, 1, 2), (1, 2, 0), (2, 0, 1)]:
            for side in [0, 1]:
                n = np.zeros(3)
                n[a] = 1 if side else -1
                nx = max(1, int(np.ceil(ds[b] / 0.3)))
                ny = max(1, int(np.ceil(ds[c] / 0.3)))
                for i in range(nx):
                    for j in range(ny):
                        base = len(verts)
                        for s, t in [(0, 0), (1, 0), (1, 1), (0, 1)]:
                            p = lo.copy().astype(float)
                            p[a] += side * ds[a]
                            p[b] += ds[b] * (i + s) / nx
                            p[c] += ds[c] * (j + t) / ny
                            u = (mat % 4 + 0.002 + 0.996 * s) / 4
                            v = (mat // 4 + 0.002 + 0.996 * t) / 4
                            verts.append([*p, *n, u, v])
                        for ids in [(0, 1, 2), (0, 2, 3)]:
                            faces.append(
                                [base + k for k in (ids if side else ids[::-1])]
                            )

    box([-2.2, -0.12, -2.65], [2.2, 0, 1.4], 0)
    box([-2.2, 0, -2.72], [2.2, 2.7, -2.65], 1)
    box([-2.24, 0, -2.65], [-2.2, 2.7, 1.4], 3)
    box([2.2, 0, -2.65], [2.24, 2.7, 1.4], 4)
    box([-0.93, 0.78, -1.98], [0.67, 0.85, -1.15], 2)
    for x in [-0.87, 0.55]:
        for z in [-1.89, -1.27]:
            box([x, 0, z], [x + 0.07, 0.78, z + 0.07], 5)
    for j in range(3):
        y = 0.45 + 0.59 * j
        box([0.95, y, -2.5], [1.8, y + 0.04, -2.17], 2)
        for k in range(5):
            box(
                [1.0 + k * 0.13, y + 0.04, -2.48],
                [1.09 + k * 0.13, y + 0.29 + 0.05 * (k % 3), -2.27],
                6 + (k + j) % 6,
            )
    for j in range(5):
        x = -1.38 + j * 0.43
        y = 1.38 + 0.12 * np.sin(j)
        box([x, y, -2.64], [x + 0.33, y + 0.44, -2.59], 5)
        box([x + 0.022, y + 0.022, -2.59], [x + 0.308, y + 0.418, -2.575], 6 + j)
    box([-0.52, 0.85, -1.87], [-0.17, 1.04, -1.58], 9)
    for j in range(3):
        box(
            [-0.1, 0.85 + j * 0.045, -1.7],
            [0.32 - j * 0.025, 0.891 + j * 0.045, -1.42],
            8 + j,
        )
    return np.array(verts), np.array(faces), tex, np.array([0.0, 0.0, 0.0])


def jwrite(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n")


def make(kind, out, bin, N=40):
    v, faces, tex, ctr = pot() if kind == "pottery" else room()
    folder = out / kind
    fd = folder / "frames"
    fd.mkdir(parents=True, exist_ok=True)
    truth = out / "truth" / kind
    truth.mkdir(parents=True, exist_ok=True)
    np.savez_compressed(
        truth / "mesh.npz", xyz=v[:, :3].astype("f4"), faces=faces.astype("i4")
    )
    Image.fromarray(tex).save(truth / "texture.jpg", quality=92)
    W, H = 640, 480
    F = 560.0
    K = [F, F, (W - 1) / 2, (H - 1) / 2]
    frame_stats = []
    with tempfile.TemporaryDirectory() as work:
        work = Path(work)
        mf = work / "mesh"
        tf = work / "tex"
        base = work / "render"
        tex.tofile(tf)
        with mf.open("wb") as f:
            np.array([len(v), len(faces)], "<i4").tofile(f)
            v.astype("<f4").tofile(f)
            faces.astype("<u4").tofile(f)
        for i in range(N):
            if kind == "pottery":
                ring = i // (N // 2)
                a = 2 * np.pi * (i % (N // 2)) / (N // 2) + ring * np.pi / (N // 2)
                eye = ctr + [0.54 * np.sin(a), 0.24 + 0.16 * ring, 0.54 * np.cos(a)]
                at = ctr + [0, 0.165, 0]
            else:
                r = i / (N - 1)
                eye = np.array(
                    [
                        -1.35 + 2.7 * r,
                        1.33 + 0.13 * np.sin(3 * np.pi * r),
                        0.55 + 0.28 * np.sin(np.pi * r),
                    ]
                )
                at = np.array([-0.28 + 0.55 * r, 1.03, -1.91])
            pose = look(eye, at)
            prefix = fd / f"{i:05d}"
            meta = {
                "width": W,
                "height": H,
                "intrinsics": K,
                "pose": pose.T.ravel().tolist(),
                "sessionId": "fixture-" + kind,
                "depthSource": "synthetic-reference",
                "depthWidth": W // 2,
                "depthHeight": H // 2,
                "depthIntrinsics": [
                    K[0] / 2,
                    K[1] / 2,
                    (K[2] + 0.5) / 2 - 0.5,
                    (K[3] + 0.5) / 2 - 0.5,
                ],
                "depthFile": prefix.name + ".depth",
                "confidenceFile": prefix.name + ".conf",
            }
            for w, h, kk in [(W, H, K), (W // 2, H // 2, meta["depthIntrinsics"])]:
                inp = " ".join(map(str, [*pose.ravel(), *kk]))
                subprocess.run(
                    [
                        str(bin),
                        str(mf),
                        str(tf),
                        str(base),
                        str(w),
                        str(h),
                        str(tex.shape[1]),
                        str(tex.shape[0]),
                        "0",
                    ],
                    input=inp,
                    text=True,
                    check=True,
                )
                if w == W:
                    Image.frombytes(
                        "RGB", (W, H), (base.with_suffix(".rgb")).read_bytes()
                    ).save(prefix.with_suffix(".jpg"), quality=94, subsampling=0)
                else:
                    z = np.fromfile(base.with_suffix(".depth"), "<u2").reshape(h, w)
                    z.tofile(prefix.with_suffix(".depth"))
                    np.where(z > 0, 255, 0).astype("u1").tofile(
                        prefix.with_suffix(".conf")
                    )
                    frame_stats.append(int(np.count_nonzero(z)))
            jwrite(prefix.with_suffix(".json"), meta)
    jwrite(
        folder / "project.json",
        dict(
            name="Synthetic / " + kind.title(),
            mode="object" if kind == "pottery" else "room",
            created=1704067200000,
            status="draft",
            quality="balanced",
            synthetic=True,
        ),
    )
    jwrite(
        truth / "fixture.json",
        dict(
            kind=kind,
            units="meters",
            width=W,
            height=H,
            frames=N,
            minimumValidDepthPixels=min(frame_stats),
            maximumValidDepthPixels=max(frame_stats),
            source="original software-rendered fixture; not a physical phone capture",
            geometryExtentMetres=np.ptp(v[:, :3], axis=0).tolist(),
            background="neutral studio void, no metric depth assigned"
            if kind == "pottery"
            else "interior, void beyond open sides",
        ),
    )
    print(folder, N, "frames, extent", np.ptp(v[:, :3], axis=0), flush=True)


def variants(out):
    base = out / "pottery"
    for name in [
        "pottery-photos",
        "pottery-tracked-rgb",
        "reject-identical",
        "reject-empty-depth",
        "reject-textureless-zero",
    ]:
        p = out / name
        dest = p / "frames"
        dest.mkdir(parents=True, exist_ok=True)
        data = json.loads((base / "project.json").read_text())
        data["name"] = "Synthetic / " + name
        jwrite(p / "project.json", data)
        fs = sorted((base / "frames").glob("*.jpg"))
        if name.startswith("reject-"):
            fs = fs[:6]
        for i, jpg in enumerate(fs):
            if name == "reject-identical":
                jpg = fs[0]
            pref = dest / f"{i:05d}"
            shutil.copyfile(jpg, pref.with_suffix(".jpg"))
            meta = json.loads(jpg.with_suffix(".json").read_text())
            if name in ["pottery-photos", "reject-identical"]:
                meta = {k: meta[k] for k in ["width", "height"]}
            elif name == "pottery-tracked-rgb":
                meta = {k: meta[k] for k in ["width", "height", "intrinsics", "pose", "sessionId"]}
            else:
                pref.with_suffix(".depth").write_bytes(
                    bytes(meta["depthWidth"] * meta["depthHeight"] * 2)
                )
                pref.with_suffix(".conf").write_bytes(
                    bytes(meta["depthWidth"] * meta["depthHeight"])
                )
            if name == "reject-textureless-zero":
                Image.new("RGB", (meta["width"], meta["height"]), (128, 128, 128)).save(
                    pref.with_suffix(".jpg"), quality=94
                )
            jwrite(pref.with_suffix(".json"), meta)


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("--out", type=Path, default=OUT)
    a.add_argument("--scene", choices=["pottery", "room", "both"], default="both")
    opt = a.parse_args()
    out = opt.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    bin = out / "raster"
    subprocess.run(
        ["g++", "-O2", "-std=c++17", str(D / "raster.cpp"), "-o", str(bin)], check=True
    )
    if opt.scene in ["pottery", "both"]:
        make("pottery", out, bin)
        variants(out)
    if opt.scene in ["room", "both"]:
        make("room", out, bin, 24)


if __name__ == "__main__":
    main()
