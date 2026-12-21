"""Frame-order manifest, local AVC/AAC encodes and independent decoded checks."""

from fractions import Fraction
import hashlib
import json
import os
import subprocess
import numpy as np
from PIL import Image
from .timeline import require, sample_at
from .sound import run


def source_file(e, sh, f, cache):
    local = f - sh["start"]
    if sh["source"] is not None:
        sf = sh["source"] + local
        base = e["label"] if sh["key"] == "cross-05" else "A"
        return cache / base / f"{sf:04}.png"
    return cache / sh["key"] / f"{local // 2 * 2:04}.png"


def video(frames, out, rate, audio=None):
    args = [
        "ffmpeg",
        "-nostdin",
        "-v",
        "error",
        "-y",
        "-framerate",
        str(rate),
        "-i",
        str(frames / "%05d.png"),
    ]
    if audio:
        args += [
            "-i",
            str(audio),
            "-map",
            "0:v:0",
            "-map",
            "1:a:0",
            "-c:a",
            "aac",
            "-b:a",
            "192k",
            "-ar",
            "48000",
            "-ac",
            "2",
        ]
    else:
        args += ["-map", "0:v:0", "-an"]
    run(
        args
        + [
            "-c:v",
            "libx264",
            "-threads",
            "3",
            "-preset",
            "fast",
            "-crf",
            "16",
            "-pix_fmt",
            "yuv420p",
            "-g",
            "24",
            "-map_metadata",
            "-1",
            "-movflags",
            "+faststart",
            out,
        ]
    )


def vtt(edit):
    rate = Fraction(*edit["fps"])

    def stamp(f):
        ms = round(f * 1000 / rate)
        s, m = divmod(ms, 1000)
        h, s = divmod(s, 3600)
        mi, s = divmod(s, 60)
        return f"{h:02}:{mi:02}:{s:02}.{m:03}"

    return "WEBVTT\n\n" + "".join(
        f"{stamp(c['start'])} --> {stamp(c['end'])}\n{c['speaker']}: {c['text']}\n\n"
        for c in edit["captions"]
    )


def link(target, path):
    if not path.exists():
        os.link(target, path)


def render_edit(ed, cache, media, audio, frames):
    rate = Fraction(*ed["fps"])
    label = ed["label"]
    frames.mkdir()
    for sh in ed["shots"]:
        for f in range(sh["start"], sh["end"]):
            link(source_file(ed, sh, f, cache), frames / f"{f:05}.png")
    video(frames, media / (label + ".mp4"), rate, audio / "mix.wav")
    (media / (label + ".vtt")).write_text(vtt(ed))
    for track in ("effects", "ambience", "dialogue"):
        run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-y",
                "-i",
                audio / (track + ".wav"),
                "-map_metadata",
                "-1",
                "-c:a",
                "aac",
                "-b:a",
                "128k",
                media / f"{label}-{track}.m4a",
            ]
        )
    for p in ed["panels"]:
        sh = next(s for s in ed["shots"] if s["id"] == p["shot"])
        source = source_file(ed, sh, p["frame"], cache)
        identity = hashlib.sha256(source.read_bytes()).hexdigest()[:20]
        dest = media / (identity + ".png")
        link(source, dest)
        p["image"] = dest.name


def probe(path):
    return json.loads(
        subprocess.check_output(
            [
                "ffprobe",
                "-v",
                "error",
                "-show_streams",
                "-show_format",
                "-of",
                "json",
                path,
            ]
        )
    )


def decode(path):
    return subprocess.Popen(
        [
            "ffmpeg",
            "-v",
            "error",
            "-i",
            path,
            "-map",
            "0:v:0",
            "-f",
            "rawvideo",
            "-pix_fmt",
            "rgb24",
            "-",
        ],
        stdout=subprocess.PIPE,
    )


def contrast(rgb, mask):
    v = rgb.astype(float) / 255
    v = np.where(v <= 0.04045, v / 12.92, ((v + 0.055) / 1.055) ** 2.4)
    edges = []
    for axis in (0, 1):
        for step in (-1, 1):
            adj = np.roll(mask, step, axis=axis) & ~mask
            edges.append(v[adj])
    return float(
        np.linalg.norm(v[mask].mean(axis=0) - np.concatenate(edges).mean(axis=0))
    )


def inspect(edit, movie, frames, maskfile):
    streams = probe(movie)["streams"]
    require(
        [s["codec_type"] for s in streams] == ["video", "audio"], "Unexpected tracks"
    )
    v, a = streams
    rate = Fraction(*edit["fps"])
    n = edit["frames"]
    clue = edit["ranges"]["crossing"] + edit["clue"]
    br = edit["ranges"]["1"]["end"]
    require(
        int(v["nb_frames"]) == n
        and v["codec_name"] == "h264"
        and (v["width"], v["height"]) == (640, 360),
        "Unexpected picture format",
    )
    require(
        a["codec_name"] == "aac" and a["sample_rate"] == "48000" and a["channels"] == 2,
        "Unexpected audio format",
    )
    require(
        abs(Fraction(a["duration_ts"]) * Fraction(a["time_base"]) - n / rate)
        <= 1 / rate
        and Fraction(v["duration_ts"]) * Fraction(v["time_base"]) == n / rate,
        "Presentation drift",
    )
    # Decode the samples, too. AAC can return padding at the tail.
    pcm = subprocess.check_output(
        ["ffmpeg", "-v", "error", "-i", movie, "-map", "0:a:0", "-f", "s16le", "-"]
    )
    samples = np.frombuffer(pcm, dtype="<i2").reshape(-1, 2)
    require(
        abs(len(samples) - sample_at(n, rate)) <= max(1024, sample_at(1, rate))
        and np.max(np.abs(samples.astype(int))) > 100,
        "Empty or drifting mix",
    )
    p = decode(movie)
    keys = {0, clue, br - 1, br, n - 1}
    bound = {s["start"] for s in edit["shots"][1:]}
    report = {}
    worst = 0.0
    checks = {}
    prior = None
    prevref = None
    try:
        for f in range(n):
            buf = p.stdout.read(640 * 360 * 3)
            require(len(buf) == 640 * 360 * 3, "Missing decoded frame")
            img = np.frombuffer(buf, np.uint8).reshape(360, 640, 3)
            require(img.max() > 40 and img.std() > 4, "Unexpected black frame")
            refpath = frames / f"{f:05}.png"
            ref = np.asarray(Image.open(refpath).convert("RGB"))
            mae = float(np.abs(ref.astype(np.int16) - img).mean())
            worst = max(worst, mae)
            require(mae < 5, "Decoded picture differs from its ordered source frame")
            if f in keys or f in bound or f + 1 in bound:
                if f in keys:
                    checks[str(f)] = hashlib.sha256(buf).hexdigest()
                if f in bound and prior == hashlib.sha256(buf).digest():
                    require(
                        prevref == refpath.read_bytes(),
                        "Duplicated picture at an edit boundary",
                    )
                prevref = refpath.read_bytes()
                if f == clue:
                    report["decodedClothSeparation"] = contrast(
                        img, np.asarray(Image.open(maskfile)) > 0
                    )
            prior = hashlib.sha256(buf).digest() if f + 1 in bound else None
        require(not p.stdout.read(1) and p.wait() == 0, "Extra frame or decode failure")
    finally:
        p.stdout.close()
        if p.poll() is None:
            p.kill()
    return dict(
        **report,
        frames=n,
        seconds=float(n / rate),
        decodedStereoSamples=len(samples),
        referenceFrames=checks,
        maxReferenceMAE=worst,
        peak=int(np.max(np.abs(samples.astype(int)))),
    )
