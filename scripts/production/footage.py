"""Media receipts, scoped replacement, synthetic model evidence and 014 frame mapping."""

import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import wave
from fractions import Fraction
from pathlib import Path
from .model import read, dump, need, identity, filehash
from animatic.timeline import sample_at
from animatic.media import probe


def ff(*args, output=False):
    cmd = ["ffmpeg", "-nostdin", "-v", "error", "-y", *map(str, args)]
    return subprocess.run(
        cmd,
        check=True,
        stdout=subprocess.PIPE if output else subprocess.DEVNULL,
        timeout=180,
    ).stdout


def clip(movie, start, length, rate, out):
    ff(
        "-i",
        movie,
        "-vf",
        f"trim=start_frame={start}:end_frame={start + length},setpts=PTS-STARTPTS",
        "-af",
        f"atrim=start_sample={sample_at(start, rate)}:end_sample={sample_at(start + length, rate)},asetpts=PTS-STARTPTS",
        "-c:v",
        "libx264",
        "-pix_fmt",
        "yuv420p",
        "-crf",
        "16",
        "-c:a",
        "aac",
        "-ar",
        "48000",
        "-ac",
        "2",
        "-map_metadata",
        "-1",
        out,
    )


def rail(board):
    private = board / "private"
    manifest = read(private / "manifest.json")
    planning = read(private / "015-planning.json")
    need(
        planning["schema"] == "animatic/planning-015.v1"
        and planning["uniqueSetups"] == len(planning["shots"]),
        "Unsupported or incomplete planning handoff",
    )
    eds = manifest["editions"]
    uses = {(c, s) for p in planning["shots"] for c, s in p["uses"]}
    need(
        len(uses) == sum(len(p["uses"]) for p in planning["shots"])
        and uses == {(c, s["id"]) for c, e in eds.items() for s in e["shots"]},
        "Planning list omits a placement",
    )
    cuts = {}
    all_groups = {}
    frame_cache = {}
    for k, e in eds.items():
        rate = Fraction(*e["fps"])
        movie = board / "player/media" / (k + ".mp4")
        streams = probe(movie)["streams"]
        need(
            int(streams[0]["nb_frames"]) == e["frames"]
            and Fraction(streams[0]["avg_frame_rate"]) == rate
            and streams[1]["sample_rate"] == "48000"
            and streams[1]["channels"] == 2,
            "014 movie and edit differ",
        )
        rows = []
        for s in e["shots"]:
            ref = next(p for p in planning["shots"] if [k, s["id"]] in p["uses"])
            need(
                ref["frames"] == s["end"] - s["start"]
                and set(ref["dependencies"]) == set(s["blocks"]),
                "Planning duration or blocks changed",
            )
            h = hashlib.sha256()
            for i in range(s["start"], s["end"]):
                p = private / ("reel-" + k) / f"{i:05}.png"
                inode = (p.stat().st_dev, p.stat().st_ino)
                if inode not in frame_cache:
                    frame_cache[inode] = filehash(p)
                h.update(frame_cache[inode].encode())
            group = identity(
                [
                    h.hexdigest(),
                    s["refs"],
                    s["blocks"],
                    s["camera"],
                    s["entry"],
                    s["exit"],
                ]
            )[:14]
            all_groups.setdefault(group, []).append([k, s["id"]])
            kind = "blocked" if s["source"] is None else "local rendering/composite"
            reason = (
                "Provisional private poses; external design permission is missing."
                if kind == "blocked"
                else "The directed local picture is available."
            )
            if s["key"] == "cross-03":
                kind = "existing usable take"
                reason = "Six retained proxy seconds after simulated review; remaining shot uses local rendering."
            rows.append(
                dict(
                    **s,
                    asset=group,
                    classification=kind,
                    reason=reason,
                    approval="private planning only"
                    if kind == "blocked"
                    else "local fixture only",
                )
            )
        depart = next(s for s in rows if s["key"] == "cross-05")
        rec = next(s for s in rows if s["key"] == "cross-03")
        clue = e["ranges"]["crossing"] + e["clue"]
        first = e["ranges"]["crossing"] + e["firstReadable"]
        need(
            manifest["checks"][k]["safeFacePixels"] == 0
            and rec["start"] <= first < clue < rec["end"],
            "Visibility control differs",
        )
        cuts[k] = dict(
            frames=e["frames"],
            rate=e["fps"],
            aspect=e["aspect"],
            shots=rows,
            episode=e["ranges"],
            clue=clue,
            first=first,
            clueLocal=clue - rec["start"],
            firstLocal=first - rec["start"],
            breakFrame=e["ranges"]["1"]["end"],
            departure=[depart["start"], depart["end"]],
            cues=e["cues"],
            captions=e["captions"],
        )
    b = cuts["B"]
    short = cuts["B-short"]
    start, stop = short["departure"]
    end = b["departure"][1]
    same = [
        filehash(private / "reel-B" / f"{i:05}.png")
        == filehash(private / "reel-B-short" / f"{i:05}.png")
        for i in range(start, stop)
    ]

    def pcm(cut):
        with wave.open(str(private / ("audio-" + cut) / "mix.wav")) as f:
            f.setpos(sample_at(start, rate))
            return f.readframes(sample_at(stop, rate) - sample_at(start, rate))

    comparison = dict(
        commonStart=start,
        shortEnd=stop,
        longEnd=end,
        extra=[stop, end],
        identicalFrames=sum(same),
        sharedLength=len(same),
        exitMatches=same[-1],
        audioPrefixMatches=pcm("B") == pcm("B-short"),
        handlesVerified=False,
        sourceTravel="014 samples the same ferry motion and camera. The hand lowers to a new exit.",
        transition="Testimony begins at its own episode opening.",
    )
    return dict(
        cuts=cuts,
        groups=all_groups,
        planningSetups=planning["uniqueSetups"],
        comparison=comparison,
        checks=manifest["checks"],
    )


