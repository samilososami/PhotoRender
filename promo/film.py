#!/usr/bin/env python3
"""PhotoRender / Field Study No. 01. Real geometry; frame-exact, silent 16:9 film."""

from pathlib import Path
import math, sys, json, ctypes as C, subprocess, argparse, functools, tempfile
import numpy as np
from PIL import Image, ImageDraw, ImageFont

BASE = Path(__file__).parent.resolve()
ROOT = BASE.parent
sys.path.insert(0, str(ROOT / "tests"))
from evaluate import mesh
from generate import look, pot

R = Image.Resampling
PAPER = "#ece9dd"
BLACK = "#101615"
INK = "#1e2926"
GREEN = "#c9f96b"
GREY = "#939e93"
S = 1.0
FONT = Path("/usr/share/fonts/truetype")
HEAVY = ROOT / "app/src/main/assets/type/Lato-Heavy.ttf"
REG = ROOT / "app/src/main/assets/type/Lato-Regular.ttf"
MONO = FONT / "dejavu/DejaVuSansMono.ttf"
if not MONO.is_file():
    MONO = REG  # Portable fallback to the bundled OFL face.


def k(x):
    return round(x * S)


def box(t):
    return tuple(k(v) for v in t)


def ease(x):
    x = max(0, min(1, x))
    return x * x * (3 - 2 * x)


def lerp(a, b, t):
    return a + (b - a) * t


@functools.lru_cache(maxsize=180)
def font(p, s):
    return ImageFont.truetype(str(p), max(7, k(s)))


def txt(d, x, y, s, size=18, col=INK, f=REG, anchor="lt"):
    d.text((k(x), k(y)), s, font=font(f, size), fill=col, anchor=anchor, stroke_width=0)


def ln(d, xy, col, w=1):
    d.line(box(xy), fill=col, width=max(1, k(w)))


def rect(d, xy, col):
    d.rectangle(box(xy), fill=col)


def circ(d, x, y, r, col):
    d.ellipse(box((x - r, y - r, x + r, y + r)), fill=col)


def stamp(d, x, y, s, col=INK):
    txt(d, x, y, s, 11, col, MONO)


def rule(d, x0, y, x1, col):
    ln(d, (x0, y, x1, y), col)


def place(im, src, x, y, w=None, h=None):
    if w is None:
        w = src.width * h / src.height
    if h is None:
        h = src.height * w / src.width
    src = src.resize((max(1, k(w)), max(1, k(h))), R.LANCZOS)
    im.paste(src, (k(x), k(y)), src if src.mode == "RGBA" else None)


def page():
    return Image.new("RGB", (k(1280), k(720)), PAPER)


def footer(d, fg, t, lab):
    rule(d, 44, 658, 1236, fg)
    stamp(d, 45, 674, "PHOTORENDER   /   FIELD STUDY 01", fg)
    txt(d, 640, 675, lab, 10, fg, MONO, "mt")
    txt(d, 1235, 674, f"{int(t):02d} : {int(t * 30) % 30:02d}", 11, fg, MONO, "rt")


def top(d, n, label, col):
    circ(d, 49, 40, 4, col)
    stamp(d, 65, 35, "PR  /  MATERIAL STUDIES", col)
    txt(d, 1235, 35, f"0{n}   /   {label}", 11, col, MONO, "rt")


def cross(d, x, y, col, r=6):
    ln(d, (x - r, y, x + r, y), col)
    ln(d, (x, y - r, x, y + r), col)


def capret(d, x, y, ww, hh, col):
    for xx in [x, x + ww]:
        for yy in [y, y + hh]:
            ln(d, (xx, yy, xx + (10 if xx == x else -10), yy), col, 2)
            ln(d, (xx, yy, xx, yy + (10 if yy == y else -10)), col, 2)


def logo(d, x, y, s, fg):
    points = [[54, 17], [86, 35], [86, 73], [54, 91], [22, 73], [22, 35], [54, 17]]
    Q = lambda a, b: (x + (a - 54) * s, y + (b - 54) * s)

    def line(path, width):
        for a, b in zip(path[:-1], path[1:]):
            ln(d, (*Q(*a), *Q(*b)), fg, width * s)

    line(points, 4)
    line([[22, 35], [54, 54], [86, 35]], 3)
    line([[54, 54], [54, 90]], 3)
    line([[38, 27], [68, 47], [68, 62], [84, 71]], 2)
    line([[70, 27], [40, 47], [40, 62], [24, 71]], 2)
    circ(d, x, y, 4 * s, fg)


