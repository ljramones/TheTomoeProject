"""Editable placements, source review and exact, positive release boundaries."""

import hashlib
import json
import re
from .clock import bounds, scene_intervals, total

KEY = re.compile(r"[A-Za-z][A-Za-z0-9_-]{0,63}\Z")


def check(ok, why):
    if not ok:
        raise ValueError(why)


def digest(value):
    return hashlib.sha256(
        json.dumps(value, sort_keys=True, ensure_ascii=False).encode()
    ).hexdigest()


def parse(source):
    title, scene = None, None
    scenes, cuts, ids = {}, {}, set()
    for n, line in enumerate(source.splitlines(), 1):
        if not line.strip():
            continue
        why = f"Invalid screenplay line {n}"
        if line.startswith("Title: "):
            check(title is None and line[7:].strip(), why)
            title = line[7:]
        elif line.startswith("# "):
            key, heading = line[2:].split(" | ", 1)
            check(KEY.fullmatch(key) and key not in scenes and heading.strip(), why)
            scene = scenes[key] = dict(heading=heading, blocks=[])
        elif line.startswith("@ "):
            _, cut, episode, *items = line.split()
            check(KEY.fullmatch(cut) and episode in ("1", "2") and items, why)
            episodes = cuts.setdefault(cut, {})
            check(episode not in episodes, why)
            episodes[episode] = []
            for item in items:
                pid, sid = item.split("=")
                check(
                    KEY.fullmatch(pid) and KEY.fullmatch(sid) and (cut, pid) not in ids,
                    why,
                )
                ids.add((cut, pid))
                episodes[episode].append((pid, sid))
            scene = None
        else:
            parts = line.split(" | ", 2)
            check(scene is not None and len(parts) == 3, why)
            key, cue, text = parts
            check(
                KEY.fullmatch(key) and key not in ids and cue.strip() and text.strip(),
                why,
            )
            ids.add(key)
            scene["blocks"].append(dict(id=key, cue=cue, text=text))
    check(
        title and scenes and all(s["blocks"] for s in scenes.values()),
        "Missing title or empty scene",
    )
    check(
        set(cuts) == {"A", "B"} and all(set(v) == {"1", "2"} for v in cuts.values()),
        "Each cut needs two episode orders",
    )
    return title, scenes, cuts


def schedule(config, scenes, cuts):
    output, orders = {}, {}
    for cut, episodes in cuts.items():
        board, order = {}, []
        for episode in ("1", "2"):
            rows = []
            for pid, sid in episodes[episode]:
                meta = config["scenes"].get(sid, {})
                page = scenes.get(sid)
                kind = meta.get("kind", "scripted")
                check(
                    kind in ("outlined", "reserved", "scripted")
                    and (kind == "scripted") == bool(page),
                    f"Missing page or inconsistent scene type: {sid}",
                )
                blocks = (
                    [
                        b
                        for b in page["blocks"]
                        if cut in config["variants"].get(b["id"], ["A", "B"])
                    ]
                    if page
                    else []
                )
                if page:
                    check(blocks, f"Empty scene in {cut}: {sid}")
                if page:
                    spans, intervals = scene_intervals(
                        blocks, config["timing"], config["rate"]
                    )
                else:
                    spans, intervals = [], [bounds(meta.get("seconds"))]
                placed = []
                for i, beat in enumerate(meta.get("beats", [])):
                    placed.append(
                        dict(
                            id=pid if i == 0 else f"{pid}.{i + 1}", beat=beat, scene=sid
                        )
                    )
                order.extend(placed)
                rows.append(
                    dict(
                        id=pid,
                        scene=sid,
                        number=len(rows) + 1,
                        revision=digest([page, meta])[:16],
                        kind=kind,
                        heading=page["heading"] if page else meta["title"],
                        title=meta.get("title", page and page["heading"]),
                        blocks=blocks,
                        intervals=intervals,
                        blockSpans=spans,
                        purpose=meta.get("purpose", "Purpose awaits review."),
                        turn=meta.get("turn", "Turn awaits review."),
                        beats=placed,
                    )
                )
            for index, row in enumerate(rows):
                row["prefix"] = [
                    [r["id"], r["scene"], r["beats"]] for r in rows[: index + 1]
                ]
                row["measured"] = [
                    b["id"]
                    for b in row["blocks"]
                    if "measured" in config["timing"].get(b["id"], {})
                ]
            board[episode] = dict(rows=rows, clock=total(rows, config["target"]))
        orders[cut] = order
        output[cut] = board
    return output, orders


