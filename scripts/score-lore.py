#!/usr/bin/env python3
"""Score only prelabelled invented windows. Output aggregate counts; never open a literary archive."""

import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import re
import sqlite3


def norm(x):
    x = (x or "").casefold().strip(' .,;:“”‘’"')
    return re.sub(r"^(?:the|a|an|his|her) ", "", x)


def signature(f):
    return (f["kind"], norm(f["subject"]), norm(f["value"]))


def qualifiers(f):
    q = {
        k: norm(v)
        for k, v in f.get("qualifiers", {}).items()
        if v not in ("unknown", "")
    }
    for direction in ("before", "after"):
        if direction in q:
            anchor = direction + " " + q[direction]
            # The explicit relative anchor expresses the same supported timing slot.
            if "time" not in q or norm(q["time"]).replace(" the ", " ") == anchor:
                q["time"] = anchor
                q.pop(direction)
    if "time" in q:
        q["time"] = q["time"].replace(" the ", " ")
    return q


def golden(g):
    return dict(
        kind=g["kind"],
        subject=g["subject"],
        value=g["value"],
        qualifiers={
            k: v for k, v in g.items() if k not in ("kind", "subject", "value")
        },
    )


def equivalent(g, f):
    if signature(g) != signature(f):
        return False
    a, b = qualifiers(g), qualifiers(f)
    # Default neutral qualifiers are optional. A contrary qualifier changes the claim.
    for k, v in dict(
        account="narration", polarity="positive", modality="asserted"
    ).items():
        if k not in a and b.get(k) == v:
            b.pop(k)
    if any(b.get(k) != v for k, v in a.items()):
        return False
    if f["kind"] == "observation" and b.get("observer") == norm(f["subject"]):
        b.pop("observer")
    if f["kind"] == "transfer" and b.get("change") in ("lent", "returned", "gave"):
        b.pop("change")
    if any(k not in a for k in b):
        return False
    wording = " ".join(p["quote"] for p in f["evidence"]).casefold()
    if a.get("polarity") == "negative" and not re.search(
        r"\b(no|not|never|neither)\b", wording
    ):
        return False
    cues = {
        "speech": ("told", "said"),
        "belief": ("believed", "believes"),
        "plan": ("perhaps", "should"),
        "reference": ("register", "chronicle"),
    }
    if a.get("account") in cues and not any(
        word in wording for word in cues[a["account"]]
    ):
        return False
    return True


def family(kind):
    if kind in ("person", "place", "object", "event", "group"):
        return "mentions"
    if kind in ("appearance", "observation", "visible_state"):
        return "visible"
    if kind == "transfer":
        return "transfer"
    if kind == "alias":
        return "aliases"
    return "directed"


def score(gold, facts):
    result = defaultdict(Counter)
    remaining = list(gold)
    errors = Counter()
    for f in facts:
        k = family(f["kind"])
        match = next((g for g in remaining if equivalent(g, f)), None)
        if match:
            remaining.remove(match)
            result[k]["tp"] += 1
        else:
            result[k]["fp"] += 1
            if k == "visible" and not any(signature(g) == signature(f) for g in gold):
                errors["unmatchedVisual"] += 1
            if any(
                g["kind"] == f["kind"]
                and norm(g["value"]) == norm(f["value"])
                and norm(g["subject"]) != norm(f["subject"])
                for g in gold
            ):
                errors["wrongSubject"] += 1
            if any(
                signature(g) == signature(f)
                and qualifiers(g).get("account") in ("belief", "speech", "plan")
                and qualifiers(f).get("account", "narration") == "narration"
                for g in gold
            ):
                errors["promotedAccount"] += 1
    for g in remaining:
        result[family(g["kind"])]["fn"] += 1
    # Score qualifier attachment independently of unrelated qualifier errors.
    for cat, keys in dict(
        attribution=("account", "holder", "audience"),
        modality=("polarity", "modality"),
        timing=("time",),
        transferRoles=("recipient",),
    ).items():
        gs = Counter(
            (signature(g), k, v)
            for g in gold
            for k, v in qualifiers(g).items()
            if k in keys
        )
        fs = Counter(
            (signature(f), k, v)
            for f in facts
            for k, v in qualifiers(f).items()
            if k in keys
            and (
                v not in ("narration", "positive", "asserted")
                or (signature(f), k, v) in gs
            )
        )
        result[cat].update(
            tp=sum((gs & fs).values()),
            fp=sum((fs - gs).values()),
            fn=sum((gs - fs).values()),
        )
    return result, errors


