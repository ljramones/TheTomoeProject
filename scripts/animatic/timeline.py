"""A frame-addressed edit list shared by playback, board, audio and encoders."""

from fractions import Fraction
import hashlib
import json
from pathlib import Path


def read(p):
    return json.loads(Path(p).read_bytes())


def write(p, data):
    Path(p).write_text(
        json.dumps(data, ensure_ascii=False, indent=2, allow_nan=False) + "\n"
    )


def require(ok, message):
    if not ok:
        raise ValueError(message)


def boundary(seconds, rate):
    n = Fraction(seconds) * rate
    return (2 * n.numerator + n.denominator) // (2 * n.denominator)


def sample_at(frame, rate):
    return boundary(Fraction(frame * 48000, 1) / rate, 1)


def fingerprint(p):
    with Path(p).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def pins(root):
    binding = read(root / "binding.json")
    book = root / binding["screenplay"]
    paths = [
        root / "binding.json",
        root / "shot-approval.json",
        root / "season.json",
        root / binding["studioGrant"],
        root / "event-state.json",
        root / "viewer/014-handoff.json",
        root / "viewer/sequence.json",
        book / "draft.screenplay",
        book / "plan.json",
        book / "current/manifest.json",
        book / "approvals.json",
        book / "visual/history.json",
        book / "visual/book.json",
        book / "handoff/scene.json",
    ]
    artwork = book / "visual" / read(book / "visual/book.json")["assetRoot"]
    paths.extend(p for p in artwork.rglob("*") if p.is_file())
    grant = root / binding["studioGrant"]
    paths.append(grant.with_name("edition.json"))
    return {str(p.relative_to(root)): fingerprint(p) for p in paths}


def panel(name, frame, why):
    return dict(id=name, frame=frame, pose=why)


def validate_handoff(handoff, sequence):
    for cut, shots in handoff["cuts"].items():
        data = sequence[cut]
        frames = data["frames"]
        revisions = [d["designRevision"] for d in data["designs"]]
        require(len(shots) == len(data["shots"]), "Shot count differs from direction")
        for sh, plan in zip(shots, data["shots"], strict=True):
            require(
                all(sh[k] == plan[k] for k in ("blocks", "start", "end", "id", "sound"))
                and sh["placement"] == data["placement"]
                and sh["sceneRevision"] == data["revision"]
                and sh["referenceRevisions"] == revisions,
                "A directed shot or its design release is stale",
            )
            require(
                sh.get("middleMark", "Safe") == "Safe",
                "Unsafe camera edition requires private review",
            )
            for key, camera in sh["cameraKeys"].items():
                require(
                    frames[int(key)]["cameras"]["Safe"] == camera,
                    "A camera key no longer matches the directed edition",
                )
            for f, pose in [
                (sh["start"], sh["entryPose"]),
                (sh["end"] - 1, sh["exitPose"]),
            ]:
                row = frames[f]
                require(
                    pose["deck"] == row["deck"]
                    and all(
                        pose[k] == row["anchors"][i]
                        for k, i in [
                            ("deckFoot", 0),
                            ("witnessEye", 1),
                            ("redFold", 2),
                            ("witnessHand", 4),
                        ]
                    ),
                    "A directed entry or exit pose changed",
                )


