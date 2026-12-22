"""Local artistic intake, stage-bound revisions and an allowlisted text-only preview."""

import hashlib
import io
import re
from pathlib import Path
from design.book import digest, need, read
from .chronology import applies, resolve

ROLES = ("identity", "wardrobe", "pose", "composition", "style")
KINDS = ("artwork", "technical proxy", "metadata rehearsal")
USES = ("depiction", "identity reference")
FEATURES = (
    "eyes",
    "expression",
    "jaw",
    "hair",
    "wardrobe",
    "build",
    "mark",
    "skin",
    "pose",
    "lighting",
    "framing",
)


def intake(inbox, filename, technical=(), proxy=False):
    from PIL import Image

    need(
        isinstance(filename, str) and Path(filename).name == filename,
        "Choose a file in the local inbox",
    )
    path = inbox / filename
    need(
        not path.is_symlink() and path.is_file() and path.stat().st_size <= 24_000_000,
        "Invalid original",
    )
    raw = path.read_bytes()
    key = hashlib.sha256(raw).hexdigest()
    with Image.open(io.BytesIO(raw)) as im:
        need(
            im.format in ("JPEG", "PNG")
            and im.width * im.height <= 25_000_000
            and not getattr(im, "is_animated", False),
            "Use a bounded still",
        )
        mime = "image/jpeg" if im.format == "JPEG" else "image/png"
        transparent = "A" in im.getbands() or "transparency" in im.info
        im.verify()
    with Image.open(io.BytesIO(raw)) as im:
        pixels = digest(
            [im.size, hashlib.sha256(im.convert("RGBA").tobytes()).hexdigest()]
        )
    if proxy:
        return key, pixels
    need(
        key not in technical and pixels not in technical, "Registered technical drawing"
    )
    entry = read(inbox / "art-register.json").get(key, {})
    need(
        entry.get("kind") == "original artwork"
        and entry.get("localRights") is True
        and entry.get("nonProxyAttested") is True
        and entry.get("role") in ROLES,
        "Unverified artistic provenance or rights",
    )
    return (
        key,
        raw,
        dict(
            pixels=pixels,
            role=entry["role"],
            provenance=entry.get("provenance") or "unknown",
            rights="local only",
            mime=mime,
            transparent=transparent,
            creator=entry.get("creator", "unknown"),
            settings=entry.get("settings", "unknown"),
        ),
    )


def classification(inbox):
    path = inbox / "classification.json"
    return read(path) if path.is_file() else {"technical": [], "roles": {}}


