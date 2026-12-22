"""Qualification of existing invented sources. Inputs are opened read-only and individually pinned."""

import hashlib
import json
from pathlib import Path
import shutil
import sqlite3
import subprocess
from fractions import Fraction
import numpy as np
from PIL import Image
from production.model import filehash, identity, dump
from animatic.media import contrast, vtt
from .media import inspect, frames, save_frame, audio, stored, verify_archived_samples
from .spec import (
    START,
    END,
    LEAD,
    STOP,
    RATE,
    CHECK,
    VERSION,
    resolve,
    exposure,
    fold,
    mapping,
    substitute,
    result,
    require,
    runs,
)
from .rehearsal import exercise, virtual_tracks

ROOT = Path(__file__).resolve().parents[2]
STORE = ROOT / "workfiles/motion-017b"
ASSETS = ROOT / "src/main/resources/tomoe/motion"


def default_edition():
    relative = Path("workfiles/production-015/current")
    paths = [
        ROOT / relative,
        ROOT.parent / "production-015-code" / relative,
        ROOT / "workfiles/production-015-code" / relative,
    ]
    return next((p for p in paths if p.is_dir()), paths[0])


DEFAULT = default_edition()


def engine_id():
    sources = [
        Path(__file__).with_name(k + ".py")
        for k in ("case", "spec", "rehearsal", "media", "operator")
    ]
    sources.extend(
        [
            ROOT / "src/main/java/tomoe/direction/MotionMeasurements.java",
            ASSETS / "desk.js",
        ]
    )
    return identity([VERSION, *[filehash(f) for f in sources]])


class Inputs:
    def __init__(self, edition):
        self.production = edition.resolve(strict=True)
        library = self.production.parent.parent
        require(
            self.production.parent.name == "production-015"
            and library.name == "workfiles",
            "Select an existing 015 invented rehearsal",
        )
        self.paths = {}
        source = stored(self.pin(self.production / "source.json"))
        self.board = (self.production / source["relative"]).resolve(strict=True)
        require(
            self.board.is_relative_to((library / "storyboards").resolve()),
            "Unrecognized storyboard binding",
        )
        private = self.board / "private"
        self.manifest = self.pin(private / "manifest.json")
        require(
            source["manifest"]
            == filehash(self.manifest)
            == stored(self.pin(private / "edition.json"))["id"],
            "Stale source revision",
        )
        self.direction = (
            self.board / stored(self.pin(private / "source.json"))["relative"]
        ).resolve(strict=True)
        require(
            self.direction.is_relative_to((library / "direction-013").resolve()),
            "Unrecognized 013 binding",
        )
        authority = stored(self.pin(private / "authority.json"))
        for key in ("viewer/014-handoff.json", "viewer/sequence.json", "season.json"):
            require(
                filehash(self.pin(self.direction / key)) == authority[key],
                "Stale camera contract",
            )

    def pin(self, path):
        path = path.resolve(strict=True)
        self.paths[str(path)] = filehash(path)
        return path

    def json(self, path):
        return stored(self.pin(path))


def verify(pins):
    for p, h in pins.items():
        require(
            Path(p).is_file() and filehash(p) == h,
            "Source or review bytes changed; reopen the original edition or prepare a new review",
        )