def heroasset(dest, folder):
    """High-res editorial illustration of same CG specimen; not a new scan or app output."""
    if dest.exists():
        return Image.open(dest).convert("RGBA")
    v, faces, tex, ctr = pot()
    bin = folder.parent / "raster"
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        mf = tmp / "m"
        tf = tmp / "t"
        base = tmp / "frame"
        with mf.open("wb") as f:
            np.array([len(v), len(faces)], "<i4").tofile(f)
            v.astype("<f4").tofile(f)
            faces.astype("<u4").tofile(f)
        tex.tofile(tf)
        w, h = 1400, 1400
        pose = look(ctr + [0.25, 0.27, 0.54], ctr + [0, 0.17, 0])
        K = [2160.0, 2160.0, (w - 1) / 2, (h - 1) / 2]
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
            input=" ".join(map(str, [*pose.ravel(), *K])),
            check=True,
            text=True,
        )
        im = Image.frombytes("RGB", (w, h), base.with_suffix(".rgb").read_bytes())
        alpha = Image.fromarray(
            np.uint8(np.fromfile(base.with_suffix(".depth"), "<u2").reshape(h, w) > 0)
            * 255
        )
        im.putalpha(alpha)
        im = im.crop(alpha.getbbox())
        im.save(dest)
        return im


class MeshView:
    def __init__(self, path, sd):
        self.x, self.c, self.f = mesh(path)
        self.n = len(self.x)
        self.nf = len(self.f)
        self.center = 0.5 * (self.x.max(0) + self.x.min(0))
        self.scale = 1 / np.ptp(self.x[:, 1])
        self.x, self.c, self.f = (
            np.ascontiguousarray(self.x, "f4"),
            np.ascontiguousarray(self.c, "f4"),
            np.ascontiguousarray(self.f, "i4"),
        )
        so = sd / "mesh_render.so"
        src = BASE / "mesh_render.cpp"
        if not so.exists() or so.stat().st_mtime < src.stat().st_mtime:
            subprocess.run(
                [
                    "g++",
                    "-O3",
                    "-fPIC",
                    "-shared",
                    "-std=c++17",
                    str(src),
                    "-o",
                    str(so),
                ],
                check=True,
            )
        self.lib = C.CDLL(str(so))
        f = self.lib.draw
        f.argtypes = (
            [C.c_void_p] * 3 + [C.c_int] * 4 + [C.c_float] * 6 + [C.c_int, C.c_void_p]
        )
        f.restype = None

    def draw(self, w, h, yaw, pitch, size, mode):
        # Pixel dimensions are native delivery dimensions; no dense substitute for a coarse mesh.
        w, h = k(w), k(h)
        arr = np.zeros((h, w, 4), "u1")
        self.lib.draw(
            *[C.c_void_p(a.ctypes.data) for a in [self.x, self.c, self.f]],
            self.n,
            self.nf,
            w,
            h,
            yaw,
            pitch,
            k(size) * self.scale,
            *self.center,
            mode,
            arr.ctypes.data,
        )
        return Image.fromarray(arr)


def paste(im, src, x, y):
    im.paste(src, (k(x), k(y)), src if src.mode == "RGBA" else None)


