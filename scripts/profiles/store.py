"""One local decision journal bound to the currently qualified source edition."""

import copy
import fcntl
import hashlib
import os
import re
from design import book
from . import extract, portraits
from .chronology import resolve, applies, age_range, precedes
from design.book import need, digest, read, save

FIXTURE = book.ROOT / "examples/profiles/atlas.json"
ACTIONS = (
    "accept",
    "reject",
    "dispute",
    "defer",
    "correct",
    "reassign",
    "split",
    "merge duplicate",
    "manuscript note",
)
PUBLIC_TERMS = {
    "neutral expression",
    "profile view",
    "front view",
    "three-quarter view",
    "soft light",
    "plain background",
    "green coat",
    "brown eyes",
    "grey eyes",
    "dark hair",
    "short hair",
    "unadorned costume",
}
LAYERS = ("source", "author", "screen")
CATEGORIES = (
    "physical",
    "relationship",
    "movement",
    "voice",
    "mannerism",
    "costume",
    "state",
    "disguise",
    "personality",
)


def root(mode):
    need(mode in ("private", "invented"), "Invalid installation")
    return book.workfiles() / "profiles-017a" / mode


def inputs(folder):
    if folder.name == "invented":
        cfg = read(FIXTURE)
        return cfg, digest({k: v for k, v in cfg.items() if k != "volumes"}), None, None
    need(folder.name == "private", "Invalid installation")
    base = book.current(book.workfiles() / "design-016", "private")
    meta, chapters = book.authorized_now(base)
    cfg = read(folder.parent / "author-rules.json")
    lookup = {r["id"]: r for r in meta["config"]["subjects"]}
    for key, p in cfg["people"].items():
        if key in lookup:
            p.update(name=lookup[key]["label"], aliases=lookup[key]["terms"])
    return (
        cfg,
        digest([meta["authority"], meta["edition"], meta["config"]["world"], cfg]),
        (base, meta),
        chapters,
    )


def open_state(folder):
    cfg, pin, source, chs = inputs(folder)
    history = read(folder / "journal.json")
    need(
        history["authority"] == pin
        or (folder.name == "invented" and history["authority"] == digest(cfg)),
        "Edition or authority has changed",
    )
    if folder.name == "invented":
        for identifier, record in history["entries"][-1]["state"]["sources"].items():
            volumes = [v for v in cfg["volumes"] if v["id"] == identifier]
            need(
                len(volumes) == 1
                and digest([volumes[0]["paragraphs"]]) == record["pin"]
                and record.get("placementPin", digest(volumes[0]["moments"]))
                == digest(volumes[0]["moments"]),
                "Invented source was replaced",
            )
    active = history["entries"][-1]["state"]
    if source:
        base, meta = source
        manifest = book.picture(meta, read(base / "history.json")[-1]["state"])
        from design.handoff import validate_manifest

        validate_manifest(manifest)
    else:
        manifest = cfg.get("manifest", {"designs": []})
        if manifest["designs"]:
            from design.handoff import validate_manifest

            validate_manifest(manifest)
    active["designs"] = {
        d["id"]: dict(
            revision=d["revision"], placements=d["placements"], role=d["role"]
        )
        for d in manifest["designs"]
    }
    for r in active["art"].values():
        if r["kind"] != "artwork":
            continue
        valid = False
        try:
            att = r["provenance"]
            classification = portraits.classification(folder.parent / "inbox")
            registered = read(folder.parent / "inbox/art-register.json").get(
                r["asset"], {}
            )
            valid = (
                registered.get("kind") == "original artwork"
                and registered.get("nonProxyAttested") is True
                and registered.get("localRights") is True
                and registered.get("role") == r["assetRole"]
                and (registered.get("provenance") or "unknown") == att["provenance"]
                and att["pixels"] not in history.get("technical", [])
                and att["pixels"] not in classification["technical"]
                and classification["roles"].get(att["pixels"])
                == [
                    r["assetRole"],
                    folder.name + "/" + r["person"]
                    if r["assetRole"] == "identity"
                    else None,
                ]
                and hashlib.sha256(
                    (folder / "originals" / r["asset"]).read_bytes()
                ).hexdigest()
                == r["asset"]
            )
        except (OSError, KeyError, ValueError):
            pass
        r["available"] = valid
    return history, cfg, source, chs


