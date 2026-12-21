"""Reproducible offline temp sound, placed on absolute 48 kHz sample boundaries."""

from pathlib import Path
import hashlib
import subprocess
import shutil
import wave
from fractions import Fraction
import numpy as np
from .timeline import sample_at, require

SR = 48000


def run(args, **opts):
    return subprocess.run([str(x) for x in args], check=True, **opts)


def voice(cache, key, text, speaker, imported=None):
    keyhash = hashlib.sha256(text.encode()).hexdigest()[:12]
    wav = cache / (key + "-" + keyhash + ".wav")
    if not wav.exists():
        source = Path(imported) / f"{key}.wav" if imported else None
        if source and not source.is_file():
            raise ValueError("Imported read needs one WAV per spoken block")
        if not source and shutil.which("say"):
            source = cache / (key + ".aiff")
            proc = subprocess.run(
                [
                    "say",
                    "-v",
                    "Samantha" if speaker == "NIA" else "Daniel",
                    "-r",
                    "155",
                    "-o",
                    str(source),
                    text,
                ],
                capture_output=True,
            )
            if proc.returncode or not source.exists():
                source = None
        if not source:
            return None
        result = subprocess.run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-y",
                "-i",
                str(source),
                "-ar",
                "48000",
                "-ac",
                "1",
                "-c:a",
                "pcm_s16le",
                str(wav),
            ],
            capture_output=True,
        )
        if result.returncode:
            return None
    with wave.open(str(wav)) as r:
        a = (
            np.frombuffer(r.readframes(r.getnframes()), dtype="<i2").astype(float)
            / 32768
        )
    if not len(a) or np.max(np.abs(a)) < 0.001:
        return None
    return a


def effect(kind, dur):
    t = np.arange(int(dur * SR)) / SR
    rng = np.random.default_rng(
        {"wood": 17, "oar": 10, "cup": 24, "breath": 13, "steps": 38, "cloth": 43}[kind]
    )
    if kind in ("oar", "cup", "wood", "steps"):
        base = {"wood": 118, "steps": 74, "oar": 580, "cup": 858}[kind]
        env = np.exp(-t * (7 if kind == "cup" else 13))
        return (
            0.22
            * env
            * (
                np.sin(
                    2
                    * np.pi
                    * (base * t + (0.8 if kind == "oar" else 0.13) * np.sin(38 * t))
                )
                + 0.32 * np.sin(2 * np.pi * base * 2.74 * t)
            )
        )
    noise = rng.standard_normal(len(t))
    sm = np.convolve(noise, np.ones(21) / 21, mode="same")
    return sm * np.sin(np.pi * np.arange(len(t)) / len(t)) ** 2 * 0.2


def pcm(p, a):
    with wave.open(str(p), "wb") as w:
        w.setparams((2, 2, SR, 0, "NONE", ""))
        w.writeframes(np.round(a * 32767).astype("<i2").tobytes())


def tracks(edit, cache, out, imported=None):
    rate = Fraction(*edit["fps"])
    position = lambda f: sample_at(f, rate)
    n = position(edit["frames"])
    fx = np.zeros((n, 2), dtype=np.float32)
    speech = np.zeros_like(fx)
    room = np.zeros_like(fx)
    cues = []
    captions = []
    voices = []
    effects = {
        "hook": [("wood", 0.63)],
        "fold": [("cloth", 0.36)],
        "peg": [("wood", 0.35)],
        "latch": [("wood", 0.7)],
        "rope": [("wood", 0.4)],
        "oar": [("oar", 0.13), ("oar", 0.22), ("oar", 0.31), ("oar", 0.73)],
        "breath": [("breath", 0.26)],
        "lastA": [("oar", 0.1)],
        "cup": [("cup", 0.18)],
        "still": [("cup", 0.06)],
        "step": [("steps", 0.17), ("steps", 0.44)],
        "door": [("wood", 0.36)],
    }
    for b in edit["blocks"]:
        key = b["id"]
        lo, hi = b["start"], b["end"]
        i, j = position(lo), position(hi)
        t = np.arange(i, j) / SR
        water = b["scene"] in ("crossing", "dawn")
        level = 0.022 if water else 0.009
        for ch in (0, 1):
            room[i:j, ch] = (
                level
                * (
                    np.sin(2 * np.pi * t * 43.1 + ch * 0.3)
                    + 0.6 * np.sin(2 * np.pi * t * 79.6 + np.sin(t * 1.9) + ch * 0.8)
                )
                * (0.6 + 0.3 * np.sin(t * 0.8))
            )
        fade = min(600, (j - i) // 2)
        room[i : i + fade] *= np.linspace(0, 1, fade)[:, None]
        room[j - fade : j] *= np.linspace(1, 0, fade)[:, None]
        cues.append(
            dict(
                track="ambience",
                block=key,
                start=lo,
                end=hi,
                label="Water and bank" if water else "Room tone",
            )
        )
        for kind, at in effects.get(key, []):
            f = lo + round((hi - lo) * at)
            p = position(f)
            sig = effect(kind, min(0.85, (j - p) / SR))
            fx[p : p + len(sig)] += sig[:, None] * [0.82, 1]
            cues.append(
                dict(
                    track="effects",
                    block=key,
                    start=f,
                    end=min(hi, f + round(len(sig) * float(rate) / SR)),
                    label=kind,
                )
            )
        if key == "lastB" or key == "still":
            cues.append(
                dict(
                    track="silence",
                    block=key,
                    start=lo,
                    end=hi,
                    label="Oar silent; water continues"
                    if key == "lastB"
                    else "No speech after the line",
                )
            )
        if b["cue"] not in ("action", "sound"):
            f = lo + round(float(rate) * 0.3)
            p = position(f)
            sig = voice(cache, key, b["text"], b["cue"], imported)
            length = (
                len(sig)
                if sig is not None
                else round((hi - lo) * 0.57 / float(rate) * SR)
            )
            require(
                p + length + SR * 0.12 <= j,
                "Spoken line crosses its boundary; supply a new reading",
            )
            if sig is not None:
                speech[p : p + length] += sig[:, None] * (
                    0.50 / max(0.01, np.max(abs(sig)))
                )
            end = f + int(np.ceil(length * float(rate) / SR))
            captions.append(
                dict(
                    block=key,
                    start=f,
                    end=min(hi, end + 3),
                    text=b["text"],
                    speaker=b["cue"],
                )
            )
            cues.append(
                dict(track="dialogue", block=key, start=f, end=end, label=b["cue"])
            )
            voices.append(
                "Imported recording"
                if imported
                else "Local scratch voice"
                if sig is not None
                else "Timed caption only"
            )
    mix = room + fx + speech
    require(np.max(abs(mix)) < 0.98, "Mix clips")
    for key, data in [
        ("ambience", room),
        ("effects", fx),
        ("dialogue", speech),
        ("mix", mix),
    ]:
        pcm(out / (key + ".wav"), data)
    edit.update(
        cues=cues, captions=captions, voice=voices, peak=float(np.max(abs(mix)))
    )