def classify(inbox, raw_key, pixels, role, owner, preview):
    import fcntl
    from design.book import save

    with (inbox / "classification.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        record = classification(inbox)
        if role == "technical":
            record["technical"] = sorted(set(record["technical"]) | {raw_key, pixels})
        else:
            need(
                not {pixels, raw_key}.intersection(record["technical"]),
                "Known technical media",
            )
            meaning = [role, owner if role == "identity" else None]
            need(
                record["roles"].get(pixels, meaning) == meaning,
                "This original already has another role or subject",
            )
            record["roles"][pixels] = meaning
        if not preview:
            save(inbox / "classification.json", record)


def feedback(text):
    locks = []
    changes = []
    unparsed = []
    for part in re.split(r"[.!?;\n]+", text.strip()):
        clause = part.strip()
        if not clause:
            continue
        if re.match(r"(keep|preserve|retain|lock)\b", clause, re.I):
            found = [f for f in FEATURES if re.search(r"\b" + f + r"\b", clause, re.I)]
            if found:
                locks.extend(found)
            else:
                unparsed.append(clause)
        elif re.match(r"(make|remove|take|change|try|add|narrow)\b", clause, re.I):
            changes.append(clause)
        else:
            unparsed.append(clause)
    return dict(locks=list(dict.fromkeys(locks)), changes=changes, unassigned=unparsed)


def dependencies(state, person, point):
    relevant = {
        k: v
        for k, v in state["claims"].items()
        if v["subject"] == person
        and v["review"] in ("accepted", "disputed")
        and applies(state, v, point) != "outside"
    }
    return digest(
        [
            point["chronological"],
            point["physical"],
            point["target"],
            point["order"],
            state["people"][person].get("locks", []),
            relevant,
        ]
    )


def revision(state, req, kind, asset=None):
    who = req["person"]
    selector = req["selector"]
    point = resolve(state, who, **selector)
    parent = req.get("parent")
    if parent:
        need(
            parent in state["art"] and state["art"][parent]["person"] == who,
            "Parent identity differs",
        )
    base = state["art"].get(parent, {})
    refs = req.get("references", base.get("references", []))
    need(isinstance(refs, list) and len(refs) <= 5, "Invalid reference list")
    for ref in refs:
        other = state["art"].get(ref["revision"])
        need(
            ref["role"] in ROLES
            and other
            and other["kind"] == "artwork"
            and other["assetRole"] == ref["role"]
            and current(state, other),
            "Invalid artistic reference",
        )
        if ref["role"] == "identity":
            need(
                other["person"] == who and approved(state, other, "identity reference"),
                "Identity use unavailable",
            )
    base_brief = req.get("brief", base.get("baseBrief", base.get("brief", "")))
    brief = base_brief
    need(isinstance(brief, str) and len(brief) <= 5000, "Invalid brief")
    selected = req.get("features", base.get("features", []))
    need(
        isinstance(selected, list) and len(selected) == len(set(selected)),
        "Choose individual features",
    )
    feature_values = []
    for id in selected:
        c = state["claims"][id]
        need(
            c["subject"] == who
            and c["review"] == "accepted"
            and applies(state, c, point) == "common",
            "Feature unavailable at this moment",
        )
        feature_values.append(
            c["feature"]
            + ": "
            + ("no " if c["polarity"] == "negative" else "")
            + c["value"]
        )
    frame = req.get("framing", base.get("framing", ""))
    wardrobe = req.get("wardrobe", base.get("wardrobe", ""))
    exclusions = req.get("exclusions", base.get("exclusions", ""))
    need(
        all(
            isinstance(x, str) and len(x) <= 1500 for x in (frame, wardrobe, exclusions)
        ),
        "Invalid art direction",
    )
    raw_feedback = req.get("feedback", "")
    plan = feedback(raw_feedback)
    for key in ("locks", "changes", "unassigned"):
        if key in req:
            plan[key] = req[key]
        need(
            isinstance(plan[key], list)
            and all(isinstance(x, str) and len(x) <= 1000 for x in plan[key]),
            "Invalid revision direction",
        )
    plan["locks"] = list(
        dict.fromkeys(
            state["people"][who].get("locks", [])
            + base.get("direction", {}).get("locks", [])
            + plan["locks"]
        )
    )
    if plan["locks"] or plan["changes"]:
        brief = "\n".join(
            x
            for x in (
                brief,
                "Preserve: " + ", ".join(plan["locks"]) if plan["locks"] else "",
                "Requested changes: " + "; ".join(plan["changes"])
                if plan["changes"]
                else "",
            )
            if x
        )
    brief = "\n".join(
        x
        for x in (
            brief,
            "Features: " + "; ".join(feature_values) if feature_values else "",
            "Wardrobe: " + wardrobe if wardrobe else "",
            "Framing: " + frame if frame else "",
            "Withhold: " + exclusions if exclusions else "",
        )
        if x
    )
    conflicts = [
        x
        for x in plan["changes"]
        if any(
            f in x.lower()
            for f in plan["locks"] + state["people"][who].get("locks", [])
        )
    ]
    if any(
        re.search(r"\b(age|older|younger|wardrobe|armour|armor|coat)\b", x, re.I)
        for x in plan["changes"]
    ):
        conflicts.append("Review age and scene wardrobe before approval")
    for id in selected:
        feature = state["claims"][id]["feature"]
        if any(feature.lower() in x.lower() for x in plan["changes"]):
            conflicts.append("Review change to approved " + feature)
    production = None
    if req.get("productionRecord"):
        link = req["productionRecord"]
        registered = state.get("designs", {}).get(link["design"])
        need(
            registered
            and link["revision"] == registered["revision"]
            and isinstance(link["placements"], list)
            and set(link["placements"]) <= set(registered["placements"]),
            "Unknown production use or stale design revision",
        )
        production = dict(
            design=link["design"],
            revision=link["revision"],
            placements=list(link["placements"]),
        )
    ident = "attempt-" + str(len(state["art"]) + 1)
    row = dict(
        id=ident,
        person=who,
        parent=parent,
        selector=selector,
        stage=point["target"],
        kind=kind,
        variant=req.get("variant", "master"),
        baseBrief=base_brief,
        brief=brief,
        treatment=req.get("treatment", "undecided"),
        features=selected,
        framing=frame,
        wardrobe=wardrobe,
        exclusions=exclusions,
        references=refs,
        feedback=raw_feedback,
        direction=plan,
        conflicts=conflicts,
        signature=dependencies(state, who, point),
        asset=None,
        assetRole=None,
        status="candidate",
        reviewNotes=[],
        production=production,
        accounting="unchanged",
        external=False,
        spend=False,
        finalProduction=False,
    )
    if asset:
        row.update(asset)
    state["art"][ident] = row
    return ident


def current(state, row):
    if not row.get("available", True) or row["signature"] != dependencies(
        state, row["person"], resolve(state, row["person"], **row["selector"])
    ):
        return False
    link = row.get("production")
    if (
        link
        and state.get("designs", {}).get(link["design"], {}).get("revision")
        != link["revision"]
    ):
        return False
    for ref in row["references"]:
        source = state["art"].get(ref["revision"])
        if not source or not current(state, source) or source["status"] == "rejected":
            return False
        if (
            ref["role"] == "identity"
            and state["approvals"].get(approval_slot(source, "identity reference"))
            != source["id"]
        ):
            return False
    return True


def approval_slot(row, use):
    return digest(
        [
            row["person"],
            row["stage"],
            row["selector"].get("moment"),
            row["variant"],
            use,
        ]
    )


def approved(state, row, use):
    return state["approvals"].get(approval_slot(row, use)) == row["id"] and current(
        state, row
    )


def eligible(state, row, point):
    if (
        row["kind"] != "artwork"
        or row["assetRole"] != "identity"
        or not approved(state, row, "depiction")
    ):
        return False
    if row["person"] != point["person"] or row["stage"] != point["target"]:
        return False
    own = resolve(state, row["person"], **row["selector"])
    if own["story"]:
        return own["story"] == point["story"]
    if point["target"] is None:
        return (
            not state["people"][point["person"]]["recurring"]
            and not row["selector"]
            and not point["moment"]
            and not point["chronological"]
        )
    # A stable age baseline may carry forward. A subsequent scene-specific change needs a new study.
    relevant = lambda p: {
        k
        for k, c in state["claims"].items()
        if c["subject"] == point["person"]
        and c["review"] == "accepted"
        and applies(state, c, p) == "common"
    }
    return relevant(own) == relevant(point)


def review_art(state, req):
    row = state["art"][req["revision"]]
    action = req["action"]
    use = req.get("use", "depiction")
    need(use in USES, "Unrecognized use")
    if action == "approve art":
        need(
            row["kind"] == "artwork"
            and row["asset"]
            and row["assetRole"] == "identity"
            and row["provenance"]["provenance"] != "unknown"
            and current(state, row)
            and row["status"] != "rejected"
            and (not row["conflicts"] or req.get("acknowledge") is True),
            "Artwork, scope or review incomplete",
        )
        need(
            row["stage"] is not None
            or row["selector"].get("moment")
            or not state["people"][row["person"]]["recurring"],
            "Choose a definite period or scene",
        )
        state["approvals"][approval_slot(row, use)] = row["id"]
    elif action == "rehearse acceptance":
        need(row["kind"] == "metadata rehearsal", "Expected a metadata rehearsal")
        row["status"] = "rehearsed only"
        state["approvals"][approval_slot(row, "rehearsal")] = row["id"]
    elif action == "reject art":
        row["status"] = "rejected"
        state["approvals"] = {
            k: v for k, v in state["approvals"].items() if v != row["id"]
        }
    elif action == "withdraw art":
        slot = approval_slot(row, use)
        if state["approvals"].get(slot) == row["id"]:
            del state["approvals"][slot]
    row["reviewNotes"].append(req["reason"])


def projection(state, point, telling, audience="restricted", cut="default"):
    # No labels, source strings, revision identifiers, images or unreviewed free text.
    words = []
    for c in state["claims"].values():
        if (
            c["subject"] == point["person"]
            and c["review"] == "accepted"
            and c["layer"] == "screen"
            and c.get("recipient", "restricted") == audience
            and c.get("tellingId", "default") == cut
            and c["disclosure"] is not None
            and c["disclosure"] <= telling
            and applies(state, c, point) == "common"
        ):
            words.extend(c.get("publicTerms", []))
    return dict(description=", ".join(sorted(set(words))), transmission="blocked")