class Film:
    def __init__(self, args):
        self.opt = args
        self.src = args.fixture
        self.q = BASE / "renders"
        self.q.mkdir(exist_ok=True)
        self.hero = heroasset(self.q / "hero.png", self.src)
        self.cams = sorted((self.src / "frames").glob("*.jpg"))
        centers = np.asarray(
            [
                json.loads(p.with_suffix(".json").read_text())["pose"][12:15]
                for p in self.cams
            ]
        )
        centers = centers - centers.mean(axis=0)
        self.orbit = np.column_stack(
            [centers[:, 0] * 96, -centers[:, 2] * 26 - centers[:, 1] * 125]
        )
        self.inputs = [Image.open(p).convert("RGB") for p in self.cams]
        self.n = len(self.inputs)
        self.mv = MeshView(args.model, self.q) if args.model else None
        self.room = MeshView(args.room_model, self.q) if args.room_model else None
        if self.room is not None:
            result = json.loads((args.room_model.parent / "result.json").read_text())
            if (
                not result.get("metric")
                or result.get("vertices") != self.room.n
                or result.get("faces") != self.room.nf
            ):
                raise ValueError("Room mesh does not match Android result.json.")
            self.room_views = int(result["frames"])
        self.ss = Image.open(args.screen).convert("RGB") if args.screen else None
        self.ss2 = (
            Image.open(args.second_screen).convert("RGB")
            if args.second_screen
            else None
        )
        self.viewer_frames = []
        if args.viewer_video:
            if not self.ss:
                raise ValueError(
                    "A real library screenshot is required before the actual viewer recording."
                )
            self.video_dir = tempfile.TemporaryDirectory()
            frame_dir = Path(self.video_dir.name)
            subprocess.run(
                [
                    "ffmpeg",
                    "-v",
                    "error",
                    "-threads",
                    "1",
                    "-filter_threads",
                    "1",
                    "-ss",
                    str(args.video_offset),
                    "-i",
                    str(args.viewer_video),
                    "-map",
                    "0:v:0",
                    "-an",
                    "-t",
                    "3.12",
                    "-vf",
                    "fps=30,scale=-2:768:flags=lanczos",
                    "-q:v",
                    "3",
                    "-threads",
                    "1",
                    str(frame_dir / "%04d.jpg"),
                ],
                check=True,
            )
            self.viewer_frames = sorted(frame_dir.glob("*.jpg"))
            if len(self.viewer_frames) < 30:
                raise ValueError("Need at least one second of actual viewer footage.")
        if args.result:
            m = json.loads(args.result.read_text())
            if (
                not self.mv
                or m.get("vertices") != self.mv.n
                or m.get("faces") != self.mv.nf
                or not m.get("metric")
            ):
                raise ValueError(
                    "Mesh does not match the indicated metric reconstruction result."
                )

    def frame(self, t):
        im = page()
        d = ImageDraw.Draw(im)
        geo = self.mv
        if t < 5.2:
            top(d, 1, "SUBJECT", INK)
            r = ease(t / 4.7)
            # Specimen plate: paper, centimeters, one unflattened ceramic silhouette.
            for j in range(26):
                x = 690 + j * 18
                ln(d, (x, 594, x, 597 + (7 if j % 5 == 0 else 0)), "#9b9f8c")
            for j in range(21):
                y = 121 + j * 21
                ln(d, (1218, y, 1222 + (7 if j % 5 == 0 else 0), y), "#9b9f8c")
            size = lerp(460, 501, r)
            place(
                im,
                self.hero,
                900 - size * self.hero.width / self.hero.height / 2,
                590 - size,
                h=size,
            )
            capret(d, 703, 100, 467, 501, "#7c847a")
            stamp(d, 713, 113, "PL. 01   /   CERAMIC", INK)
            stamp(d, 47, 157, "AN ANDROID FIELD INSTRUMENT", INK)
            txt(d, 41, 219 + (1 - ease(t / 1.05)) * 24, "See the", 96, INK, HEAVY)
            txt(
                d,
                41,
                320 + (1 - ease((t - 0.18) / 0.98)) * 30,
                "other side.",
                96,
                INK,
                HEAVY,
            )
            ln(d, (47, 464, 47 + 157 * ease((t - 0.5) / 1.2), 464), "#94b44e", 4)
            txt(d, 47, 491, "PhotoRender", 30, INK, REG)
            footer(d, INK, t, "ORIGINAL SYNTHETIC SUBJECT")
        elif t < 11.5:
            tt = t - 5.2
            im.paste(BLACK, (0, 0, *im.size))
            top(d, 2, "CAPTURE", GREEN)
            txt(d, 42, 99, "Walk the orbit.", 67, PAPER, HEAVY)
            txt(d, 1236, 130, "SOURCE CONTACT SHEET", 12, GREY, MONO, "rt")
            # Exposed original frames move along a continuous indexed contact strip.
            shift = tt * 1.63
            ii = math.floor(shift)
            frac = shift - ii
            card = 336
            left = 56 - frac * card
            for j in range(-1, 5):
                idx = (ii + j) % self.n
                x = left + j * card
                y = 224
                rect(d, (x, y - 5, x + 317, y + 245), "#38403b")
                place(im, self.inputs[idx], x + 4, y, 309, 232)
                rect(d, (x, y + 233, x + 317, y + 270), "#28302c")
                stamp(d, x + 11, y + 244, f"{idx + 1:03d}  /  RGB", PAPER)
            for x in range(0, 1280, 15):
                ln(d, (x, 544, x, 549 + (6 if x % 60 == 0 else 0)), "#68796b")
            # Project actual calibrated camera centres, including the second capture elevation.
            for j, (xx, yy) in enumerate(self.orbit):
                active = j == ii % self.n
                circ(
                    d,
                    1137 + xx,
                    589 + yy,
                    4 if active else 1.8,
                    GREEN if active else GREY,
                )
            stamp(
                d,
                46,
                581,
                f"{self.n:02d} SOURCE PHOTOGRAPHS   /   TWO CALIBRATED ORBITS",
                GREEN,
            )
            footer(d, GREY, t, "SYNTHETIC BENCHMARK INPUT")
        elif t < 19.7:
            if not geo:
                raise ValueError(
                    "A genuine reconstructed PLY is required for this shot"
                )
            tt = t - 11.5
            im.paste(BLACK, (0, 0, *im.size))
            top(d, 3, "RECONSTRUCT", GREEN)
            # Rotation and wipe reveal material and underlying topology from same exact PLY.
            angle = 0.26 + tt * 0.37
            pitch = 0.16 + 0.08 * math.sin(tt * 0.51)
            ww, hh = 580, 550
            x, y = 665, 83
            for cx in range(695, 1220, 23):
                for cy in range(103, 608, 23):
                    circ(d, cx, cy, 0.7, "#405046")
            color = geo.draw(ww, hh, angle, pitch, 484, 0)
            rlf = geo.draw(ww, hh, angle, pitch, 484, 1)
            u = ease((tt - 1.6) / 4.2)
            cut = int(rlf.width * u)
            if cut > 0:
                color.paste(rlf.crop((0, 0, cut, rlf.height)), (0, 0))
            paste(im, color, x, y)
            if 0.01 < u < 0.99:
                xx = x + ww * u
                ln(d, (xx, y + 12, xx, y + hh - 12), GREEN)
                circ(d, xx, y + 12, 2.4, GREEN)
            stamp(d, 47, 142, "RECONSTRUCTION   /   01", GREEN)
            txt(
                d,
                41,
                210,
                ("Forty" if self.n == 40 else f"{self.n}") + " views.",
                73,
                PAPER,
                HEAVY,
            )
            txt(d, 41, 296, "One surface.", 73, PAPER, HEAVY)
            txt(
                d,
                47,
                425,
                "Tracked views become a mesh you can orbit.",
                22,
                "#b5c1b6",
                REG,
            )
            capret(d, 694, 102, 521, 503, "#687869")
            stamp(d, 714, 118, "COLORED PLY  /  RELIEF", GREY)
            stamp(d, 46, 579, f"{geo.n:,} VERTICES     {geo.nf:,} TRIANGLES", GREEN)
            footer(d, GREY, t, "ANDROID RECONSTRUCTION  /  SYNTHETIC RGB-D")
        elif t < 22.8 or (t < 25.5 and self.room is None):
            tt = t - 19.7
            im.paste(GREEN, (0, 0, *im.size))
            top(d, 4, "INSPECT", INK)
            angle = 3.294 + tt * 0.23
            pitch = 0.21
            ww, hh = 560, 498
            size = 540 + tt * 12
            # Exact PLY shown as a point cloud on the left; cropped interior on right.
            obj = geo.draw(ww, hh, angle, pitch, size, 2)
            paste(im, obj, 20, 110)
            capret(d, 44, 98, 522, 502, "#627c49")
            stamp(d, 58, 113, "EXPORTED VERTICES", INK)
            stamp(d, 624, 150, "FILE  /  MODEL.PLY", INK)
            txt(d, 616, 209, "Not just", 78, INK, HEAVY)
            txt(d, 616, 294, "a picture.", 78, INK, HEAVY)
            rule(d, 624, 420, 1183, "#75984e")
            txt(d, 624, 451, "X, Y, Z   /   vertex positions", 18, INK, MONO)
            txt(d, 624, 486, "R, G, B   /   vertex colors", 18, INK, MONO)
            txt(d, 624, 521, "Faces     /   indexed triangles", 18, INK, MONO)
            footer(d, INK, t, "ACTUAL EXPORTED POINTS")
        elif t < 25.5:
            tt = t - 22.8
            im.paste("#202922", (0, 0, *im.size))
            top(d, 4, "INSPECT  /  ROOM", GREEN)
            stamp(d, 47, 154, "SECOND STUDY   /   INTERIOR", GREEN)
            txt(d, 42, 221, "Step", 81, PAPER, HEAVY)
            txt(d, 42, 305, "inside.", 81, PAPER, HEAVY)
            txt(d, 47, 438, "The same pipeline, at room scale.", 22, "#c0cbbc", REG)
            # Swing the actual open room surface rather than hiding occluded gaps in a closed box.
            pan = ease(min(1, tt / 2.7))
            room = self.room.draw(
                710, 462, -0.40 + 0.74 * pan, 0.17 + 0.12 * pan, 358, 0
            )
            paste(im, room, 533, 110)
            capret(d, 551, 106, 661, 483, "#788876")
            stamp(d, 568, 122, "EXPORTED ROOM MESH", GREY)
            stamp(
                d,
                47,
                576,
                f"{self.room_views} VIEWS     {self.room.nf:,} TRIANGLES",
                GREEN,
            )
            footer(d, GREY, t, "ANDROID RECONSTRUCTION  /  SYNTHETIC RGB-D")
        elif t < 30.7:
            tt = t - 25.5
            # The first full screen establishes that this is a real Android interface.
            # Then a separate macro shot lets the actual gesture and model read on mobile.
            if self.ss and (self.ss2 is not None or self.viewer_frames) and tt >= 2.15:
                screen = self.ss2
                if self.viewer_frames:
                    idx = min(
                        len(self.viewer_frames) - 1, max(0, int((tt - 2.15) * 30))
                    )
                    with Image.open(self.viewer_frames[idx]) as shot:
                        screen = shot.convert("RGB")
                # Preserve the center viewport, perspective switch and original grid.
                # No simulated controls, invented gesture, enhancement, or substitute mesh.
                im.paste(BLACK, (0, 0, *im.size))
                top(d, 5, "ON DEVICE  /  INSPECT", GREEN)
                stamp(d, 47, 150, "MODEL INSPECTOR", GREEN)
                txt(d, 41, 214, "Look", 100, PAPER, HEAVY)
                txt(d, 41, 319, "closer.", 100, PAPER, HEAVY)
                txt(d, 48, 475, "Orbit and zoom the actual mesh.", 24, PAPER, REG)
                source_label = (
                    "ANDROID VIEWER  /  CROPPED RECORDING"
                    if self.viewer_frames
                    else "ANDROID VIEWER  /  CROPPED SCREEN"
                )
                txt(d, 48, 536, source_label, 16, GREEN, MONO)
                view = screen.crop(
                    (0, round(screen.height * 0.163), screen.width, round(screen.height * 0.731))
                )
                h = 605
                w = h * view.width / view.height
                xx, yy = 939 - w / 2, 52
                place(im, view, xx, yy, w, h)
                capret(d, xx - 2, yy, w + 4, h, "#62766b")
                footer(d, GREY, t, "RUNNING APP  /  ANDROID EMULATOR")
            else:
                top(d, 5, "ON DEVICE", INK)
                stamp(d, 47, 151, "NO ACCOUNT REQUIRED", INK)
                txt(d, 40, 210, "Keep it", 87, INK, HEAVY)
                txt(d, 40, 305, "local.", 87, INK, HEAVY)
                txt(d, 47, 472, "Process on Android. Export the mesh.", 23, INK, REG)
                if self.ss:
                    screen = self.ss
                    h = 568
                    w = h * screen.width / screen.height
                    xx = 938 - w / 2
                    yy = 345 - h / 2 - 9 * ease(tt / 2.15)
                    rect(d, (xx - 4, yy - 4, xx + w + 4, yy + h + 4), INK)
                    place(im, screen, xx, yy, w, h)
                    stamp(d, 677, 633, "RUNNING APP  /  ANDROID EMULATOR", INK)
                else:
                    r = geo.draw(504, 486, 4.55 + tt * 0.26, 0.24, 420, 0)
                    paste(im, r, 689, 103)
                    capret(d, 684, 98, 511, 490, "#7c847a")
                    stamp(d, 695, 111, "EXPORTED FILE   /   MODEL.PLY", INK)
                footer(d, INK, t, "OFFLINE 3D SCANNING")
        else:
            tt = t - 30.7
            im.paste(BLACK, (0, 0, *im.size))
            progress = ease(tt / 0.85)
            for j in range(8):
                r = 114 + 40 * j + tt * 7
                col = [
                    "#26352b",
                    "#233025",
                    "#202c24",
                    "#1e2822",
                    "#1b251e",
                    "#1a221e",
                    "#18211c",
                    "#171f1b",
                ][j]
                d.ellipse(
                    box((975 - r, 330 - r, 975 + r, 330 + r)), outline=col, width=k(1)
                )
            logo(d, 941, 332, 2.5 + 0.09 * progress, GREEN)
            top(d, 6, "PHOTORENDER", GREEN)
            txt(d, 41, 246 + (1 - progress) * 19, "PhotoRender", 83, PAPER, HEAVY)
            txt(d, 48, 372, "Offline 3D scanning for Android.", 26, "#b5c1b6", REG)
            ln(d, (48, 482, 48 + 242 * progress, 482), GREEN, 3)
            txt(d, 48, 505, "photorender.samilososami.com", 19, GREEN, MONO)
            footer(d, GREY, t, "END OF FIELD STUDY 01")
        return im


