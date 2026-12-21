"""Prepare, screen and verify the invented ferry animatics without a service or server."""

import argparse
import importlib.util
import json
import os
from pathlib import Path
from fractions import Fraction
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
STORE = ROOT / "workfiles/storyboards"
CURRENT = STORE / "current"
ASSETS = ROOT / "src/main/resources/tomoe/storyboard"
JAR = ROOT / "target/tomoe.jar"


def local_python():
    if all(importlib.util.find_spec(n) for n in ("PIL", "numpy")):
        return
    for name in ["python3.14", "python3.13", "python3.12", "python3.11"]:
        p = shutil.which(name)
        if (
            p
            and subprocess.run(
                [p, "-c", "import PIL,numpy"], capture_output=True
            ).returncode
            == 0
        ):
            os.execv(p, [p, "-B", __file__, *sys.argv[1:]])
    raise SystemExit(
        "An installed Python with Pillow and NumPy is required for the print board and offline sound."
    )


local_python()
from animatic.timeline import (
    build,
    boundary,
    edit_issues,
    fingerprint,
    pins,
    read,
    require,
    write,
)
from animatic.timeline import validate_handoff
from animatic.sound import run, tracks
from animatic.media import (
    video,
    render_edit,
    link,
    inspect,
    probe,
    contrast,
)
from animatic.board import print_board


def source(r):
    rel = read(r / "private/source.json")["relative"]
    s = (r / rel).resolve(strict=True)
    require(
        s.is_relative_to((ROOT / "workfiles/direction-013").resolve()),
        "Expected a local synthetic direction workspace",
    )
    return s


def validate(r):
    s = source(r)
    p = read(r / "private/authority.json")
    require(
        p == pins(s),
        "A source revision, grant or handoff changed; prepare a new edition",
    )
    return s


def direction(op, s, d):
    run(
        ["java", "-Xmx512m", "-jar", JAR, "direction", op, s, d],
        stdout=subprocess.DEVNULL,
    )


def java(cls, *args):
    run(
        [
            "java",
            "-Djava.awt.headless=true",
            "-Xmx900m",
            "-cp",
            JAR,
            "tomoe.direction." + cls,
            *args,
        ]
    )


def restricted(r, edition):
    require(
        edition == "A",
        "Only the unedited A-03 reviewed frame has permission for this preview",
    )
    s = validate(r)
    with tempfile.TemporaryDirectory(dir=r / "private") as tmp:
        tmp = Path(tmp)
        packet = tmp / "approved"
        direction("release", s, packet)
        require(
            {p.name for p in packet.iterdir()}
            == {"clue.png", "index.html", "shot.json"},
            "Unexpected release contents",
        )
        # The 013 grant covers a reviewed still. Never take another frame or sound from the private movie.
        d = tmp / "sample"
        d.mkdir()
        run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-y",
                "-loop",
                "1",
                "-framerate",
                "24",
                "-i",
                packet / "clue.png",
                "-frames:v",
                "24",
                "-map",
                "0:v:0",
                "-an",
                "-c:v",
                "libx264",
                "-crf",
                "16",
                "-pix_fmt",
                "yuv420p",
                "-map_metadata",
                "-1",
                d / "study.mp4",
            ]
        )
        info = probe(d / "study.mp4")
        require(
            [x["codec_type"] for x in info["streams"]] == ["video"]
            and int(info["streams"][0]["nb_frames"]) == 24,
            "Unexpected restricted tracks",
        )
        allowed = {
            "major_brand",
            "minor_version",
            "compatible_brands",
            "encoder",
            "language",
            "handler_name",
            "vendor_id",
        }
        require(
            set(info["format"].get("tags", {})) <= allowed
            and all(set(x.get("tags", {})) <= allowed for x in info["streams"]),
            "Unexpected restricted metadata",
        )
        (d / "index.html").write_text(
            '<!doctype html><meta charset="utf-8"><title>Recognition study</title><video controls playsinline src="study.mp4" aria-label="Reviewed red-cloth still"></video>'
        )
        dest = r / "restricted" / fingerprint(d / "study.mp4")[:16]
        dest.parent.mkdir(exist_ok=True)
        if not dest.exists():
            d.rename(dest)
    return dest


