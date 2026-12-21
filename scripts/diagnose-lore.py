"""Read frozen 006 runs without inference. Only invented target traces contain surfaces."""

import argparse
from collections import Counter
import json
from pathlib import Path
import sqlite3
import runpy

scoring = runpy.run_path(str(Path(__file__).with_name("score-lore.py")))
mentions = {"person", "group", "place", "object", "event"}
known = {"Oren", "Vale", "Nia", "Iven", "Mara", "Ash"}  # frozen Java vocabulary


def trace_target(g, facts, window, rejected, arm):
    name = g["subject"]
    blocks = {b["id"]: b for b in window["blocks"] if b["focal"]}

    def supplied(proof):
        block = blocks.get(proof["id"])
        if not block:
            return False
        raw = block["text"].encode("utf-16-le")
        return raw[2 * proof["offset"] :].startswith(proof["quote"].encode("utf-16-le"))

    def hits(f, values):
        return name in values and any(
            supplied(p) and name in p["quote"] for p in f["evidence"]
        )

    standalone = [
        f for f in facts if f["kind"] == g["kind"] and hits(f, [f["subject"]])
    ]
    args = any(
        hits(
            f,
            [
                f["subject"],
                f["value"],
                *[
                    f["qualifiers"].get(k)
                    for k in ("holder", "observer", "recipient", "audience", "place")
                ],
            ],
        )
        for f in facts
        if f["kind"] not in mentions
    )
    if standalone:
        cause = (
            "matched"
            if any(scoring["equivalent"](scoring["golden"](g), f) for f in standalone)
            else "stored but unmatched"
        )
    elif arm == "java":
        cause = (
            "unimplemented type"
            if g["kind"] != "person"
            else "outside pattern vocabulary"
            if name not in known
            else "no surviving pattern"
        )
    elif rejected:
        cause = "no stored mention; absent versus rejected unknown"
    else:
        cause = "absent from validated response"
    return dict(
        target=name,
        kind=g["kind"],
        supplied=any(name in b["text"] for b in blocks.values()),
        requested=arm != "java" or g["kind"] == "person",
        earliest=cause,
        exactStandalone=bool(standalone),
        argumentSpan=args,
    )


def run(path):
    c = sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True)
    arms = {}
    for arm in ("java", "inkling", "mistral", "qwen"):
        kinds, reasons, causes = Counter(), Counter(), Counter()
        trace = []
        for wid, spec, gold, rid, metrics, status in c.execute(
            """select w.id,w.spec,w.gold,r.id,r.metrics,r.status from lore_window w join lore_run r on r.window=w.id
                    where split in ('held','pilot') and arm=? and pass='primary' order by w.id""",
            (arm,),
        ):
            facts = [
                json.loads(f)
                for (f,) in c.execute("select fact from lore_claim where run=?", (rid,))
            ]
            kinds.update(f["kind"] for f in facts)
            m = json.loads(metrics)
            reasons.update(m.get("rejectionReasons", {}))
            reasons["unrecorded type and reason"] += m["rejected"] - sum(
                m.get("rejectionReasons", {}).values()
            )
            for g in json.loads(gold or "[]"):
                if g["kind"] in mentions:
                    row = trace_target(g, facts, json.loads(spec), m["rejected"], arm)
                    trace.append(dict(window=wid, status=status, **row))
                    causes[row["earliest"]] += 1
        arms[arm] = dict(
            retainedByType=kinds,
            rejectedByReason=reasons,
            targets=trace,
            causes=causes,
            argumentTargets=sum(x["argumentSpan"] for x in trace),
            exactStandalone=sum(x["exactStandalone"] for x in trace),
        )
    return arms


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    print(json.dumps(run(parser.parse_args().archive), indent=2))