def block_review(block, scene, config, evidence):
    key = block["id"]
    mark = config["blocks"].get(key, {})
    mode = mark.get("mode", "invention")
    check(
        mode
        in (
            "verbatim",
            "paraphrase",
            "compression",
            "invention",
            "relocation",
            "omission",
        ),
        "Unknown adaptation mode",
    )
    issues = []
    saved = config["reviewed"].get(key)
    if saved != digest(block):
        issues.append("Edited wording or cue — unassessed; renew the wording review.")
    meta = config["scenes"].get(scene, {})
    beats = mark.get("sources", meta.get("sources", meta.get("beats", [])))
    if mark.get("beat") and mark["beat"] not in beats:
        beats = [*beats, mark["beat"]]
    if any(not evidence["current"].get(b, False) for b in beats):
        issues.append("Original occurrence or revision changed; reverify this block.")
    registered = mark.get("registered", {})
    if registered and (
        block["cue"] != registered.get("speaker")
        or any(mark.get(k) != v for k, v in registered.items())
    ):
        issues.append(
            "Attribution review: Nia gives testimony; the guard heard it. A guard sighting is unestablished."
        )
    if mode == "verbatim":
        phrase = mark["phrase"]
        exact = any(phrase in p["quote"] for p in config["pins"].get(mark["beat"], []))
        expected = phrase + "." if mark.get("terminalPeriod", False) else phrase
        if (
            not phrase
            or not exact
            or block["text"] != expected
            or block["text"] != mark["sourceText"]
        ):
            issues.append("Verbatim wording requires exact source review.")
    if (
        block["cue"].casefold() in {n.casefold() for n in config["concealedCues"]}
        and scene == "crossing"
    ):
        issues.append("Concealed speaker cue at midnight; withhold before disclosure.")
    return dict(mode=mode if not issues else "unassessed", issues=issues, sources=beats)


def stamp(row, cut, episode, index, config, block, span, public):
    # Bind public context, literal text including cue, timing and original source selection.
    marks = config["blocks"].get(block["id"], {})
    meta = config["scenes"][row["scene"]]
    pins = {
        k: config["pins"][k]
        for k in marks.get("sources", meta.get("sources", meta["beats"]))
    }
    return digest(
        [
            config["universe"],
            cut,
            episode,
            index,
            row["id"],
            row["scene"],
            row["heading"],
            row["prefix"],
            config["telling"],
            block,
            span,
            config["timing"].get(block["id"], {}),
            marks,
            pins,
            public,
        ]
    )


def restricted(board, selected, config, analysis, card, grants):
    """Only matching per-placement approvals can add fields to the recipient projection."""
    empty = dict(version=1, status="withheld", blocks=[], references=[])
    g = grants.get(selected)
    if not g:
        return empty
    episode = g["episode"]
    rows = board[selected][episode]["rows"]
    index = next((i for i, r in enumerate(rows) if r["id"] == g["placement"]), -1)
    if index < 0:
        return empty
    row = rows[index]
    if (
        row["scene"] != "crossing"
        or row["id"] != "pS2"
        or card.get("version") != 1
        or not row["beats"]
        or row["beats"][0]["beat"] != "S2"
    ):
        return empty
    public = g["context"]
    if (
        digest([selected, episode, index, row["id"], row["heading"], public])
        != g["contextApproval"]
    ):
        return empty
    if not set(public["continuity"]).issubset(card["framing"]):
        return empty
    designs = {d["designRevision"]: d for d in card["designs"]}
    refs = [designs[k] for k in g["references"] if k in designs]
    blocks = []
    for block, span in zip(row["blocks"], row["blockSpans"]):
        entry = g["blocks"].get(block["id"])
        if (
            not entry
            or analysis[block["id"]]["issues"]
            or any(
                k not in designs or k not in g["references"] for k in entry["requires"]
            )
        ):
            continue
        expected = stamp(row, selected, episode, index, config, block, span, public)
        if entry["approval"] == digest([expected, entry["requires"]]):
            blocks.append(
                dict(cue=block["cue"], text=block["text"], estimatedSeconds=span)
            )
    if not blocks:
        return empty
    return dict(
        version=1, status="released", context=public, blocks=blocks, references=refs
    )