def media_tracks(path, expected):
    need(
        path.is_file()
        and not path.is_symlink()
        and 12 <= path.stat().st_size <= 500_000_000,
        "Invalid local file",
    )
    with path.open("rb") as s:
        need(s.read(12)[4:8] == b"ftyp", "Expected a local MP4 container")

    def inspect(args):
        raw = subprocess.check_output(
            [
                "ffprobe",
                "-v",
                "error",
                "-protocol_whitelist",
                "file,pipe",
                "-f",
                "mov",
                *args,
                "-of",
                "json",
                path,
            ],
            timeout=40,
        )
        need(len(raw) < 4_000_000, "Unexpected media size")
        return json.loads(raw)

    info = inspect(["-show_streams"])
    v = info["streams"][0]
    need(
        len(info["streams"]) == 1
        and v["codec_type"] == "video"
        and v["codec_name"] == "h264"
        and not v["disposition"]["attached_pic"],
        "Unexpected audio or hidden tracks",
    )
    rate = Fraction(*expected["rate"])
    n = expected["frames"]
    need(
        [v["width"], v["height"]] == expected["size"]
        and Fraction(v["avg_frame_rate"]) == rate
        and int(v["nb_frames"]) == n,
        "Take dimensions, frame count or rate differ",
    )
    pts = inspect(
        [
            "-select_streams",
            "v",
            "-show_frames",
            "-show_entries",
            "frame=best_effort_timestamp",
        ]
    )["frames"]
    tb = Fraction(v["time_base"])
    need(
        len(pts) == n
        and all(
            abs(int(p["best_effort_timestamp"]) * tb - i / rate) <= tb
            for i, p in enumerate(pts)
        ),
        "Unmatched frame timestamps",
    )
    return dict(rate=expected["rate"], frames=n, size=expected["size"], tracks=1)