def build(root, evidence, label):
    binding = read(root / "binding.json")
    manifest = read(root / binding["screenplay"] / "current/manifest.json")
    hand = read(root / "viewer/014-handoff.json")
    season = read(root / "season.json")
    rate = Fraction(season["numerator"], season["denominator"])
    cut = label[0]
    short = label == "B-short"
    require(label in ("A", "B", "B-short"), "Unknown screening edit")
    shots = []
    assembly = []
    blocks = []
    panels = []
    screen = 0
    ranges = {}
    dependencies = {}
    directions = hand["cuts"][cut]
    for episode, sheet in manifest["board"][cut].items():
        ep = int(episode)
        clock = 0
        ep_start = screen
        target = boundary(manifest["config"]["target"], rate)
        for row in sheet["rows"]:
            scene = row["scene"]
            start = screen
            placement = row["id"]
            if row["kind"] != "scripted":
                intervals = row["intervals"]
                if any(x is None for x in intervals):
                    continue
                lo = sum(v[0] for v in intervals)
                hi = sum(v[1] for v in intervals)
                duration = boundary(lo, rate)
                assembly.append(
                    dict(
                        ep=ep,
                        id=placement,
                        title=row["title"],
                        type=row["kind"],
                        start=clock,
                        end=clock + duration,
                        range=[lo, hi],
                    )
                )
                clock += duration
                continue
            placementData = manifest["assessment"]["cuts"][cut]["placements"][placement]
            dependencies[scene] = [
                dict(any=d["any"], reason=d["reason"])
                for i in placementData["intent"]
                for d in i.get("dependencies", [])
                if d["strength"] == "required"
            ]
            elapsed = Fraction(0)
            localblocks = []
            for b, span in zip(row["blocks"], row["blockSpans"], strict=True):
                require(
                    span and span[0] == span[1],
                    "A scripted range needs an explicit timing pass",
                )
                lo = boundary(elapsed, rate)
                elapsed += span[0]
                if short and b["id"] == "lastB":
                    elapsed -= 2
                end = boundary(elapsed, rate)
                block = dict(
                    **b,
                    start=start + lo,
                    end=start + end,
                    ep=ep,
                    scene=scene,
                    placement=placement,
                    revision=row["revision"],
                    beat=row["beats"][0]["beat"],
                )
                localblocks.append(block)
                blocks.append(block)
            duration = boundary(elapsed, rate)
            if scene == "crossing":
                ranges["crossing"] = start
                require(
                    len(directions) == 5
                    and [b["id"] for b in localblocks]
                    == [k for d in directions for k in d["blocks"]],
                    "Direction block order differs",
                )
                for d in directions:
                    used = [b for b in localblocks if b["id"] in d["blocks"]]
                    lo = used[0]["start"] - start
                    hi = used[-1]["end"] - start
                    require(
                        lo == d["start"]
                        and (
                            hi == d["end"]
                            or short
                            and d["id"] == "05"
                            and hi == d["end"] - boundary(2, rate)
                        ),
                        "Direction interval differs",
                    )
                    shot = dict(
                        id=d["stableId"],
                        key="cross-" + d["id"],
                        scene=scene,
                        title=d["title"],
                        camera=d["framing"],
                        sound=d["sound"],
                        start=start + lo,
                        end=start + hi,
                        source=lo,
                        ep=ep,
                        placement=placement,
                        revision=d["sceneRevision"],
                        refs=d["referenceRevisions"],
                        blocks=d["blocks"],
                        entry=d["entry"],
                        exit=d["exit"],
                    )
                    shots.append(shot)
                    poses = {lo: "Entry", hi - 1: "Exit"}
                    if d["id"] == "03":
                        poses.update(
                            {
                                evidence[label]["firstReadable"]: "First readable fold",
                                evidence[label]["clue"]: "Recognition",
                                used[-1]["start"] - start: "Hood turns",
                            }
                        )
                    if d["id"] in ("02", "04", "05"):
                        poses[(lo + hi) // 2] = "Change of pose"
                    for n, (f, why) in enumerate(sorted(poses.items())):
                        panels.append(panel(shot["key"] + "-" + str(n), start + f, why))
            else:
                for b in localblocks:
                    shot = dict(
                        id=placement + "-" + b["id"],
                        key=b["id"],
                        scene=scene,
                        title=row["title"],
                        camera={
                            "dusk": "Keeper and latch · interior",
                            "account": "Locked watch-room two-shot",
                            "dawn": "Doorway · reverse angle",
                        }[scene],
                        sound=b["cue"]
                        if b["cue"] != "action"
                        else "Room or river tone",
                        start=b["start"],
                        end=b["end"],
                        source=None,
                        ep=ep,
                        placement=placement,
                        revision=row["revision"],
                        refs=[],
                        blocks=[b["id"]],
                        entry="Proposed entry",
                        exit="Proposed exit",
                    )
                    shots.append(shot)
                    panels.append(panel(b["id"] + "-in", b["start"], "Entry"))
                    if b["id"] in (
                        "fold",
                        "cup",
                        "still",
                        "door",
                        "hook",
                        "peg",
                        "step",
                        "latch",
                    ):
                        panels.append(
                            panel(b["id"] + "-pose", b["end"] - 1, "Changed pose")
                        )
            assembly.append(
                dict(
                    ep=ep,
                    id=placement,
                    title=row["title"],
                    type="scripted",
                    start=clock,
                    end=clock + duration,
                    screen=start,
                )
            )
            clock += duration
            screen += duration
        ranges[str(ep)] = dict(
            start=ep_start, end=screen, planned=clock, target=target, gap=target - clock
        )
        require(clock <= target, "Episode over target")
        if clock < target:
            assembly.append(
                dict(
                    ep=ep,
                    id="gap",
                    title="Unallocated",
                    type="gap",
                    start=clock,
                    end=target,
                )
            )
    require(
        shots[0]["start"] == 0
        and all(a["end"] == b["start"] for a, b in zip(shots, shots[1:]))
        and shots[-1]["end"] == screen,
        "Incomplete frame coverage",
    )
    for sh in shots:
        row = next(
            a for a in assembly if a["ep"] == sh["ep"] and a["id"] == sh["placement"]
        )
        sh["episodeFrame"] = row["start"] + sh["start"] - row["screen"]
        sh["coverage"] = (
            "Directed 013 geometry"
            if sh["source"] is not None
            else "Provisional private drawn poses; separate release required"
        )
    for i, p in enumerate(panels):
        f = p["frame"]
        sh = next(s for s in shots if s["start"] <= f < s["end"])
        b = next(b for b in blocks if b["start"] <= f < b["end"])
        p.update(
            shot=sh["id"],
            key=sh["key"],
            block=b["id"],
            end=panels[i + 1]["frame"] if i + 1 < len(panels) else screen,
        )
    return dict(
        label=label,
        fps=[rate.numerator, rate.denominator],
        aspect=[season["width"], season["height"]],
        ranges=ranges,
        frames=screen,
        shots=shots,
        blocks=blocks,
        panels=panels,
        assembly=assembly,
        dependencies=dependencies,
        unresolved=hand["unresolved"],
    )


def identifying_cue(text, concealed):
    import re
    import unicodedata

    words = re.findall(r"[^\W_]+", unicodedata.normalize("NFKC", text).casefold())
    return any(
        (" " + " ".join(re.findall(r"[^\W_]+", name.casefold())) + " ")
        in (" " + " ".join(words) + " ")
        for name in concealed
    )


def edit_issues(edit, order=None, mode="safe"):
    blocks = edit["blocks"]
    scenes = (
        order if order is not None else list(dict.fromkeys(b["scene"] for b in blocks))
    )
    beats = {b["scene"]: b["beat"] for b in blocks}
    seen = set()
    issues = []
    for s in scenes:
        for d in edit["dependencies"].get(s, []):
            if not seen.intersection(d["any"]):
                issues.append(
                    dict(
                        scene=s,
                        frame=next(b["start"] for b in blocks if b["scene"] == s),
                        reason=d["reason"],
                        fix="Restore the earlier supporting beat.",
                    )
                )
        seen.add(beats[s])
    if mode != "safe":
        issues.append(
            dict(
                scene="crossing",
                frame=edit["ranges"]["crossing"] + edit["diagnostics"][mode]["at"],
                reason=edit["diagnostics"][mode]["reason"],
                fix=edit["diagnostics"][mode]["fix"],
            )
        )
    return issues
