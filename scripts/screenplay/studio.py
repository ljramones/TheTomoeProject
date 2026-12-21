"""Build a positive, placement-specific projection from assessed 012 editions."""

from . import fixture
from .clock import scene_intervals, total
from .model import check, digest, parse


def ferry_policy():
    # These approvals apply only to the freshly generated invented fixture.
    # A new block, speaker, placement, or changed wording is outside this selection.
    _, pages, cuts = parse(fixture.SCRIPT.read_text())
    plan = fixture.plan()
    places = {}
    for cut, episodes in cuts.items():
        for ep, entries in episodes.items():
            for pid, sid in entries:
                meta = plan["scenes"][sid]
                safe_title, purpose = meta["title"], meta["purpose"]
                if sid == "loan":
                    safe_title, purpose = (
                        "Earlier that night",
                        "Return to an earlier event.",
                    )
                if sid == "reveal":
                    safe_title, purpose = (
                        "Pending reveal",
                        "Reserve a future disclosure.",
                    )
                page = pages.get(sid, {})
                places[cut, ep, pid] = dict(
                    scene=sid,
                    title=safe_title,
                    purpose=purpose,
                    heading=page.get("heading", safe_title),
                    blocks={
                        b["id"]: digest(b)
                        for b in page.get("blocks", [])
                        if cut in plan["variants"].get(b["id"], ["A", "B"])
                    },
                    beats=meta["beats"],
                )
    return places


def card(value):
    return [
        {
            k: d[k]
            for k in ("appearance", "revision", "designRevision", "swatch")
            if k in d
        }
        for d in value["designs"]
    ]


def project(
    m,
    policy,
    *,
    source_beats=(),
    visual_placements=(),
    decisions=(),
    threads=(),
    project_label,
):
    cfg = m["config"]
    sources = {}
    cuts = []
    for cut, episodes in m["board"].items():
        if not any(k[0] == cut for k in policy):
            continue
        visible = []
        for ep, value in episodes.items():
            if not any(k[:2] == (cut, ep) for k in policy):
                continue
            rows = []
            for row in value["rows"]:
                allow = policy.get((cut, ep, row["id"]))
                if not allow or row["scene"] != allow["scene"]:
                    continue
                blocks = []
                for b in row["blocks"]:
                    if b["id"] not in allow["blocks"]:
                        continue
                    check(
                        allow["blocks"][b["id"]] == digest(b),
                        "Changed block needs a new preview and approval",
                    )
                    review = m["reviews"][b["id"]]
                    mark = cfg["blocks"].get(b["id"], {})
                    check(
                        cfg["reviewed"].get(b["id"]) == digest(b),
                        "Block wording lacks review",
                    )
                    if review["issues"] and not all(
                        x.startswith("Original occurrence or revision changed")
                        for x in review["issues"]
                    ):
                        raise ValueError(
                            "Block attribution or wording needs fresh review"
                        )
                    origins = []
                    for beat in review["sources"]:
                        if beat in source_beats and m["assessment"]["current"].get(
                            beat
                        ):
                            for n, pin in enumerate(cfg["pins"][beat], 1):
                                key = f"{beat}-{n}"
                                sources[key] = dict(
                                    label=f"Source {len(sources) + 1}"
                                    if key not in sources
                                    else sources[key]["label"],
                                    text=pin["quote"],
                                )
                                origins.append(key)
                    blocks.append(
                        dict(
                            key=b["id"],
                            cue=b["cue"],
                            text=b["text"],
                            mode=review["mode"]
                            if not review["issues"]
                            else "unassessed",
                            basis=mark.get("registered", {}).get("basis"),
                            recipient=mark.get("registered", {}).get("recipient"),
                            origins=origins,
                        )
                    )
                check(
                    set(allow["blocks"]) == {b["key"] for b in blocks},
                    "A selected block is unavailable",
                )
                if row["kind"] == "scripted":
                    # Compute intervals only from explicitly admitted blocks.
                    _, intervals = scene_intervals(
                        [
                            dict(id=b["key"], cue=b["cue"], text=b["text"])
                            for b in blocks
                        ],
                        cfg["timing"],
                        cfg["rate"],
                    )
                    if not blocks:
                        intervals = [None]
                    check(
                        row["heading"] == allow["heading"],
                        "Edited heading requires approval",
                    )
                else:
                    intervals = row["intervals"]
                beats = [b["beat"] for b in row["beats"] if b["beat"] in allow["beats"]]
                v = None
                if (cut, ep, row["id"]) in visual_placements:
                    where = m["assessment"]["visualPlacement"]
                    check(
                        where["placement"] == row["id"]
                        and where["beat"]["id"] in beats
                        and cfg["midnightBinding"]
                        == [
                            where["telling"],
                            where["placement"],
                            where["beat"]["id"],
                            where["beat"].get("event"),
                        ],
                        "Visual placement binding differs",
                    )
                    v = dict(
                        period=where["period"],
                        framing=m["card"]["framing"],
                        current=card(m["card"]),
                        historical=card(m["original"]),
                        questions=[q["question"] for q in m["card"]["questions"]],
                    )
                safe = dict(
                    key=row["id"],
                    title=allow["title"],
                    purpose=allow["purpose"],
                    heading=allow["heading"],
                    kind=row["kind"],
                    blocks=blocks,
                    intervals=intervals,
                    beats=beats,
                    visual=v,
                )
                safe["revision"] = digest(
                    [safe["heading"], safe["blocks"], safe["kind"]]
                )[:16]
                rows.append(safe)
            clock = total([dict(r, id=r["key"]) for r in rows], cfg["target"])
            clock["unknown"] = [
                i + 1 for i, r in enumerate(rows) if r["key"] in clock["unknown"]
            ]
            visible.append(dict(label=ep, rows=rows, clock=clock))
        permitted = {
            b for episode in visible for r in episode["rows"] for b in r["beats"]
        }
        report = m["assessment"]["cuts"][cut]
        deps = []
        for episode in visible:
            for r in episode["rows"]:
                for intent in report["placements"].get(r["key"], {}).get("intent", []):
                    if (
                        intent["id"] not in decisions
                        or intent["beat"] not in r["beats"]
                    ):
                        continue
                    for dep in intent.get("dependencies", []):
                        if (
                            dep["strength"] != "required"
                            or not set(dep["any"]) <= permitted
                        ):
                            continue
                        deps.append(
                            dict(
                                at=r["key"],
                                requires=dep["any"],
                                warning=dep["reason"],
                                unmet=any(
                                    e["kind"] == "required"
                                    and e["where"] == r["key"]
                                    and e["decision"] == intent["id"]
                                    for e in report["effects"]
                                ),
                            )
                        )
        arcs = [
            {k: t[k] for k in ("setup", "payoff")}
            for name, t in cfg.get("threads", {}).items()
            if name in threads and {t["setup"], t["payoff"]} <= permitted
        ]
        cuts.append(dict(label=cut, episodes=visible, dependencies=deps, threads=arcs))
    check(
        sum(len(ep["rows"]) for cut in cuts for ep in cut["episodes"]) == len(policy),
        "A selected placement is unavailable",
    )
    return dict(version=1, project=project_label, cuts=cuts, sources=sources)