def ingest(root, path, receipt, revision, expected, known):
    incoming = root / "imports"
    incoming.mkdir(exist_ok=True)
    need(
        path.is_file() and not path.is_symlink() and path.stat().st_size <= 500_000_000,
        "Choose a bounded local file",
    )
    h = filehash(path)
    folder = incoming / h
    folder.mkdir(exist_ok=True)
    original = folder / "original.mp4"
    if not original.exists():
        with tempfile.NamedTemporaryFile(dir=folder, delete=False) as f:
            tmp = Path(f.name)
        try:
            shutil.copyfile(path, tmp)
            need(filehash(tmp) == h, "Changed during import")
            os.replace(tmp, original)
        finally:
            tmp.unlink(missing_ok=True)
    try:
        need(
            receipt["simulation"] is True
            and receipt["revision"] == revision
            and receipt["sha256"] == h,
            "Revision or receipt mismatch",
        )
        meta = media_tracks(original, expected)
        status = "pending"
        reason = "Every-frame human review required"
    except (ValueError, KeyError, OSError, subprocess.SubprocessError):
        status = "quarantine"
        reason = "Unmatched revision, malformed media or unexpected tracks"
        meta = None
    evidence = known.get(h)
    # A bad receipt never poisons an existing original or inherits a prior decision.
    record = dict(
        simulation=True,
        digest=h,
        status=status,
        reason=reason,
        media=meta,
        modelEvidence=evidence,
        revision=receipt.get("revision"),
    )
    dump(folder / ("receipt-" + identity(receipt)[:16] + ".json"), record)
    return record


def conform(board, root, edit, source, retained, offset):
    media = root / "desk/media"
    movie = board / "player/media/A.mp4"
    lo, hi = retained
    vf = f"[0:v]split[head][tail];[head]trim=end_frame={lo},setpts=PTS-STARTPTS[a];[1:v]trim=start_frame={offset}:end_frame={offset + hi - lo},setpts=PTS-STARTPTS,scale=640:360,setsar=1[b];[tail]trim=start_frame={hi},setpts=PTS-STARTPTS[c];[a][b][c]concat=n=3:v=1:a=0[out]"
    out = media / "A-replacement.mp4"
    ff(
        "-i",
        movie,
        "-i",
        source,
        "-filter_complex",
        vf,
        "-map",
        "[out]",
        "-map",
        "0:a:0",
        "-c:v",
        "libx264",
        "-threads",
        "3",
        "-crf",
        "16",
        "-pix_fmt",
        "yuv420p",
        "-c:a",
        "copy",
        "-map_metadata",
        "-1",
        out,
    )
    restored = media / "A-restored.mp4"
    os.link(movie, restored)
    shutil.copyfile(board / "player/media/A.vtt", media / "A-replacement.vtt")
    original = probe(movie)["streams"]
    converted = probe(out)["streams"]
    need(
        [(s["codec_name"], s["duration_ts"], s["time_base"]) for s in original]
        == [(s["codec_name"], s["duration_ts"], s["time_base"]) for s in converted]
        and int(converted[0]["nb_frames"]) == edit["frames"],
        "Conform duration or audio changed",
    )

    def sound(p):
        return hashlib.sha256(
            ff("-i", p, "-map", "0:a:0", "-f", "s16le", "-", output=True)
        ).hexdigest()

    need(
        sound(movie) == sound(out) and filehash(movie) == filehash(restored),
        "Sound or restoration differs",
    )
    need(
        filehash(board / "player/media/A.vtt") == filehash(media / "A-replacement.vtt"),
        "Caption timing changed",
    )
    import numpy as np

    def frame(p, n):
        return np.frombuffer(
            ff(
                "-i",
                p,
                "-vf",
                f"select=eq(n\\,{n})",
                "-frames:v",
                "1",
                "-f",
                "rawvideo",
                "-pix_fmt",
                "rgb24",
                "-",
                output=True,
            ),
            np.uint8,
        ).astype(np.int16)

    joins = {
        str(i): float(np.abs(frame(movie, i) - frame(out, i)).mean())
        for i in (lo - 1, hi, edit["breakFrame"] - 1, edit["breakFrame"])
    }
    need(max(joins.values()) < 3, "Adjacent picture mismatch")
    return dict(
        frames=edit["frames"],
        rate=edit["rate"],
        audio="48 kHz stereo · identical decoded PCM",
        restored=True,
        captionMatch=True,
        joinMAE=joins,
    )