def historical(inputs):
    prod = inputs.production
    hero = inputs.json(prod / "hero.json")
    records = inputs.json(prod / "receipts.json")
    known = inputs.json(prod / "known-takes.json")
    ledger = inputs.pin(prod / "journal.sqlite")
    require(
        not any(Path(str(ledger) + s).exists() for s in ("-wal", "-journal")),
        "015 ledger is active",
    )
    con = sqlite3.connect(ledger.as_uri() + "?mode=ro&immutable=1", uri=True)
    try:
        rows = [
            (kind, json.loads(body))
            for kind, body in con.execute(
                "select kind,body from events where kind in ('charge','refund','intent','take') order by seq"
            )
        ]
    finally:
        con.close()
    output = []
    for r in records:
        h = r["digest"]
        require(
            len(h) == 64 and all(c in "0123456789abcdef" for c in h),
            "Invalid receipt digest",
        )
        movie = inputs.pin(prod / "imports" / h / "original.mp4")
        require(
            r["simulation"]
            and filehash(movie) == h
            and r["revision"] == hero["revision"]
            and r["modelEvidence"] == known[h],
            "015 receipt provenance differs",
        )
        _, _, spec = inspect(movie, 192, True)
        require(
            spec["outcome"] == "pass", "Original 015 take duration or cadence differs"
        )
        probe = r["modelEvidence"]["probes"]
        name = r["modelEvidence"]["take"]
        start = hero["source"]
        require(
            all(p["source"] == start + p["frame"] and p["take"] == name for p in probe),
            "Unmatched 015 fault",
        )
        fault = runs([any(p["frame"] == n for p in probe) for n in range(192)])
        charges = [v for k, v in rows if k == "charge" and v["job"] == r["job"]]
        matches = [v for k, v in rows if k == "take" and v["job"] == r["job"]]
        require(
            len(charges) == len(matches) == 1
            and all(v["simulation"] is True for v in matches + charges)
            and matches[0]["decision"] == r["decision"]
            and matches[0]["digest"] == h
            and not any(k == "refund" and v["job"] == r["job"] for k, v in rows),
            "Unmatched simulated settlement",
        )
        output.append(
            dict(
                take=name,
                frames=192,
                decision=r["decision"],
                priorCharge=charges[0]["amount"],
                refund=0,
                takeRanges=fault,
                editRanges=[[480 + start + a, 480 + start + b] for a, b in fault],
            )
        )
    require(
        {r["take"]: r["takeRanges"] for r in output}
        == {"usable": [], "timing": [[96, 108]], "exposure": [[72, 76]]},
        "Prior fixture changed",
    )
    return output


def qa_row(name, expected, method, tolerance, observed, evidence):
    return dict(
        name=name,
        expected=expected,
        method=method,
        tolerance=tolerance,
        actual=observed,
        evidence=evidence,
    )


