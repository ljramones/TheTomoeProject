"""Read local MP4s into timestamped frame views. ffmpeg output is restricted to raw decoded samples."""

import hashlib
import json
from pathlib import Path
import subprocess
from fractions import Fraction
from PIL import Image
from .spec import require, technical


def run(args):
    proc = subprocess.run(
        args, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=120
    )
    require(proc.returncode == 0, "Local media could not be decoded")
    return proc.stdout


def mov(path):
    return [
        "-protocol_whitelist",
        "file,pipe",
        "-f",
        "mov",
        "-enable_drefs",
        "0",
        "-use_absolute_path",
        "0",
        "-i",
        str(path),
    ]


def inspect(path, expected, silent):
    with path.open("rb") as f:
        require(f.read(12)[4:8] == b"ftyp", "Unrecognized local MP4")
    streams = json.loads(
        run(["ffprobe", "-v", "error", *mov(path), "-show_streams", "-of", "json"])
    )["streams"]
    videos = [s for s in streams if s["codec_type"] == "video"]
    require(len(videos) == 1, "Unexpected number of video streams")
    v = videos[0]
    require(
        0 < v["width"] <= 4096
        and 0 < v["height"] <= 2304
        and v["codec_name"] == "h264",
        "Unsupported local picture",
    )
    require(int(v.get("nb_frames", 0)) == expected, "Wrong or unavailable frame count")
    decoded = json.loads(
        run(
            [
                "ffprobe",
                "-v",
                "error",
                *mov(path),
                "-select_streams",
                "v:0",
                "-show_frames",
                "-show_entries",
                "frame=pts",
                "-of",
                "json",
            ]
        )
    )["frames"]
    pts = [int(f["pts"]) for f in decoded]
    test = technical(streams, pts, expected, silent)
    return streams, pts, test


def frames(path, start, end, w, h):
    # trim selects display positions without altering pixels or synthesizing frames.
    command = [
        "ffmpeg",
        "-nostdin",
        "-v",
        "error",
        *mov(path),
        "-map",
        "0:v:0",
        "-vf",
        f"trim=start_frame={start}:end_frame={end}",
        "-fps_mode",
        "passthrough",
        "-threads",
        "1",
        "-pix_fmt",
        "rgb24",
        "-f",
        "rawvideo",
        "pipe:1",
    ]
    with subprocess.Popen(
        command, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL
    ) as proc:
        try:
            for n in range(start, end):
                rgb = proc.stdout.read(3 * w * h)
                require(len(rgb) == 3 * w * h, "Truncated decoded picture")
                yield n, rgb
            require(
                not proc.stdout.read(1) and proc.wait(timeout=30) == 0,
                "Unexpected decoded picture count",
            )
        finally:
            if proc.poll() is None:
                proc.kill()


def verify_archived_samples(path, samples, width, height):
    positions = sorted(int(k) for k in samples)
    require(bool(positions), "014 has no decoded edition anchors")
    selected = "+".join(f"eq(n,{n})" for n in positions)
    rgb = run(
        [
            "ffmpeg",
            "-nostdin",
            "-v",
            "error",
            *mov(path),
            "-map",
            "0:v:0",
            "-vf",
            "select='" + selected + "'",
            "-fps_mode",
            "passthrough",
            "-threads",
            "1",
            "-pix_fmt",
            "rgb24",
            "-f",
            "rawvideo",
            "pipe:1",
        ]
    )
    stride = width * height * 3
    require(len(rgb) == len(positions) * stride, "Missing 014 decoded edition anchors")
    for i, n in enumerate(positions):
        require(
            hashlib.sha256(rgb[i * stride : (i + 1) * stride]).hexdigest()
            == samples[str(n)],
            "Cut A differs from an archived decoded anchor",
        )


def save_frame(path, rgb, width, height):
    Image.frombytes("RGB", (width, height), rgb).save(path, "PNG")


def audio(path, streams, end):
    a = next(s for s in streams if s["codec_type"] == "audio")
    require(
        a["sample_rate"] == "48000"
        and a["channels"] == 2
        and Fraction(a["duration_ts"]) * Fraction(a["time_base"]) == Fraction(end, 24)
        and int(a["start_pts"]) == 0,
        "Original mix presentation differs",
    )
    packets = json.loads(
        run(
            [
                "ffprobe",
                "-v",
                "error",
                *mov(path),
                "-select_streams",
                "a:0",
                "-read_intervals",
                "%+#1",
                "-show_packets",
                "-of",
                "json",
            ]
        )
    )["packets"]
    first = packets[0]
    skip = sum(int(d.get("skip_samples", 0)) for d in first.get("side_data_list", []))
    require(
        int(first["pts"]) * Fraction(a["time_base"]) + Fraction(skip, 48000) == 0,
        "AAC priming is unresolved",
    )
    raw = run(
        [
            "ffmpeg",
            "-nostdin",
            "-v",
            "error",
            *mov(path),
            "-map",
            "0:a:0",
            "-f",
            "s16le",
            "pipe:1",
        ]
    )
    padding = len(raw) // 4 - end * 2000
    require(0 <= padding <= 1024, "Unexpected decoded AAC tail")
    window = raw[1416000 * 4 : 1560000 * 4]
    require(len(window) == 144000 * 4, "Incomplete stereo window")
    return dict(
        sampleRange=[1416000, 1560000],
        perChannel=144000,
        channels=2,
        rate=48000,
        priming=skip,
        tail=padding,
        digest=hashlib.sha256(window).hexdigest(),
    )


def stored(path):
    return json.loads(Path(path).read_bytes())