def initialize(folder):
    folder.mkdir(parents=True, exist_ok=True, mode=0o700)
    with (folder / "edit.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if (folder / "journal.json").exists():
            open_state(folder)
            return
        cfg, pin, _, _ = inputs(folder)
        state = dict(
            lead=cfg["lead"],
            people=cfg["people"],
            moments=cfg["moments"],
            claims={},
            sources={},
            notes=[],
            art={},
            approvals={},
            seen=[],
            reviewedSources=[],
            new=[],
            briefs={},
        )
        save(
            folder / "journal.json",
            dict(
                authority=pin,
                entries=[
                    dict(
                        action="register",
                        reason="Initial authorized scope",
                        date=book.now(),
                        state=state,
                    )
                ],
            ),
        )


def source_data(cfg, source, chs, identifier):
    if source:
        need(identifier == "selection", "Unapproved source")
        base, meta = source
        old = read(base / "history.json")[-1]["state"]
        return chs, {}, meta["parts"], book.evidence_rows(meta, chs, old)
    vol = next(v for v in cfg["volumes"] if v["id"] == identifier)
    return (
        [vol["paragraphs"]],
        {(1, i + 1): m for i, m in enumerate(vol["moments"])},
        None,
        [],
    )


def ingest(state, cfg, source, chs, identifier):
    chapters, positions, parts, reviewed = source_data(cfg, source, chs, identifier)
    people = copy.deepcopy(state["people"])
    for person in people.values():
        person["relationships"] = [
            r
            for r in person.get("relationships", [])
            if state["claims"].get(r["claim"], {}).get("review") == "accepted"
        ]
    found, parts = extract.extract(
        identifier, chapters, people, positions, parts, reviewed
    )
    sourcepin = digest(chapters)
    previous = state["sources"].get(identifier)
    need(
        not previous or previous["pin"] == sourcepin,
        "Source changed; explicitly qualify its new edition",
    )
    new = [k for k in found if k not in state["claims"]]

    def origin(v):
        return (
            v["wordingGroup"],
            v["feature"],
            v["subject"],
            v["moment"],
            v["polarity"],
            v["perspective"],
        )

    known = {
        origin(v): k for k, v in state["claims"].items() if v["review"] != "duplicate"
    }
    changes = []
    for k, row in found.items():
        if k not in state["claims"]:
            duplicate = known.get(origin(row))
            if duplicate:
                row.update(duplicateOf=duplicate, review="duplicate")
            else:
                changes.append(k)
                known[origin(row)] = k
            state["claims"][k] = row
        else:
            previous = state["claims"][k]
            if previous["review"] == "rejected":
                continue
            if (
                previous.get("suggestedSubjects", previous["possibilities"])
                != row["possibilities"]
            ):
                if previous["possibilities"] == row["possibilities"]:
                    previous.pop("suggestedSubjects", None)
                else:
                    previous["suggestedSubjects"] = row["possibilities"]
                changes.append(k)
            if previous.pop("staleAssociation", False):
                changes.append(k)
    for k, row in state["claims"].items():
        if (
            row["source"] == identifier
            and k not in found
            and row["method"]
            in ("ranked mention", "nearby clause", "linked design review")
            and row["review"] != "rejected"
            and not row.get("staleAssociation")
        ):
            row["staleAssociation"] = True
            changes.append(k)
    state["sources"][identifier] = dict(
        pin=sourcepin, parts=parts, paragraphs=sum(map(len, chapters))
    )
    if not source:
        state["sources"][identifier]["placementPin"] = digest(list(positions.values()))
    state["new"] = sorted(set(state["new"]) | set(changes))
    return new


def scope(req, state):
    who = req["person"]
    need(who in state["people"], "Unknown subject")
    selector = req.get("selector", {})
    need(
        isinstance(selector, dict)
        and set(selector) <= {"moment", "age", "stage", "at"}
        and sum(v is not None for v in selector.values()) <= 1,
        "Choose one story selector",
    )
    return resolve(state, who, **selector)


def cite(c, state, cfg, src, chs):
    if not c.get("span"):
        return None
    identifier = c["source"]
    chapters, *_ = source_data(cfg, src, chs, identifier)
    a = c["span"]
    span = book.anchor(
        chapters,
        state["sources"][identifier]["parts"],
        a["chapter"],
        a["paragraph"],
        a["start"],
        a["end"],
    )
    need(a == span, "Stale citation")
    p = chapters[a["chapter"] - 1][a["paragraph"] - 1]
    return dict(
        source=identifier,
        **{k: a[k] for k in ("chapter", "paragraph", "start", "end", "parts")},
        wording=p[a["start"] : a["end"]],
        paragraphText=p,
    )


def inserted(state, req, layer):
    point = scope(req, state)
    feature = req["feature"]
    value = req["value"]
    need(
        isinstance(feature, str)
        and feature.strip()
        and isinstance(value, str)
        and value.strip(),
        "Enter a feature and value",
    )
    from uuid import uuid4

    id = "detail-" + uuid4().hex
    state["claims"][id] = dict(
        id=id,
        subject=point["person"],
        possibilities=[point["person"]],
        feature=feature,
        category=req.get("category", "physical"),
        value=value,
        units=req.get("units"),
        polarity=req.get("polarity", "positive"),
        observer=req.get("observer", "author"),
        perspective=req.get("perspective", "author assertion"),
        context=req.get("context", "operator"),
        source=None,
        span=None,
        moment=req.get("moment"),
        persistence=req.get("persistence", "open"),
        endMoment=req.get("endMoment"),
        method="manual",
        layer=layer,
        review="candidate" if layer != "author" else "accepted",
        disclosure=None,
        wordingGroup=id,
    )
    validate_claim(state, state["claims"][id])
    return state["claims"][id]


def validate_claim(state, c):
    need(
        c["category"] in CATEGORIES
        and c["polarity"] in ("positive", "negative", "unknown")
        and c["persistence"] in ("enduring", "from event", "scene", "open")
        and (c["moment"] is None or c["moment"] in state["moments"])
        and (not c.get("endMoment") or c["endMoment"] in state["moments"])
        and all(
            isinstance(c[k], str) and 0 < len(c[k].strip()) <= 1500
            for k in ("feature", "value")
        ),
        "Invalid detail or timing",
    )


def modify(state, req, cfg, src, chs):
    action = req["action"]
    if action == "ingest":
        return ingest(state, cfg, src, chs, req["source"])
    if action in ACTIONS:
        c = state["claims"][req["id"]]
        if action in ("accept", "reject", "dispute", "defer"):
            if action == "accept":
                need(c["subject"] is not None, "Resolve the subject before accepting")
            c.pop("staleAssociation", None)
            c["review"] = {
                "accept": "accepted",
                "reject": "rejected",
                "dispute": "disputed",
                "defer": "deferred",
            }[action]
        elif action == "manuscript note":
            state["notes"].append(
                dict(
                    text=req["reason"],
                    claim=c["id"],
                    date=book.now(),
                    kind=action,
                    person=c["subject"],
                )
            )
        elif action == "reassign":
            need(req["person"] in state["people"], "Unknown subject")
            c["subject"] = req["person"]
            c["review"] = "candidate"
        elif action == "merge duplicate":
            primary = state["claims"][req["other"]]
            need(
                primary != c
                and primary["review"] != "duplicate"
                and primary["moment"] == c["moment"]
                and primary["wordingGroup"] == c["wordingGroup"]
                and primary["subject"] == c["subject"]
                and primary["feature"] == c["feature"]
                and primary["value"] == c["value"]
                and primary["polarity"] == c["polarity"],
                "Not duplicate evidence",
            )
            c["duplicateOf"] = primary["id"]
            c["review"] = "duplicate"
        elif action == "split":
            new = copy.deepcopy(c)
            new["id"] = "detail-" + str(len(state["claims"]) + 1)
            new.update(feature=req["feature"], value=req["value"], review="candidate")
            validate_claim(state, new)
            state["claims"][new["id"]] = new
        else:
            fields = req["fields"]
            need(
                fields
                and set(fields)
                <= set(
                    (
                        "feature",
                        "value",
                        "units",
                        "moment",
                        "persistence",
                        "polarity",
                        "observer",
                        "perspective",
                        "category",
                        "endMoment",
                    )
                ),
                "Invalid correction",
            )
            original = c.setdefault("original", {})
            for k in fields:
                original.setdefault(k, c.get(k))
            if c["layer"] == "screen":
                c.update(disclosure=None, publicTerms=[])
            c.update(fields)
            validate_claim(state, c)
            c["review"] = "accepted"
    elif action in ("author fact", "screen proposal", "highlight"):
        c = inserted(
            state,
            req,
            {
                "author fact": "author",
                "screen proposal": "screen",
                "highlight": "source",
            }[action],
        )
        if action == "highlight":
            ident = req["source"]
            chapters, *_ = source_data(cfg, src, chs, ident)
            ch, p, a, b = [req[k] for k in ("chapter", "paragraph", "start", "end")]
            span = book.anchor(chapters, state["sources"][ident]["parts"], ch, p, a, b)
            need(
                chapters[ch - 1][p - 1][a:b] == req["wording"],
                "Selection no longer matches",
            )
            c.update(
                span=span, source=ident, wordingGroup=digest(req["wording"].casefold())
            )
    elif action == "release terms":
        c = state["claims"][req["id"]]
        terms = req["terms"]
        telling = req["telling"]
        need(
            c["layer"] == "screen"
            and c["review"] == "accepted"
            and isinstance(terms, list)
            and terms
            and set(terms) <= PUBLIC_TERMS
            and type(telling) is int
            and telling >= 0,
            "Review an approved screen feature",
        )
        audience = req.get("recipient", "restricted")
        cut = req.get("tellingId", "default")
        need(
            audience in ("restricted", "director", "reader")
            and isinstance(cut, str)
            and 0 < len(cut) <= 64,
            "Invalid disclosure scope",
        )
        c.update(
            publicTerms=terms, disclosure=telling, recipient=audience, tellingId=cut
        )
    elif action == "mark reviewed":
        state["new"] = []
        state["reviewedSources"] = list(state["sources"])
    elif action == "note":
        state["notes"].append(
            dict(
                text=req["text"],
                person=req["person"],
                date=book.now(),
                kind="unresolved author prose",
            )
        )
    elif action == "relationship cue":
        owner = state["people"][req["person"]]
        other = req["other"]
        term = req["term"]
        need(
            other in state["people"]
            and other != req["person"]
            and isinstance(term, str)
            and 1 <= len(term) <= 80,
            "An evidence-linked relationship needs two subjects and a phrase",
        )
        c = state["claims"][req["id"]]
        need(
            c.get("span")
            and c["review"] == "accepted"
            and c["subject"] in (other, req["person"]),
            "Confirm the supporting evidence",
        )
        owner.setdefault("relationships", []).append(
            dict(other=other, term=term, claim=c["id"])
        )
    elif action == "opening":
        scope(req, state)
        state["opening"] = dict(person=req["person"], selector=req.get("selector", {}))
    elif action == "register":
        id = req["person"]
        need(
            re.fullmatch(r"[a-z][a-z0-9-]{0,39}", id) and id not in state["people"],
            "Choose a new subject ID",
        )
        state["people"][id] = dict(
            name=req["name"],
            aliases=[],
            targets=[],
            recurring=False,
            provisional=True,
            agingMode="unknown",
        )
    elif action in (
        "aging rule",
        "casting",
        "promote",
        "aliases",
        "lock features",
        "birth anchor",
        "age anchor",
        "stage",
        "link identity",
    ):
        p = state["people"][req["person"]]
        if action == "aging rule":
            mode = req["value"]
            need(
                mode in ("ordinary", "unknown", "plateau"),
                "Unknown physical aging rule",
            )
            p["agingMode"] = mode
            if mode == "plateau":
                need(
                    type(req["ceiling"]) is int and req["ceiling"] >= 0,
                    "Choose the physical baseline",
                )
                p["physicalCeiling"] = req["ceiling"]
            else:
                p.pop("physicalCeiling", None)
        elif action == "casting":
            p["casting"] = req["value"]
        elif action == "promote":
            p["recurring"] = True
        elif action == "stage":
            v = req["stage"]
            if type(v) is int:
                age_range(v)
            else:
                need(isinstance(v, str) and v.strip(), "Name the stage")
            if v not in p["targets"]:
                p["targets"].append(v)
        elif action == "link identity":
            if "card" in req:
                card = req["card"]
                need(
                    isinstance(card.get("entity"), str)
                    and card["entity"].startswith("e-")
                    and isinstance(card.get("identityDecisions"), list)
                    and isinstance(card.get("names"), list)
                    and all(isinstance(n, str) for n in card["names"]),
                    "Unresolved graph identity card",
                )
                req = dict(req, identity=card["entity"])
                p["aliases"] = list(dict.fromkeys(p["aliases"] + card["names"]))
            need(
                isinstance(req["identity"], str) and req["identity"].strip(),
                "Select a stable identity",
            )
            p["identity"] = req["identity"]
        elif action in ("aliases", "lock features"):
            vals = req["values"]
            need(
                isinstance(vals, list)
                and all(isinstance(v, str) and v.strip() for v in vals),
                "Invalid list",
            )
            p["aliases" if action == "aliases" else "locks"] = list(dict.fromkeys(vals))
        elif action == "age anchor":
            state["moments"][req["moment"]].setdefault("ages", {})[req["person"]] = (
                age_range(req["age"])
            )
        else:
            from .chronology import date_range

            date_range(req["birth"])
            p.update(birth=req["birth"], calendar="gregorian")
    elif action == "event":
        name = req["event"]
        need(re.fullmatch(r"[a-z][a-z0-9-]{0,39}", name), "Invalid event ID")
        event = dict(label=req["label"])
        if "order" in req:
            event["order"] = int(req["order"])
        if "date" in req:
            from .chronology import date_range

            date_range(req["date"])
            event.update(date=req["date"], calendar="gregorian")
        if "sameMoment" in req:
            need(req["sameMoment"] in state["moments"], "Unknown event")
            event["sameMoment"] = req["sameMoment"]
        if "after" in req:
            links = req["after"]
            need(
                isinstance(links, list)
                and all(
                    k in state["moments"] and k != name and not precedes(state, name, k)
                    for k in links
                ),
                "Invalid relative chronology",
            )
            event["after"] = links
        event["ages"] = state["moments"].get(name, {}).get("ages", {})
        state["moments"][name] = event
        resolve(state, state["lead"], moment=name)
    elif action in ("attempt", "import", "technical study"):
        scope(req, state)
        kind = {
            "attempt": "metadata rehearsal",
            "import": "artwork",
            "technical study": "technical proxy",
        }[action]
        portraits.revision(
            state, req, kind, req.get("_asset") if action == "import" else None
        )
    elif action in ("approve art", "withdraw art", "reject art", "rehearse acceptance"):
        portraits.review_art(state, req)
    elif action == "brief":
        point = scope(req, state)
        state["briefs"][digest([point["person"], req.get("selector", {})])] = dict(
            person=point["person"],
            selector=req.get("selector", {}),
            text=req["text"],
            signature=portraits.dependencies(state, point["person"], point),
        )
    else:
        raise ValueError("Unknown profile decision")


def impact(old, new):
    changed = [
        k
        for k in old["claims"].keys() | new["claims"].keys()
        if old["claims"].get(k) != new["claims"].get(k)
    ]
    affected = set()
    for k in changed:
        for s in (old, new):
            c = s["claims"].get(k)
            if c and c["subject"]:
                affected.add(c["subject"])
    for k, p in new["people"].items():
        if old["people"].get(k) != p:
            affected.add(k)
    stages = []
    events = []
    for who, p in old["people"].items():
        for moment in new["moments"]:
            if moment not in old["moments"]:
                continue
            a = resolve(old, who, moment=moment)
            b = resolve(new, who, moment=moment)
            if portraits.dependencies(old, who, a) != portraits.dependencies(
                new, who, b
            ):
                events.append([who, moment])
        for target in p["targets"]:
            a = resolve(old, who, stage=target)
            b = resolve(new, who, stage=target)
            if portraits.dependencies(old, who, a) != portraits.dependencies(
                new, who, b
            ):
                stages.append([who, target])
    stale = [
        k
        for k, r in old["art"].items()
        if k in new["art"]
        and portraits.current(old, r)
        and not portraits.current(new, new["art"][k])
    ]
    briefs = [
        k
        for k, v in new["briefs"].items()
        if v["signature"]
        != portraits.dependencies(
            new, v["person"], resolve(new, v["person"], **v["selector"])
        )
    ]
    uses = {
        c
        for k in stale
        for c in (old["art"][k].get("production") or {}).get("placements", [])
    }
    return dict(
        claims=sorted(changed),
        people=sorted(affected | {p for p, _ in events + stages}),
        stages=stages,
        events=events,
        portraits=stale,
        briefs=briefs,
        placements=sorted(uses),
    )


def change(folder, req, preview=False, art_file=None):
    with (folder / "edit.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        hist, cfg, src, chs = open_state(folder)
        entries = hist["entries"]
        old = entries[-1]["state"]
        state = copy.deepcopy(old)
        need(
            type(req.get("sequence")) is int and req["sequence"] == len(entries),
            "Profile changed; reload",
        )
        need(
            isinstance(req.get("reason"), str) and req["reason"].strip(),
            "Record a reason",
        )
        need("_asset" not in req, "Unverified asset")
        req = dict(req)
        raw = None
        if req["action"] == "register proxy":
            need(art_file is not None, "Use the local inbox")
            fingerprints = portraits.intake(
                folder.parent / "inbox", art_file, proxy=True
            )
            portraits.classify(
                folder.parent / "inbox", *fingerprints, "technical", None, preview
            )
            hist["technical"] = sorted(
                set(hist.get("technical", [])) | set(fingerprints)
            )
            for row in state["art"].values():
                if (
                    row.get("asset") in fingerprints
                    or (row.get("provenance") or {}).get("pixels") in fingerprints
                ):
                    row["available"] = False
        if req["action"] == "import":
            need(art_file is not None, "Use local artistic intake")
            key, raw, att = portraits.intake(
                folder.parent / "inbox", art_file, hist.get("technical", [])
            )
            portraits.classify(
                folder.parent / "inbox",
                key,
                att["pixels"],
                att["role"],
                folder.name + "/" + req["person"],
                True,
            )
            req["_asset"] = dict(asset=key, assetRole=att["role"], provenance=att)
        if req["action"] in ("restore", "undo"):
            index = req.get("version", len(entries) - 1)
            need(type(index) is int and 1 <= index < len(entries), "No earlier version")
            state = copy.deepcopy(entries[index - 1]["state"])
            # Preserve every attempt and original, including branches later rejected.
            state["art"] = {**old["art"], **state["art"]}
            state["approvals"] = {
                k: v
                for k, v in state["approvals"].items()
                if old["approvals"].get(k) == v
            }
        elif req["action"] == "register proxy":
            pass
        elif req["action"] == "edit paragraph":
            edit_paragraph(state, req)
        else:
            modify(state, req, cfg, src, chs)
        delta = impact(old, state)
        if req["action"] in ("attempt", "import", "technical study"):
            row = list(state["art"].values())[-1]
            delta["revision"] = {
                k: row[k]
                for k in (
                    "brief",
                    "direction",
                    "conflicts",
                    "references",
                    "stage",
                    "variant",
                )
            }
        if req["action"] == "edit paragraph":
            delta["proposedEdits"] = state["notes"][len(old["notes"]) :]
        if req["action"] == "reassign":
            selector = req.get("selector", {})
            delta["profiles"] = {
                who: dict(
                    before=[
                        r["text"]
                        for r in rows_for(old, resolve(old, who, **selector), "working")
                    ],
                    after=[
                        r["text"]
                        for r in rows_for(
                            state, resolve(state, who, **selector), "working"
                        )
                    ],
                )
                for who in delta["people"]
            }
        if preview:
            return delta
        if req["action"] == "import":
            portraits.classify(
                folder.parent / "inbox",
                key,
                req["_asset"]["provenance"]["pixels"],
                req["_asset"]["assetRole"],
                folder.name + "/" + req["person"],
                False,
            )
            dest = folder / "originals"
            dest.mkdir(exist_ok=True, mode=0o700)
            path = dest / key
            if path.exists():
                need(path.read_bytes() == raw, "Stored artwork changed")
            else:
                import tempfile

                fd, tmp = tempfile.mkstemp(dir=dest)
                with os.fdopen(fd, "wb") as f:
                    f.write(raw)
                os.replace(tmp, path)
        need(
            inputs(folder)[1] == hist["authority"]
            or (folder.name == "invented" and hist["authority"] == digest(cfg)),
            "Source authority changed during editing",
        )
        hist["authority"] = inputs(folder)[1]
        entries.append(
            dict(
                action=req["action"],
                date=book.now(),
                reason=req["reason"],
                state=state,
                impact=delta,
            )
        )
        save(folder / "journal.json", hist)
        return delta


def sentence(c, layer):
    v = c if layer != "evidence" else dict(c, **c.get("original", {}))
    value = v["value"] + (" " + v["units"] if v.get("units") else "")
    if v["polarity"] == "negative":
        clause = "There were no " + value
    else:
        forms = {
            "eyes": "The eyes were {}",
            "hair": "The hair was {}",
            "mark": "The description records a {}",
            "wardrobe": "The clothing included a {}",
            "apparent age": "The apparent age was {}",
            "resemblance": "The comparison was to {}",
            "gesture": "The subject {}",
            "gait": "The subject {}",
            "voice": "The voice was {}",
            "build": "The figure was {}",
        }
        clause = forms.get(v["feature"], v["feature"].capitalize() + " was {}").format(
            value
        )
    if v["perspective"] == "testimony":
        clause = (
            v["observer"].capitalize()
            + " reported that "
            + clause[0].lower()
            + clause[1:]
        )
    if v["layer"] == "author":
        clause = "The author records that " + clause[0].lower() + clause[1:]
    if v["review"] == "candidate":
        clause += " (candidate)"
    if v["review"] == "disputed":
        clause += " (disputed)"
    return clause + "."


def rows_for(state, point, layer):
    rows = []
    for c in state["claims"].values():
        if point["person"] not in (
            [c["subject"]] if c["subject"] else c["possibilities"]
        ):
            continue
        if layer in ("approved", "visual") and c.get("staleAssociation"):
            continue
        if layer == "evidence":
            if not c.get("span"):
                continue
        elif c["review"] in ("duplicate", "rejected"):
            continue
        if layer == "approved" and (
            c["review"] != "accepted" or c["layer"] == "screen"
        ):
            continue
        if layer == "visual" and (c["review"] != "accepted" or c["layer"] != "screen"):
            continue
        if layer == "working" and c["layer"] == "screen":
            continue
        basis = dict(c, **c.get("original", {})) if layer == "evidence" else c
        timing = applies(state, basis, point)
        if timing == "outside":
            continue
        if layer in ("approved", "visual") and (
            timing != "common" or c["subject"] is None
        ):
            continue
        rows.append(dict(id=c["id"], text=sentence(c, layer), timing=timing))
    if layer == "approved":
        author_features = {
            state["claims"][r["id"]]["feature"]
            for r in rows
            if state["claims"][r["id"]]["layer"] == "author"
        }
        rows = [
            r
            for r in rows
            if state["claims"][r["id"]]["layer"] == "author"
            or state["claims"][r["id"]]["feature"] not in author_features
        ]
    rows.sort(
        key=lambda r: (
            state["claims"][r["id"]]["layer"] != "author",
            r["timing"] != "common",
            r["id"],
        )
    )
    return rows


def edit_paragraph(state, req):
    # Preserve aligned sentences by identity. Never parse the whole replacement into facts.
    import difflib

    point = scope(req, state)
    old = rows_for(state, point, req.get("layer", "working"))
    lines = [r["text"] for r in old]
    new = req["text"].splitlines()
    for tag, a, b, x, y in difflib.SequenceMatcher(
        None, lines, new, autojunk=False
    ).get_opcodes():
        if tag == "equal":
            continue
        state["notes"].append(
            dict(
                kind="proposed feature edit"
                if b - a == 1 and y - x == 1
                else "unresolved author prose",
                person=point["person"],
                claim=old[a]["id"] if b - a == 1 else None,
                previous="\n".join(lines[a:b]),
                text="\n".join(new[x:y]),
                date=book.now(),
            )
        )


def profile(folder, req):
    hist, cfg, src, chs = open_state(folder)
    s = hist["entries"][-1]["state"]
    if req.get("initial") and req.get("audience", "author") == "author":
        default = dict(
            person=s["lead"],
            selector={"moment": "lamp"}
            if folder.name == "invented" and "lamp" in s["moments"]
            else {},
        )
        req = dict(req, **s.get("opening", default))
    person = req.get("person") or s["lead"]
    req = dict(req, person=person)
    point = scope(req, s)
    telling = req.get("telling", 0)
    need(type(telling) is int and telling >= 0, "Invalid disclosure point")
    if req.get("audience") in ("restricted", "director", "reader"):
        return portraits.projection(
            s, point, telling, req["audience"], req.get("tellingId", "default")
        )
    need(req.get("audience", "author") == "author", "Unknown audience")
    layer = req.get("layer", "working")
    need(layer in ("working", "approved", "visual", "evidence"), "Unknown profile")
    rows = rows_for(s, point, layer)
    for r in rows:
        c = s["claims"][r["id"]]
        r["detail"] = c
        r["citation"] = cite(c, s, cfg, src, chs)
        r["decisions"] = [
            dict(date=e["date"], action=e["action"], reason=e["reason"])
            for e in hist["entries"]
            if r["id"] in e.get("impact", {}).get("claims", [])
        ]
        r["effects"] = [
            k
            for k, a in s["art"].items()
            if a["person"] == c["subject"]
            and applies(s, c, resolve(s, a["person"], **a["selector"])) != "outside"
        ]
        r["alternatives"] = [
            z["id"]
            for z in s["claims"].values()
            if z["id"] != c["id"]
            and z["subject"] == c["subject"]
            and z["feature"] == c["feature"]
            and (z["value"], z["polarity"]) != (c["value"], c["polarity"])
        ]
    art = [
        dict(
            r,
            current=portraits.current(s, r),
            approved=portraits.approved(s, r, "depiction"),
        )
        for r in s["art"].values()
        if r["person"] == person
    ]
    matches = [
        r
        for r in art
        if portraits.eligible(s, r, point)
        and r["variant"] == req.get("variant", "master")
    ]
    exact = [r for r in matches if r["selector"].get("moment")]
    portrait = exact or matches
    # Neither competing alternatives nor unresolved stages select an arbitrary image.
    selected = portrait[0]["id"] if len(portrait) == 1 else None
    family = []
    for k in s["people"][person].get("family", []):
        q = resolve(s, k, moment=point["moment"], at=req.get("selector", {}).get("at"))
        artwork = [
            r["id"]
            for r in s["art"].values()
            if portraits.eligible(s, r, q) and r["variant"] == "master"
        ]
        family.append(
            dict(
                name=s["people"][k]["name"],
                point=q,
                portrait=artwork[0] if len(artwork) == 1 else None,
                anchorNote=s["people"][k].get("anchorNote", ""),
            )
        )
    best = sorted(
        rows,
        key=lambda r: (
            r["detail"]["review"] != "accepted",
            r["detail"]["subject"] is None,
            r["detail"]["method"] == "nearby clause",
            r["timing"] != "common",
        ),
    )
    independent = len({r["detail"]["wordingGroup"] for r in rows if r["citation"]})
    return dict(
        selector=req.get("selector", {}),
        independent=independent,
        person=person,
        point=point,
        people=s["people"],
        moments=s["moments"],
        family=family,
        rows=rows,
        lead=best[:4],
        questions=[
            msg
            for condition, msg in [
                (not point["chronological"], "Which event anchors this age?"),
                (
                    any(r["detail"]["subject"] is None for r in rows),
                    "Which person does the shared mention describe?",
                ),
                (
                    any(r["alternatives"] for r in rows),
                    "Which account should guide the portrayal?",
                ),
                (
                    not selected,
                    "Which artistic reference should represent this period?",
                ),
            ]
            if condition
        ][:3],
        notes=[n for n in s["notes"] if n["person"] == person],
        art=art,
        portrait=selected,
        brief=brief_for(s, person, req.get("selector", {}), point),
        preview=portraits.projection(s, point, telling),
        new=[r["id"] for r in rows if r["id"] in s["new"]],
        sequence=len(hist["entries"]),
        dates=[
            dict(version=i, action=e["action"], reason=e["reason"], date=e["date"])
            for i, e in enumerate(hist["entries"], 1)
        ],
        sources={k: v["paragraphs"] for k, v in s["sources"].items()},
    )


def compare(folder, req, other):
    first = profile(folder, req)
    second = profile(folder, dict(req, selector=other))
    a = {r["id"]: r for r in first["rows"]}
    b = {r["id"]: r for r in second["rows"]}
    return dict(
        first=first["point"],
        second=second["point"],
        common=sorted(a.keys() & b.keys()),
        removed=[a[k] for k in a.keys() - b.keys()],
        added=[b[k] for k in b.keys() - a.keys()],
        uncertain=[r["id"] for r in second["rows"] if r["timing"] == "uncertain"],
    )


def brief_for(state, person, selector, point):
    brief = state["briefs"].get(digest([person, selector]))
    if brief:
        return dict(
            brief,
            current=brief["signature"] == portraits.dependencies(state, person, point),
        )
    features = [r["text"] for r in rows_for(state, point, "visual")]
    return dict(text=" ".join(features), current=True, proposed=True)