def planning(editions, designs):
    roles = {d["designRevision"]: d["appearance"] for d in designs}
    used = {}
    for ed in editions.values():
        for sh in ed["shots"]:
            key = sh["key"] + ("-" + ed["label"] if sh["key"] == "cross-05" else "")
            group = used.setdefault(
                key,
                dict(
                    shot=key,
                    frames=sh["end"] - sh["start"],
                    uses=[],
                    referenceRoles=[
                        dict(revision=k, role=roles[k]) for k in sh["refs"]
                    ],
                    entry=sh["entry"],
                    exit=sh["exit"],
                    entryCandidate=sh["source"] if sh["source"] is not None else 0,
                    exitCandidate=(sh["source"] or 0) + sh["end"] - sh["start"] - 1,
                    category="Reusable directed setup"
                    if sh["refs"]
                    else "New footage / provisional key poses",
                    dependencies=sh["blocks"],
                    hold="Local timing proposal only",
                    open="Creative and release decision pending",
                ),
            )
            group["uses"].append([ed["label"], sh["id"]])
    return dict(
        schema="animatic/planning-015.v1",
        uniqueSetups=len(used),
        shots=list(used.values()),
        approvedHolds=[
            "Only the already released A-03 still may be held in the restricted sample."
        ],
    )


def diagnostics(ed, seq, evidence, concealed):
    findings = seq["findings"]
    out = {}
    for f in findings:
        out.setdefault(
            f["mode"],
            dict(
                at=f["start"],
                end=f["end"],
                reason=f["evidence"],
                fix=f["correction"],
                rule=f["rule"],
            ),
        )
    # Exercise actual unreleased names against the permission at the concealed placement.
    from animatic.timeline import identifying_cue

    for channel in ("caption", "audio"):
        require(
            bool(concealed)
            and identifying_cue(concealed[0], concealed)
            and not identifying_cue("Passenger", concealed),
            "Disclosure control changed",
        )
        out["Identifying " + channel] = dict(
            at=seq["clue"],
            reason="An identifying " + channel + " cue precedes the permitted reveal.",
            fix="Use the neutral shot and remove the identifying cue.",
            rule=channel.capitalize() + " disclosure",
        )
    for p in ed["panels"]:
        sh = next(s for s in ed["shots"] if s["id"] == p["shot"])
        if sh["source"] is None:
            continue
        idx = p["frame"] - ed["ranges"]["crossing"]

        def point(f, anch):
            x, y, z = seq["frames"][f]["projection"][anch]
            return (
                [round((x + 1) * 320, 2), round((1 - y) * 180, 2)]
                if z > 0.065
                else None
            )

        target = 4 if sh["key"] in ("cross-02", "cross-04") else 2
        p["guides"] = dict(
            focus=point(idx, target),
            eye=point(idx, 1),
            motion=point(
                min(idx + 12, sh["end"] - ed["ranges"]["crossing"] - 1), target
            ),
        )
    ed["diagnostics"] = out
    ed.update(clue=seq["clue"], firstReadable=evidence[ed["label"]]["firstReadable"])


def studies(r, ed, cache, media):
    rate = Fraction(*ed["fps"])
    clue = ed["clue"]
    span = boundary(1, rate) - 1
    for name, prefix in [("painted", None), ("dark", ""), ("witness", "eye-")]:
        folder = r / "private" / ("study-" + name)
        folder.mkdir()
        for i, f in enumerate(range(clue - span, clue + span + 1)):
            target = (
                cache / "A" / f"{f:04}.png"
                if prefix is None
                else cache / "studies" / f"{prefix}{f:04}.png"
            )
            link(target, folder / f"{i:05}.png")
        video(folder, media / (name + ".mp4"), rate)
    for name in ("witness", "diagnostic"):
        shutil.copyfile(cache / "studies" / (name + ".png"), media / (name + ".png"))
    return [clue - span, clue + span + 1]


def inventory(r):
    p = r / "private"
    return read(p / "manifest.json")["editions"]


