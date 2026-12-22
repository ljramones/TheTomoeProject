"""Owner-local evidence index and reversible visual decisions for a bounded edition."""

import copy
import fcntl
import json
from pathlib import Path
import re
import subprocess
import sys
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts/reader"))
import edition as reader
import route
from selection import need

read, save, digest = reader.load, reader.save, reader.digest
FIXTURE = ROOT / "examples/design"
OPTIONS = {
    "spacing": ["near", "apart"],
    "scale": ["low", "high"],
    "carry": ["left", "right"],
    "surface": ["dry", "wet"],
}
USES = {
    "spacing": ["paired", "contact", "opening"],
    "scale": ["paired", "animal", "eyelines", "contact", "opening"],
    "carry": ["figure", "equipment", "opening"],
    "surface": ["arrival", "arrival-detail"],
}
INTERPRETATIONS = [
    "unreviewed",
    "direct description",
    "testimony",
    "inference",
    "figurative",
    "conflicting",
    "explicit negative",
    "unknown",
]


def workfiles():
    git = subprocess.check_output(
        ["git", "-C", ROOT, "rev-parse", "--path-format=absolute", "--git-common-dir"],
        text=True,
    ).strip()
    return Path(git).parent / "workfiles"


def authorized(source):
    if source == "invented":
        return read(FIXTURE / "edition.json"), "invented"
    need(source == "private", "Unknown edition")
    root = workfiles() / "reader-010d"
    need(
        not any(
            (root / mode / "lease.json").exists() for mode in ("real", "synthetic")
        ),
        "Offline private edition requires a stopped reader",
    )
    route.binding(root)
    prop = reader.checked_real(root)
    stamp = route.trial_stamp(root)
    need(
        read(root / "route/trial.json") == stamp
        and read(root / "route/real-verified.json")
        == dict(edition=prop["edition"], binding=stamp),
        "Supported reader qualification is stale",
    )
    data = read(root / "real/edition.json")
    approval = read(root / "real/approval.json")
    need(
        digest(data) == approval["export"]
        and [len(c) for c in data["chapters"]] == [97, 155]
        and all(c[4] == "" for c in data["chapters"]),
        "Approved materialized boundaries differ",
    )
    return data, digest([approval, stamp])


def config_ok(cfg):
    need(
        isinstance(cfg, dict) and re.fullmatch("[a-z0-9-]{1,64}", cfg["world"]),
        "Invalid world",
    )
    seen = set()
    for s in cfg["subjects"]:
        need(
            re.fullmatch("[a-z0-9-]{1,32}", s["id"])
            and s["id"] not in seen
            and s["role"] in ("figure", "animal", "support", "setting", "object")
            and 0 < len(s["label"]) <= 90
            and 1 <= len(s["terms"]) <= 20
            and all(type(t) is str and 0 < len(t) <= 80 for t in s["terms"]),
            "Invalid subject",
        )
        seen.add(s["id"])
    for role in ("figure", "animal", "support", "setting"):
        need(
            sum(s["role"] == role for s in cfg["subjects"]) == 1,
            "Expected one subject per main role",
        )


def anchor(chapters, parts, c, p, a, b):
    need(
        all(type(x) is int for x in (c, p, a, b))
        and 1 <= c <= len(chapters)
        and 1 <= p <= len(chapters[c - 1]),
        "Wrong paragraph",
    )
    text = chapters[c - 1][p - 1]
    need(0 <= a < b <= len(text), "Invalid selection")
    indexes = [
        n for cc, pp, n, lo, hi in parts if (cc, pp) == (c, p) and lo < b and hi > a
    ]
    need(indexes, "Missing reader part")
    return dict(
        chapter=c,
        paragraph=p,
        start=a,
        end=b,
        parts=indexes,
        signature=digest(text[a:b]),
    )


def lookup(data, cfg):
    queries = [(s["id"], term) for s in cfg["subjects"] for term in s["terms"]]
    proc = subprocess.run(
        ["java", "-cp", ROOT / "target/tomoe.jar", "tomoe.archive.DesignLookup"],
        input=json.dumps(
            dict(chapters=data["chapters"], queries=[q for _, q in queries])
        ).encode(),
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
    )
    need(proc.returncode == 0, "Build the offline design lookup first")
    ranked = json.loads(proc.stdout)
    evidence = {}
    for (subject, term), hits in zip(queries, ranked["hits"], strict=True):
        for index in hits:
            c, p, _, lo, hi = ranked["parts"][index]
            text = data["chapters"][c - 1][p - 1]
            for m in re.finditer(r"(?<!\w)" + re.escape(term) + r"(?!\w)", text, re.I):
                if not lo <= m.start() < hi:
                    continue
                span = anchor(data["chapters"], ranked["parts"], c, p, *m.span())
                key = digest([data["edition"], subject, span])[:20]
                evidence[key] = dict(id=key, subject=subject, span=span)
    return ranked["parts"], list(evidence.values())