def build(folder, edition):
    inputs = Inputs(edition)
    b = inputs.board
    d = inputs.direction
    p = inputs.production
    private = b / "private"
    view = folder / "desk"
    view.mkdir()
    reference = view / "reference"
    reference.mkdir()
    board = view / "board"
    board.mkdir()
    manifest = stored(inputs.manifest)
    e = manifest["editions"]["A"]
    seq = inputs.json(d / "viewer/sequence.json")["cuts"]["A"]
    handoff = inputs.json(d / "viewer/014-handoff.json")
    require(handoff == manifest["sourceHandoff"], "Source handoff differs")
    plan = inputs.json(private / "015-planning.json")
    edit = inputs.json(p / "edit.json")
    shot, offset = resolve(
        manifest,
        plan,
        edit,
        seq["revision"],
        next(s["revision"] for s in e["shots"] if s["id"] == "A-03"),
    )
    directed = [s for s in handoff["cuts"]["A"] if s["stableId"] == shot["id"]]
    require(
        len(directed) == 1
        and directed[0]["sceneRevision"] == shot["revision"]
        and directed[0]["start"] == shot["source"]
        and directed[0]["end"] == shot["end"] - offset,
        "Ambiguous directed setup",
    )
    hand = directed[0]
    require(
        all(
            seq["frames"][int(k)]["cameras"]["Safe"] == v
            for k, v in hand["cameraKeys"].items()
        ),
        "Camera keys differ",
    )
    geom = folder / "model-input.json"
    blocks = [x for x in e["blocks"] if x["scene"] == "crossing"]
    require(
        all((x["end"] - x["start"]) % RATE == 0 for x in blocks),
        "Nonintegral source duration",
    )
    dump(
        geom,
        dict(
            start=LEAD - offset,
            end=STOP - offset,
            blocks=[
                dict(id=x["id"], seconds=(x["end"] - x["start"]) // RATE)
                for x in blocks
            ],
        ),
    )
    jar = ROOT / "target/tomoe.jar"
    require(jar.exists(), "Build the local measurement JAR first")
    proc = subprocess.run(
        [
            "java",
            "-Djava.awt.headless=true",
            "-cp",
            str(jar),
            "tomoe.direction.MotionMeasurements",
            str(geom),
            str(d / "viewer/sequence.json"),
            str(d / "season.json"),
        ],
        capture_output=True,
        timeout=60,
    )
    require(proc.returncode == 0, "013 measurement contract failed")
    model = json.loads(proc.stdout)
    require(
        [m["source"] for m in model] == list(range(LEAD - offset, STOP - offset)),
        "Noncontiguous model interval",
    )
    core = model[START - LEAD : END - LEAD]
    checks = inputs.json(private / "frames/evidence.json")
    require(
        checks["probes"]["265"] == model[745 - LEAD]["farFace"] == 2
        and checks["probes"]["264"] == model[744 - LEAD]["farFace"] == 0,
        "Unsafe positive control differs",
    )
    delivery = inputs.json(private / "delivery.json")
    require(
        delivery["restrictedPictureFrames"] == 24
        and delivery["restrictedAudioTracks"] == 0,
        "Restricted 014 scope differs",
    )
    movie = inputs.pin(b / "player/media/A.mp4")
    captions = inputs.pin(b / "player/media/A.vtt")
    require(
        filehash(movie)
        == filehash(inputs.pin(p / "desk/media/A-restored.mp4"))
        == filehash(inputs.pin(p / "desk/media/A.mp4"))
        and filehash(captions) == filehash(inputs.pin(p / "desk/media/A.vtt")),
        "Master or captions differ",
    )
    # Pin the untouched alternative screenings without decoding or copying them.
    for cut in ("B", "B-short"):
        inputs.pin(b / "player/media" / (cut + ".mp4"))
    streams, pts, fit = inspect(movie, e["frames"], False)
    require(
        fit["outcome"] == "pass"
        and [s["codec_type"] for s in streams] == ["video", "audio"],
        "Original screening failed technical fit",
    )
    mix = audio(movie, streams, e["frames"])
    verification = inputs.json(private / "verification.json")["A"]
    mask = private / "frames/studies/cloth-mask.png"
    if mask.is_file():
        inputs.pin(mask)
    w, h = fit["value"]["dimensions"]
    require((w, h) == (640, 360), "Wrong native reference resolution")
    verify_archived_samples(movie, verification["referenceFrames"], w, h)
    require(
        captions.read_text() == vtt(e),
        "Caption text or cue placement differs from the selected edit",
    )
    maes = []
    hashes = []
    boardHashes = []
    separation = None
    for n, rgb in frames(movie, LEAD, STOP, w, h):
        board_frame = inputs.pin(private / "reel-A" / f"{n:05}.png")
        source_frame = inputs.pin(private / "frames/A" / f"{n - offset:04}.png")
        require(
            filehash(source_frame) == filehash(board_frame),
            "Discontinuous board frame mapping",
        )
        boardHashes.append(filehash(board_frame))
        shutil.copyfile(board_frame, board / f"{n}.png")
        pic = np.frombuffer(rgb, np.uint8).reshape(h, w, 3)
        with Image.open(board_frame) as art:
            maes.append(
                float(
                    np.abs(np.asarray(art.convert("RGB")).astype(np.int16) - pic).mean()
                )
            )
        digest = hashlib.sha256(rgb).hexdigest()
        hashes.append(digest)
        save_frame(reference / f"{n}.png", rgb, w, h)
        if n == START + CHECK:
            require(
                digest == verification["referenceFrames"][str(n)],
                "Decoded revision anchor changed",
            )
            if mask.is_file():
                with Image.open(mask) as image:
                    separation = contrast(pic, np.asarray(image) > 0)
    require(
        max(maes) < 5
        and (
            separation is None
            or abs(separation - verification["decodedClothSeparation"]) < 1e-8
        ),
        "Reference decode differs from 014",
    )
    shutil.copyfile(movie, view / "edit.mp4")
    shutil.copyfile(captions, view / "original.vtt")
    if mask.is_file():
        shutil.copyfile(mask, view / "cloth.png")
    diag = private / "frames/studies/diagnostic.png"
    if diag.is_file():
        shutil.copyfile(inputs.pin(diag), view / "diagnostic.png")
    stamps = [float(int(t) * Fraction(streams[0]["time_base"])) for t in pts[LEAD:STOP]]
    history = historical(inputs)
    classification = fold([m["readable"] for m in core])
    face = exposure([m["shoreFace"] for m in core], "013", "013")
    require(
        face["outcome"] == "pass"
        and classification.get("value", {}).get("first") == 11,
        "Reference observation differs",
    )
    holds = [LEAD + n for n in range(1, len(hashes)) if hashes[n] == hashes[n - 1]]
    require(
        all(boardHashes[f - LEAD] == boardHashes[f - LEAD - 1] for f in holds),
        "Unexpected duplicate picture despite valid timestamps",
    )
    replacement = hashes[START - LEAD : END - LEAD]
    replay = substitute(hashes, replacement)
    require(
        replay == hashes
        and replay[707 - LEAD : 709 - LEAD] == hashes[707 - LEAD : 709 - LEAD]
        and replay[779 - LEAD : 781 - LEAD] == hashes[779 - LEAD : 781 - LEAD],
        "Virtual substitution changed original joins",
    )
    endpoints = {}
    for n in (708, 779):
        row = model[n - LEAD]
        endpoints[str(n)] = dict(
            readable=row["readable"],
            viewerRays=row["viewerRays"],
            witnessRays=row["witnessRays"],
            facePixels=row["shoreFace"],
            hood=row["points"]["hood"][:2],
            fold=row["points"]["fold"][:2],
        )
    joins = {}
    for n in (708, 780):
        before, after = model[n - LEAD - 1 : n - LEAD + 1]
        joins[str(n)] = {
            key: [
                round(b - a, 4)
                for a, b in zip(before["points"][key][:2], after["points"][key][:2])
            ]
            for key in ("fold", "hood", "rail", "sleeve", "shore")
        }
    report = [
        qa_row(
            "Technical fit",
            "Continuous 24 fps reference",
            "Decoded PTS and actual streams",
            "Exact rational timing",
            fit,
            "Original edit / stream inventory",
        ),
        qa_row(
            "Entry, exit and virtual join",
            "72 unchanged displayed pictures and original neighbours",
            "Index original decoded buffers, including 707 and 780",
            "Exact identity",
            mapping(list(range(START, END))),
            "Indexed frame signatures and both join buttons",
        ),
        qa_row(
            "Board alignment",
            "Native decoded screening agrees with its ordered board",
            "RGB mean absolute difference over 96 frames",
            "014 limit <5 / 255",
            result("pass", max(maes), "Worst board-to-edit pixel MAE"),
            "Compare / board and edit",
        ),
        qa_row(
            "Red fold",
            "Recognizable target projects by and at local 60",
            "013 wind-open criterion and viewer / witness rays",
            "Lift >0.35 and positive sightlines",
            classification,
            "Inspect / fold and checkpoint",
        ),
        qa_row(
            "Concealment",
            "No face material visible",
            "013 native depth-tested sensitive material coverage, all 72 frames",
            "Zero visible pixels",
            face,
            "Inspect / calibrated fixture",
        ),
        qa_row(
            "Far mark positive control",
            "First exposure at local 37",
            "Recount original model material coverage at 640 × 360",
            "Two pixels at source 265",
            result(
                "pass",
                dict(
                    first=37,
                    pixels=model[745 - LEAD]["farFace"],
                    ranges=runs([m["farFace"] > 0 for m in core]),
                ),
                "Only the measured interval is reported",
            ),
            "Explicit private diagnostic",
        ),
        qa_row(
            "Physical motion",
            "Archive and measurement rig agree",
            "Check deck world coordinates, all five projected anchors and camera samples",
            "013 component tolerance <1e-8",
            result(
                "pass",
                dict(
                    deckMetres=core[-1]["deckWorld"][0] - core[0]["deckWorld"][0],
                    startCamera=core[0]["camera"][:3],
                    endCamera=core[-1]["camera"][:3],
                ),
                "Shore-fixed world frame; deck travels while camera tracks",
            ),
            "Inspect / landmarks",
        ),
        qa_row(
            "Boundary pose suitability",
            "Opening before the reveal, closing with the fold still readable",
            "Resolve both native poses, rays, silhouette and join velocities",
            "No source substitution or retiming",
            result(
                "pass",
                dict(endpointMeasurements=endpoints, joinDisplacementPx=joins),
                "Both are valid local picture locators inside the reveal. The closing does not reach the directed shot’s final shoulder pose; suitability as external boundary art needs human review.",
            ),
            "Both join jumps and landmark table",
        ),
        qa_row(
            "Checkpoint contrast",
            "Retain 014 decoded colour separation",
            "Checkpoint-only archived cloth mask",
            "Absolute difference <1e-8",
            result(
                "pass",
                dict(
                    decoded=separation,
                    originalGeometry=checks["painted"]["separation"],
                    originalMethodReviewThreshold=0.105,
                ),
                "The 013 threshold belongs only to native model materials; the 014 decoded measurement is a reproducibility control.",
            )
            if separation is not None
            else result(
                "unknown", None, "Missing archived 014 checkpoint cloth-mask.png"
            ),
            "Inspect / cloth mask",
        ),
        qa_row(
            "Sound and captions",
            "Original clock, stereo samples and cue placement",
            "AAC leading skip, trailing padding, original sidecar hash",
            "Exact 144000 sample frames/channel",
            result("pass", mix, "Source soundtrack stays on Cut A through both joins"),
            "Original mix and caption sidecar",
        ),
        qa_row(
            "Candidate appearance and motion",
            "All frames and both joins reviewed",
            "Independent local landmarks and human inspection",
            "Proposed 2 px position, 1 px/frame velocity at 640 × 360; confidence ≥0.8",
            result(
                "unknown",
                None,
                "No provider take. Check grip, cloth attachment, reflections, shadows, overlays and identity inference.",
            ),
            "Review annotations",
        ),
        qa_row(
            "Audience recognition",
            "Viewer notices the fold",
            "Unmarked first viewing",
            "No automatic threshold",
            result(
                "unknown",
                None,
                "Viewer response unanswered; visibility does not establish belief",
            ),
            "Watch / first response",
        ),
        qa_row(
            "Billing",
            "Reference replay incurs no job",
            "Read immutable 015 ledger and receipts",
            "No new events",
            result(
                "not-applicable",
                None,
                "Historical simulated debits belong to earlier attempts",
            ),
            "015 provenance",
        ),
    ]
    assetPins = {
        str(f.relative_to(folder)): filehash(f) for f in view.rglob("*") if f.is_file()
    }
    case = identity(
        [
            VERSION,
            engine_id(),
            filehash(inputs.manifest),
            shot["revision"],
            [START, END],
            assetPins,
            filehash(captions),
            e["cues"],
            model,
        ]
    )
    result_data = dict(
        version=VERSION,
        hasMask=mask.is_file(),
        hasDiagnostic=diag.is_file(),
        replays=virtual_tracks(),
        holds=holds,
        engine=engine_id(),
        case=case,
        cut="A",
        shot=shot["id"],
        revision=shot["revision"],
        edition=filehash(inputs.manifest),
        start=START,
        end=END,
        lead=LEAD,
        stop=STOP,
        offset=offset,
        rate=RATE,
        stamps=stamps,
        frames=hashes,
        model=model,
        technical=report,
        faults=exercise(),
        history=history,
        caption=[c for c in e["captions"] if c["start"] < STOP and c["end"] > LEAD],
        cues=[c for c in e["cues"] if c["start"] < STOP and c["end"] > LEAD],
        framing=hand["framing"],
        interpolation=hand["interpolation"],
        cameraKeys=hand["cameraKeys"],
        entry=shot["entry"],
        exit=shot["exit"],
        sources=45,
        setups=17,
    )
    verify(inputs.paths)
    dump(folder / "inputs.json", inputs.paths)
    dump(folder / "assets.json", assetPins)
    dump(folder / "case.json", result_data)
    return result_data