def prepare(voices):
    require(JAR.is_file(), "Build the Maven package first")
    STORE.mkdir(parents=True, exist_ok=True)
    r = Path(tempfile.mkdtemp(prefix="screening-", dir=STORE))
    priv = r / "private"
    priv.mkdir()
    web = r / "player"
    web.mkdir()
    media = web / "media"
    media.mkdir()
    prepared = run(
        [sys.executable, "-B", ROOT / "scripts/direction-demo.py"],
        capture_output=True,
        text=True,
    )
    src = Path(prepared.stdout.strip()).resolve(strict=True).parents[1]
    require(
        src.is_relative_to((ROOT / "workfiles/direction-013").resolve()),
        "Unexpected source workspace",
    )
    write(priv / "source.json", dict(relative=os.path.relpath(src, r)))
    write(priv / "authority.json", pins(src))
    cache = priv / "frames"
    cache.mkdir()
    java("AnimaticFrames", src, cache)
    evidence = read(cache / "evidence.json")
    require(
        abs(evidence["painted"]["separation"] - 0.226) < 0.001
        and abs(evidence["dark"]["separation"] - 0.052) < 0.001,
        "013 look control differs",
    )
    seq = read(src / "viewer/sequence.json")["cuts"]
    validate_handoff(read(src / "viewer/014-handoff.json"), seq)
    editions = {}
    script = src / read(src / "binding.json")["screenplay"]
    concealed = read(script / "plan.json")["concealedCues"]
    for key in ("A", "B", "B-short"):
        ed = build(src, evidence, key)
        diagnostics(ed, seq[key[0]], evidence, concealed)
        editions[key] = ed
        require(not edit_issues(ed), "Accepted edit has a missing dependency")
    base = editions["A"]
    jobs = [
        dict(key=sh["key"], scene=sh["scene"], frames=sh["end"] - sh["start"])
        for sh in base["shots"]
        if sh["source"] is None
    ]
    write(priv / "drawings.json", dict(drawingJobs=jobs))
    java("StoryDrawings", priv / "drawings.json", cache)
    evidence["studyRange"] = studies(r, base, cache, media)
    verification = {}
    for label, ed in editions.items():
        wav = priv / ("audio-" + label)
        wav.mkdir()
        tracks(ed, priv, wav, voices)
        frames = priv / ("reel-" + label)
        render_edit(ed, cache, media, wav, frames)
        verification[label] = inspect(
            ed, media / (label + ".mp4"), frames, cache / "studies/cloth-mask.png"
        )
    from PIL import Image
    import numpy as np

    rate = Fraction(*base["fps"])
    lo, hi = evidence["studyRange"]
    mid = base["clue"] - lo
    import wave
    from animatic.timeline import sample_at

    with (
        wave.open(str(priv / "audio-A/mix.wav")) as original,
        wave.open(str(priv / "study.wav"), "wb") as excerpt,
    ):
        excerpt.setparams(original.getparams())
        start = sample_at(base["ranges"]["crossing"] + lo, rate)
        original.setpos(start)
        excerpt.writeframes(original.readframes(sample_at(hi - lo, rate)))
    run(
        [
            "ffmpeg",
            "-v",
            "error",
            "-y",
            "-i",
            priv / "study.wav",
            "-c:a",
            "aac",
            "-b:a",
            "192k",
            media / "study-sound.m4a",
        ]
    )
    mask = np.asarray(Image.open(cache / "studies/cloth-mask.png")) > 0
    for look in ("painted", "dark"):
        rgb = subprocess.check_output(
            [
                "ffmpeg",
                "-v",
                "error",
                "-i",
                media / (look + ".mp4"),
                "-vf",
                f"select=eq(n\\,{mid})",
                "-frames:v",
                "1",
                "-f",
                "rawvideo",
                "-pix_fmt",
                "rgb24",
                "-",
            ]
        )
        evidence[look]["decodedStudySeparation"] = contrast(
            np.frombuffer(rgb, np.uint8).reshape(360, 640, 3), mask
        )
    require(
        evidence["painted"]["decodedStudySeparation"]
        > evidence["dark"]["decodedStudySeparation"],
        "Decoded look comparison needs review",
    )
    write(priv / "verification.json", verification)
    sourcebook = read(src / "viewer/014-handoff.json")
    archive = dict(
        schema="animatic/edit.v1",
        editions=editions,
        sourceHandoff=sourcebook,
        checks=evidence,
        authority="authority.json",
        review="Private adaptation timing and poses",
    )
    write(priv / "manifest.json", archive)
    write(priv / "015-planning.json", planning(editions, seq["A"]["designs"]))
    # Only display fields and original invented media enter the operator player. The archive stays adjacent.
    display = dict(
        editions=editions,
        checks=evidence,
        verification={
            k: {x: v for x, v in item.items() if x != "referenceFrames"}
            for k, item in verification.items()
        },
    )
    identity = fingerprint(priv / "manifest.json")
    display["id"] = identity
    write(priv / "edition.json", dict(id=identity))
    (web / "screening.js").write_text(
        "window.screening="
        + json.dumps(display, ensure_ascii=True, separators=(",", ":"))
        + ";"
    )
    for path in ASSETS.iterdir():
        if path.is_file():
            shutil.copyfile(path, web / path.name)
    print_board(editions, media, web)
    restricted(r, "A")
    from animatic.delivery import audit

    write(priv / "delivery.json", audit(r, src, editions))
    linkname = STORE / (".latest-" + r.name)
    linkname.symlink_to(r.name)
    linkname.replace(CURRENT)
    return r


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument(
        "action",
        nargs="?",
        default="prepare",
        choices=["prepare", "open", "verify", "revise", "export", "restricted"],
    )
    p.add_argument("--edition", choices=["A", "B", "B-short"], default="A")
    p.add_argument(
        "--draft", type=Path, help="Portable revision downloaded from the player"
    )
    p.add_argument(
        "--voices", type=Path, help="Optional folder containing say.wav and ask.wav"
    )
    p.add_argument(
        "--against",
        type=Path,
        help="Second fresh workspace for decoded replay comparison",
    )
    p.add_argument("--open", action="store_true")
    p.add_argument("--workspace", type=Path, default=CURRENT)
    a = p.parse_args()
    os.umask(0o077)
    if a.action == "prepare":
        r = prepare(a.voices)
    else:
        r = a.workspace.resolve(strict=True)
        require(r.is_relative_to(STORE.resolve()), "Select a local screening workspace")
        if a.action in ("verify", "revise", "export", "restricted"):
            validate(r)
        if a.action == "restricted":
            require(a.draft is None, "An edited revision needs its own permission")
            print(restricted(r, a.edition) / "index.html")
        if a.action == "verify":
            for label, ed in inventory(r).items():
                actual = inspect(
                    ed,
                    r / "player/media" / (label + ".mp4"),
                    r / "private" / ("reel-" + label),
                    r / "private/frames/studies/cloth-mask.png",
                )
                require(
                    actual == read(r / "private/verification.json")[label],
                    "Decoded verification changed",
                )
            from animatic.delivery import audit

            audit(r, source(r), inventory(r))
            if a.against:
                other = a.against.resolve(strict=True)
                require(
                    other.is_relative_to(STORE.resolve()) and other != r,
                    "Select a distinct local replay",
                )
                validate(other)
                require(
                    inventory(r) == inventory(other),
                    "Edit decisions differ across builds",
                )
                previous = read(other / "private/verification.json")
                for cut, report in read(r / "private/verification.json").items():
                    require(
                        report["referenceFrames"] == previous[cut]["referenceFrames"],
                        "Decoded replay references differ",
                    )
                print(
                    "Two independent builds have identical edit decisions and decoded reference frames."
                )
            print("All three movies decoded and matched their edit manifests.")
        if a.action in ("export", "revise"):
            from animatic.revision import save_revision

            print(save_revision(r, a.edition, a.draft, a.action == "export"))
    print(r / "player/index.html")
    if a.open or a.action == "open":
        run(["open", r / "player/index.html"])


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError) as e:
        raise SystemExit(str(e))