def main():
    global S
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("--fixture", type=Path, default=ROOT / "tests/qa/pottery")
    a.add_argument(
        "--model",
        type=Path,
        help="Actual reconstructed ASCII PLY, never the truth mesh",
    )
    a.add_argument(
        "--room-model",
        type=Path,
        help="Additional actual Android room PLY with matching result.json, shown at 22.8–25.5s",
    )
    a.add_argument(
        "--result",
        type=Path,
        help="Validate against Android result.json for the selected mesh",
    )
    a.add_argument("--screen", type=Path, help="Actual clean emulator screenshot")
    a.add_argument(
        "--second-screen",
        type=Path,
        help="Optional second real screenshot cut at 27.65 s",
    )
    a.add_argument(
        "--viewer-video",
        type=Path,
        help="Short genuine Android emulator viewer recording, cut after library screenshot",
    )
    a.add_argument(
        "--video-offset",
        type=float,
        default=0,
        help="Seconds to trim before the selected actual viewer action",
    )
    a.add_argument("--start", type=float, default=0)
    a.add_argument("--end", type=float, default=35)
    a.add_argument("--scale", type=float, default=1.5)
    a.add_argument("--fps", type=int, default=30)
    a.add_argument("--stills", action="store_true")
    a.add_argument(
        "--output", type=Path, default=BASE / "renders/PhotoRender-Field-Study-01.mp4"
    )
    args = a.parse_args()
    S = args.scale
    film = Film(args)
    q = film.q
    if args.stills:
        ts = [1.6, 6.6, 14.4, 18.3, 22.0, 24.2, 28.0, 33.2]
        ss = []
        for t in ts:
            if not args.start <= t < args.end:
                continue
            im = film.frame(t)
            im.save(q / ("still-%04d.jpg" % round(t * 10)), quality=94)
            ss.append(im.resize((448, 252), R.LANCZOS))
        sheet = Image.new("RGB", (896, 252 * ((len(ss) + 1) // 2)), BLACK)
        for i, img in enumerate(ss):
            sheet.paste(img, ((i % 2) * 448, (i // 2) * 252))
        sheet.save(q / "contact-sheet.jpg", quality=94)
        return
    if args.end > 11.5 and args.model is None:
        a.error("full movie requires --model")
    args.output.parent.mkdir(exist_ok=True, parents=True)
    out = args.output.with_suffix(".partial.mp4")
    cmd = [
        "ffmpeg",
        "-hide_banner",
        "-loglevel",
        "error",
        "-y",
        "-threads",
        "1",
        "-filter_threads",
        "1",
        "-f",
        "rawvideo",
        "-pix_fmt",
        "rgb24",
        "-s",
        f"{k(1280)}x{k(720)}",
        "-r",
        str(args.fps),
        "-i",
        "pipe:0",
        "-an",
        "-c:v",
        "libx264",
        "-preset",
        "veryfast",
        "-crf",
        "18",
        "-threads",
        "2",
        "-pix_fmt",
        "yuv420p",
        "-movflags",
        "+faststart",
        str(out),
    ]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    try:
        for i in range(round((args.end - args.start) * args.fps)):
            proc.stdin.write(film.frame(args.start + i / args.fps).tobytes())
        proc.stdin.close()
        code = proc.wait()
        if code != 0:
            raise RuntimeError("ffmpeg exit " + str(code))
        out.replace(args.output)
        print(args.output, flush=True)
    finally:
        if proc.poll() is None:
            proc.terminate()
            proc.wait()


if __name__ == "__main__":
    main()