def empty():
    return dict(
        options={k: v[0] for k, v in OPTIONS.items()},
        approved={},
        released={},
        reviews={},
        added=[],
    )


def prepare(store, mode, config=None):
    data, authority = authorized(mode)
    cfg = read(config or FIXTURE / "subjects.json")
    config_ok(cfg)
    need(mode == "invented" or config is not None, "Supply private subject seeds")
    parts, evidence = lookup(data, cfg)
    base = store / mode
    base.mkdir(parents=True, exist_ok=True, mode=0o700)
    import tempfile

    folder = Path(tempfile.mkdtemp(prefix="edition-", dir=base))
    save(
        folder / "book.json",
        dict(
            schema="visual/author-study.v1",
            mode=mode,
            config=cfg,
            authority=authority,
            edition=digest(data),
            parts=parts,
            evidence=evidence,
        ),
    )
    save(
        folder / "history.json",
        [dict(time=now(), action="build", state=empty(), actor="deterministic build")],
    )
    authorized_now(folder)
    save(base / "current.json", folder.name)
    return folder


def now():
    return datetime.now(timezone.utc).isoformat()


def authorized_now(folder):
    meta = read(folder / "book.json")
    need(folder.parent.name == meta["mode"], "Edition installation differs")
    data, authority = authorized(meta["mode"])
    need(
        meta["authority"] == authority and meta["edition"] == digest(data),
        "Withdrawn or stale edition",
    )
    return meta, data["chapters"]


def current(store, mode):
    name = read(store / mode / "current.json")
    need(
        isinstance(name, str) and re.fullmatch(r"edition-[a-zA-Z0-9_-]+", name),
        "Invalid edition locator",
    )
    folder = store / mode / name
    need(not folder.is_symlink() and folder.is_dir(), "Unavailable edition")
    return folder


def design_revision(meta, state, key):
    # A scene state has its own applicability. A camera toggle is never an identity revision.
    return digest(
        [
            meta["config"]["world"],
            key,
            state["options"][key],
            "arrival" if key == "surface" else "construction",
        ]
    )[:20]


def evidence_rows(meta, chapters, state):
    rows = []
    for item in meta["evidence"] + state["added"]:
        span = item["span"]
        c, p, a, b = (span[k] for k in ("chapter", "paragraph", "start", "end"))
        need(span == anchor(chapters, meta["parts"], c, p, a, b), "Stale citation")
        paragraph = chapters[c - 1][p - 1]
        review = state["reviews"].get(item["id"], {})
        rows.append(
            dict(
                **item,
                association=review.get("association", "unresolved"),
                interpretation=review.get("interpretation", "unreviewed"),
                observer=review.get("observer", "unknown"),
                feature=review.get("feature", ""),
                applicability=review.get("applicability", "unknown"),
                basis=review.get("basis", "unassigned"),
                visibility=review.get("visibility", "author only"),
                wording=paragraph[a:b],
                context=paragraph,
                before=chapters[c - 1][p - 2] if p > 1 else "",
                after=chapters[c - 1][p] if p < len(chapters[c - 1]) else "",
            )
        )
    return rows


def picture(meta, state):
    world = meta["config"]["world"]
    designs = []
    for key in OPTIONS:
        rev = design_revision(meta, state, key)
        approved = state["approved"].get(key) == rev
        designs.append(
            dict(
                id=world + "/" + key,
                revision=rev,
                role={
                    "spacing": "blocking",
                    "scale": "relative proportion",
                    "carry": "costume attachment",
                    "surface": "scene state",
                }[key],
                view="paired staging" if key in ("spacing", "scale") else "detail",
                state=state["options"][key],
                placements=USES[key],
                dependencies={},
                focus=key,
                composition="shared ground plane",
                aspect="16:9",
                audience="author",
                rights="local study",
                approval="approved design"
                if approved
                else "temporary drawing assumption",
                invalidate=["revision", "placement", "dependency", "rights"],
                external=False,
            )
        )
    pins = {
        d["id"]: d["revision"]
        for d in designs
        if d["focus"] in ("carry", "spacing", "scale")
    }
    designs.append(
        dict(
            id=world + "/opening",
            revision=digest(pins)[:20],
            role="composed opening",
            view="paired staging",
            state="neutral",
            placements=["opening", "matched cut"],
            dependencies=pins,
            focus="distance and eyeline",
            composition="match travel, scale and ground",
            aspect="16:9",
            audience="author",
            rights="local study",
            approval="adaptation proposal",
            invalidate=["dependency revision", "camera", "disclosure"],
            external=False,
        )
    )
    return dict(schema="visual/design-manifest.v1", world=world, designs=designs)