def canonical(f):
    return (
        signature(f),
        tuple(sorted(qualifiers(f).items())),
        tuple(sorted((p["id"], p["quote"], p["offset"]) for p in f["evidence"])),
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fixture", type=Path)
    args = parser.parse_args()
    if not args.fixture.parent.name.startswith("lore-invented-"):
        raise ValueError("Choose an invented fixture copy")
    c = sqlite3.connect(args.fixture.resolve().as_uri() + "?mode=ro", uri=True)
    c.row_factory = sqlite3.Row
    windows = c.execute("select * from lore_window order by id").fetchall()
    if any(w["split"] not in ("dev", "held") or not w["gold"] for w in windows):
        raise ValueError("Missing invented answer key")
    report = {}
    for arm in ("java", "inkling", "mistral", "qwen"):
        counts = defaultdict(Counter)
        errors = Counter()
        misc = Counter()
        sensitivity = {}
        for w in windows:
            if w["split"] != "held":
                continue
            gold = [golden(g) for g in json.loads(w["gold"])]

            def attempt(p):
                run = c.execute(
                    "select * from lore_run where arm=? and window=? and pass=? order by id desc limit 1",
                    (arm, w["id"], p),
                ).fetchone()
                facts = (
                    []
                    if run is None
                    else [
                        json.loads(x[0])
                        for x in c.execute(
                            "select fact from lore_claim where run=?", (run["id"],)
                        )
                    ]
                )
                return run, facts

            run, facts = attempt("primary")
            r, e = score(gold, facts)
            errors.update(e)
            for k, v in r.items():
                counts[k].update(v)
            misc["windows"] += 1
            misc["emptyAnswerKeys"] += not gold
            misc["correctAbstentions"] += (
                not gold and run is not None and run["status"] == "empty"
            )
            misc["failedWindows"] += run is None or run["status"] not in (
                "valid",
                "partial",
                "empty",
            )
            if run:
                misc["structuralRejections"] += json.loads(run["metrics"])["rejected"]
            for p in ("repeat", "shuffle"):
                alt, other = attempt(p)
                if alt is None:
                    continue
                v = sensitivity.setdefault(p, Counter())
                v["pairs"] += 1
                left = set(map(canonical, facts))
                right = set(map(canonical, other))
                v["identical"] += left == right
                v["added"] += len(right - left)
                v["lost"] += len(left - right)
                semantic_left = {x[:2] for x in left}
                semantic_right = {x[:2] for x in right}
                v["meaningChanged"] += semantic_left != semantic_right
                v["citationOnly"] += semantic_left == semantic_right and left != right
                v["orderOnly"] += left == right and list(map(canonical, facts)) != list(
                    map(canonical, other)
                )
                for g in gold:
                    before = any(equivalent(g, f) for f in facts)
                    after = any(equivalent(g, f) for f in other)
                    v["supportedAdded"] += after and not before
                    v["supportedLost"] += before and not after
                for f in facts:
                    for g in other:
                        if signature(f) == signature(g):
                            for k in (
                                "holder",
                                "polarity",
                                "recipient",
                                "audience",
                                "observer",
                            ):
                                v[k + "Changed"] += qualifiers(f).get(k) != qualifiers(
                                    g
                                ).get(k)
        total = Counter()
        for k, v in counts.items():
            if k in ("mentions", "visible", "transfer", "aliases", "directed"):
                total.update(v)
        for v in [*counts.values(), total]:
            t = v["tp"]
            v["precision"] = round(t / (t + v["fp"]), 3) if t + v["fp"] else None
            v["recall"] = round(t / (t + v["fn"]), 3) if t + v["fn"] else None
        report[arm] = dict(
            tasks=counts,
            overall=total,
            errors=errors,
            windows=misc,
            sensitivity=sensitivity,
        )
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
