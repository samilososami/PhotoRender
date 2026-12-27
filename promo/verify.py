#!/usr/bin/env python3
"""Check the encoded launch film, not just the source frames or container header."""

from pathlib import Path
import argparse, subprocess, json
from PIL import Image, ImageDraw
import numpy as np


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("movie", type=Path)
    a.add_argument("--out", type=Path, default=Path(__file__).parent / "renders")
    opt = a.parse_args()
    opt.out.mkdir(exist_ok=True, parents=True)
    m = opt.movie

    def cmd(c):
        return subprocess.check_output(c)

    probes = json.loads(
        cmd(
            [
                "ffprobe",
                "-v",
                "error",
                "-show_streams",
                "-show_format",
                "-of",
                "json",
                str(m),
            ]
        )
    )
    v = next(s for s in probes["streams"] if s["codec_type"] == "video")
    audio = [s["codec_name"] for s in probes["streams"] if s["codec_type"] == "audio"]
    if (v["width"], v["height"], v["codec_name"], v["avg_frame_rate"]) != (
        1920,
        1080,
        "h264",
        "30/1",
    ):
        raise ValueError("Unexpected video format")
    ts = np.array(
        [
            float(i["best_effort_timestamp_time"])
            for i in json.loads(
                cmd(
                    [
                        "ffprobe",
                        "-threads",
                        "1",
                        "-v",
                        "error",
                        "-select_streams",
                        "v:0",
                        "-show_frames",
                        "-show_entries",
                        "frame=best_effort_timestamp_time",
                        "-of",
                        "json",
                        str(m),
                    ]
                )
            )["frames"]
        ]
    )
    delta = np.diff(ts)
    if len(ts) != 1050 or abs(ts[0]) > 1e-5 or np.max(abs(delta - 1 / 30)) > 2e-6:
        raise ValueError("Timing discontinuity")
    raw = cmd(
        [
            "ffmpeg",
            "-v",
            "error",
            "-threads",
            "1",
            "-filter_threads",
            "1",
            "-i",
            str(m),
            "-an",
            "-vf",
            "scale=96:54",
            "-vcodec",
            "rawvideo",
            "-pix_fmt",
            "rgb24",
            "-f",
            "rawvideo",
            "pipe:1",
        ]
    )
    frames = np.frombuffer(raw, "u1").reshape(-1, 54, 96, 3)
    luma = frames.mean(axis=(1, 2, 3))
    if len(frames) != 1050 or luma.min() < 8:
        raise ValueError("Unexpected blank or undecodable frames")
    out = opt.out / (m.stem + "-decoded.jpg")
    sheet = Image.new("RGB", (1280, 2 * 201), (16, 22, 20))
    d = ImageDraw.Draw(sheet)
    for i, (name, t) in enumerate(
        [
            ("01 SUBJECT", 2.2),
            ("02 CAPTURE", 8.0),
            ("03 RECONSTRUCT", 14.8),
            ("04 INSPECT", 22.0),
            ("04 ROOM", 24.2),
            ("05 LIBRARY", 26.4),
            ("05 VIEWER", 29.0),
            ("06 PHOTORENDER", 33.3),
        ]
    ):
        b = cmd(
            [
                "ffmpeg",
                "-hide_banner",
                "-v",
                "error",
                "-threads",
                "1",
                "-filter_threads",
                "1",
                "-ss",
                str(t),
                "-i",
                str(m),
                "-frames:v",
                "1",
                "-vf",
                "scale=320:180",
                "-an",
                "-vcodec",
                "rawvideo",
                "-pix_fmt",
                "rgb24",
                "-f",
                "rawvideo",
                "pipe:1",
            ]
        )
        im = Image.frombytes("RGB", (320, 180), b)
        x = i % 4 * 320
        y = i // 4 * 201
        sheet.paste(im, (x, y))
        d.text((x + 4, y + 183), f"{name}    /    {t:.1f} s", fill=(207, 235, 174))
    sheet.save(out, quality=95)
    report = dict(
        file=m.name,
        codec=v["codec_name"],
        width=v["width"],
        height=v["height"],
        durationSeconds=float(v["duration"]),
        decodedFrames=len(frames),
        framerate=v["avg_frame_rate"],
        minimumFrameBrightness=float(luma.min()),
        audioStreams=audio,
        maximumFrameStepSeconds=float(delta.max()),
        minimumFrameStepSeconds=float(delta.min()),
    )
    print(json.dumps(report, indent=2))
    (opt.out / (m.stem + "-verification.json")).write_text(
        json.dumps(report, indent=2) + "\n"
    )


if __name__ == "__main__":
    main()