def view(folder):
    meta, chs = authorized_now(folder)
    h = read(folder / "history.json")
    state = h[-1]["state"]
    rows = evidence_rows(meta, chs, state)
    coverage = []
    for c, paragraphs in enumerate(chs, 1):
        found = [r for r in rows if r["span"]["chapter"] == c]
        coverage.append(
            dict(
                chapter=c,
                paragraphs=len(paragraphs),
                candidates=len(found),
                candidateParagraphs=len(set(r["span"]["paragraph"] for r in found)),
                reviewed=sum(r["interpretation"] != "unreviewed" for r in found),
                unresolved=sum(r["association"] == "unresolved" for r in found),
                uncovered=[
                    s["label"]
                    for s in meta["config"]["subjects"]
                    if not any(r["subject"] == s["id"] for r in found)
                ],
            )
        )
    return dict(
        mode=meta["mode"],
        subjects=meta["config"]["subjects"],
        coverage=coverage,
        evidence=rows,
        manifest=picture(meta, state),
        options=state["options"],
        affected=USES,
        sequence=len(h),
        treatmentNotes=meta["config"].get("treatmentNotes", []),
        decisions=[
            dict(
                time=e["time"],
                action=e["action"],
                key=e.get("key"),
                value=e.get("value"),
                actor=e.get("actor", "local operator"),
                reason=e.get("reason", ""),
            )
            for e in h
        ],
        breakdown=dict(
            status="Adaptation proposal; co-presence unverified",
            references=["figure", "animal", "setting"],
            readiness="provisional",
            audience="author",
            external=False,
        ),
    )


def change(folder, req):
    with (folder / "decisions.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        meta, chs = authorized_now(folder)
        history = read(folder / "history.json")
        need(
            req.get("sequence") == len(history),
            "Edition changed; reload before editing",
        )
        state = copy.deepcopy(history[-1]["state"])
        action = req["action"]
        key = req.get("key")
        reason = req.get("reason", "")
        need(isinstance(reason, str) and len(reason) <= 1000, "Invalid decision note")
        if action in ("revise", "approve", "withdraw", "release", "defer"):
            need(key in OPTIONS, "Unknown design")
            rev = design_revision(meta, state, key)
            if action == "revise":
                need(req["value"] in OPTIONS[key], "Invalid alternative")
                if state["options"][key] != req["value"]:
                    state["options"][key] = req["value"]
                    state["approved"].pop(key, None)
                    state["released"].pop(key, None)
            elif action == "approve":
                need(reason.strip(), "Record the basis for the design choice")
                state["approved"][key] = rev
            elif action == "withdraw":
                state["approved"].pop(key, None)
                state["released"].pop(key, None)
            elif action == "release":
                need(
                    meta["mode"] == "invented"
                    and state["approved"].get(key) == rev
                    and key == "scale",
                    "Only the invented approved scale card has a restricted projection",
                )
                state["released"][key] = rev
        elif action in ("restore", "undo"):
            old = (
                empty()
                if action == "restore"
                else copy.deepcopy(history[max(0, len(history) - 2)]["state"])
            )
            old["approved"] = {
                k: v
                for k, v in old["approved"].items()
                if state["approved"].get(k) == v
            }
            old["released"] = {
                k: v
                for k, v in old["released"].items()
                if state["released"].get(k) == v
            }
            state = old
        elif action in ("add", "review"):
            ids = [s["id"] for s in meta["config"]["subjects"]]
            if action == "add":
                need(req["subject"] in ids, "Unknown subject")
                span = anchor(
                    chs,
                    meta["parts"],
                    *[req[k] for k in ("chapter", "paragraph", "start", "end")],
                )
                c, p, a, b = (span[k] for k in ("chapter", "paragraph", "start", "end"))
                need(chs[c - 1][p - 1][a:b] == req["wording"], "Exact wording differs")
                ident = digest([meta["edition"], req["subject"], span])[:20]
                need(
                    not any(
                        r["subject"] == req["subject"] and r["span"] == span
                        for r in meta["evidence"] + state["added"]
                    ),
                    "Span already indexed",
                )
                state["added"].append(dict(id=ident, subject=req["subject"], span=span))
            else:
                need(
                    any(r["id"] == key for r in meta["evidence"] + state["added"]),
                    "Unknown citation",
                )
                need(
                    req["association"] in ["unresolved"] + ids
                    and req["interpretation"] in INTERPRETATIONS,
                    "Invalid attribution",
                )
                basis = req.get("basis", "unassigned")
                visibility = req.get("visibility", "author only")
                need(
                    basis
                    in (
                        "unassigned",
                        "author fact",
                        "adaptation proposal",
                        "temporary assumption",
                    )
                    and visibility in ("author only", "placement review required"),
                    "Invalid design authority",
                )
                fields = (
                    "association",
                    "interpretation",
                    "observer",
                    "feature",
                    "applicability",
                )
                need(
                    all(isinstance(req[k], str) and len(req[k]) <= 240 for k in fields),
                    "Invalid evidence note",
                )
                state["reviews"][key] = dict(
                    {k: req[k] for k in fields}, basis=basis, visibility=visibility
                )
        else:
            raise ValueError("Unknown action")
        authorized_now(folder)
        save(
            folder / "history.json",
            history
            + [
                dict(
                    time=now(),
                    action=action,
                    key=key,
                    value=req.get("value"),
                    actor="local operator",
                    reason=reason,
                    state=state,
                )
            ],
        )
