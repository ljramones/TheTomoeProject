"""Independent frame, disclosure, output allowlist and integer-arithmetic audit of an invented workspace."""

import csv
from fractions import Fraction
from .model import read, need, filehash
from .footage import media_tracks, ff
from .art import checked_package
from .workspace import board_root
from .journal import Journal
from animatic.media import probe


def audit(root):
    board = board_root(root)
    source = read(root / "source.json")
    need(
        filehash(board / "private/manifest.json") == source["manifest"],
        "Source edit changed",
    )
    ed = read(root / "edit.json")
    hero = read(root / "hero.json")
    contract = read(root / "media-contract.json")
    records = read(root / "receipts.json")
    useCount = sum(len(e["shots"]) for e in ed["cuts"].values())
    need(useCount == 45 and ed["planningSetups"] == 17, "Changed acceptance fixture")
    for label, n, br in [("A", 1968, 1560), ("B", 2064, 1248), ("B-short", 2016, 1200)]:
        e = ed["cuts"][label]
        v, a = probe(root / "desk/media" / (label + ".mp4"))["streams"]
        need(
            int(v["nb_frames"]) == e["frames"] == n
            and e["breakFrame"] == br
            and e["first"] == 719
            and e["clue"] == 768
            and e["firstLocal"] == 23
            and e["clueLocal"] == 72,
            "Edit anchors differ",
        )
        need(
            a["channels"] == 2
            and a["sample_rate"] == "48000"
            and ed["checks"][label]["safeFacePixels"] == 0,
            "Original crossing control failed",
        )
    need(
        hero["retained"] == [708, 852] and hero["handles"] == [12, 36],
        "Retained recognition changed",
    )
    for r in records:
        original = root / "imports" / r["digest"] / "original.mp4"
        need(filehash(original) == r["digest"], "Changed original")
        media_tracks(original, contract)
    import numpy as np

    rms = {}
    for cut in ("B", "B-short"):
        start, end = ed["cuts"][cut]["departure"]
        audio = ff(
            "-i",
            root / "desk/media" / ("departure-" + cut + ".mp4"),
            "-map",
            "0:a:0",
            "-f",
            "s16le",
            "-",
            output=True,
        )
        pcm = (
            np.frombuffer(audio, dtype="<i2")[: (end - start) * 4000].astype(float)
            / 32768
        )
        rms[cut] = 20 * np.log10(np.sqrt(np.mean(pcm**2)))
    need(abs(rms["B"] - rms["B-short"]) < 0.1, "Departure audition levels differ")
    packets = read(root / "packages.json")
    for name in packets:
        _, p = checked_package(root, name)
        allowed = {
            "settings.json",
            "prompt.txt",
            *read(p / "settings.json")["references"],
        }
        need({f.name for f in p.iterdir()} == allowed, "Unexpected outgoing files")
        from PIL import Image

        for f in p.glob("*.png"):
            with Image.open(f) as img:
                need(not img.info, "Private image metadata in outgoing frame")
        body = (p / "prompt.txt").read_text() + " " + (p / "settings.json").read_text()
        need(
            not any(
                t in body.casefold()
                for t in (
                    "workfiles",
                    "/users/",
                    "cobalt-sparrow",
                    "vale",
                    "sourceprompt",
                    "directionnote",
                    "apikey",
                    "manuscript",
                )
            ),
            "Private wording in outgoing package",
        )
    j = Journal(root / "journal.sqlite")
    events = j.rows()
    j.close()
    # Independent integer reconstruction of the three seeded jobs; operator additions remain separate.
    charges = [
        int(b["amount"])
        for _, _, k, b in events
        if k == "charge" and b["job"] in ("attempt-1", "attempt-2", "attempt-3")
    ]
    retained = set()
    for _, _, k, b in events:
        if k == "use" and b["job"] == "attempt-3":
            retained.update((b["asset"], i) for i in range(b["start"], b["end"]))
    need(
        sum(charges) == 60
        and len(retained) == 144
        and Fraction(sum(charges) * 24, len(retained)) == 10,
        "Rehearsal ledger mismatch",
    )
    restored = root / "desk/media/A-restored.mp4"
    master = board / "player/media/A.mp4"
    replaced = root / "desk/media/A-replacement.mp4"
    need(filehash(restored) == filehash(master), "Restoration differs")
    for p in (restored, replaced):
        v, a = probe(p)["streams"]
        need(
            int(v["nb_frames"]) == 1968
            and a["sample_rate"] == "48000"
            and a["channels"] == 2
            and abs(Fraction(a["duration_ts"]) * Fraction(a["time_base"]) - 82)
            <= Fraction(1, 24),
            "Replacement sync failed",
        )
    need(
        ff("-i", replaced, "-map", "0:a:0", "-f", "s16le", "-", output=True)
        == ff("-i", master, "-map", "0:a:0", "-f", "s16le", "-", output=True),
        "Audio differs from original",
    )
    # Decode all frames, independent of the container count.
    import subprocess

    for p in (replaced, restored, root / "desk/media/B-short.mp4"):
        count = int(
            subprocess.check_output(
                [
                    "ffprobe",
                    "-v",
                    "error",
                    "-select_streams",
                    "v",
                    "-count_frames",
                    "-show_entries",
                    "stream=nb_read_frames",
                    "-of",
                    "csv=p=0",
                    p,
                ]
            )
        )
        need(
            count == (2016 if p.name == "B-short.mp4" else 1968), "Incomplete screening"
        )
    need(
        filehash(root / "desk/media/A-replacement.vtt")
        == filehash(board / "player/media/A.vtt"),
        "Stale captions",
    )
    with (root / "desk/journal.csv").open() as f:
        need(
            all(r["simulation"] == "SIMULATED" for r in csv.DictReader(f)),
            "Mixed journal",
        )
    return dict(
        placements=useCount,
        setups=ed["planningSetups"],
        packages=len(packets),
        decodedTakes=len(records),
        charges=sum(charges),
        retainedFrames=len(retained),
        costPerSecond=10,
        departureLevelDifferenceDb=round(float(abs(rms["B"] - rms["B-short"])), 4),
        restoration="byte-identical",
        audio="identical 48 kHz stereo",
        liveSpend=0,
    )
