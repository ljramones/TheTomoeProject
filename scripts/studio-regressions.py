"""Packaged synthetic Creative Studio regressions. No host, credentials, or private project."""

import copy
import os
from pathlib import Path
import runpy
import tempfile
from screenplay.model import digest
from screenplay.studio import ferry_policy, project

HERE = Path(__file__).resolve().parent
ops = runpy.run_path(str(HERE / "creative-studio.py"))
rh = runpy.run_path(str(HERE / "studio-rehearsal.py"))
client, exchange = rh["client"], rh["exchange"]
read, save = ops["read"], ops["save"]


def page_all(c, tool, reference, op):
    found = []
    offset = 0
    while True:
        exchange(c)
        result = c.call(tool, operation=op, reference=reference, offset=offset, limit=2)
        found += result["rows"]
        if result["nextOffset"] is None:
            return found
        offset = result["nextOffset"]
        assert offset == len(found)


def ferry(path, tokenizer):
    source = next(path.parent.glob("screenplay-*"))
    manifest = read(source / "current/manifest.json")
    with client(path) as c:
        exchange(c, first=True)
        known = c.request("tools/list")["result"]["tools"]
        assert {t["name"] for t in known} == {
            "tomoe_" + n
            for n in ("status", "screenplay", "episode", "visual", "compare", "passage")
        }
        for i in range(20):
            exchange(c)
            status = c.call("status")
        a, b = status["editions"]
        refs = {"from": a["reference"], "to": b["reference"]}
        assert status["strictPacket"] == bool(tokenizer)
        clocks = []
        for cut in (a, b):
            for ep in cut["episodes"]:
                rows = page_all(c, "episode", ep["reference"], "board")
                expected = manifest["board"][cut["cut"]][ep["episode"]]
                assert (
                    len(rows)
                    == len(expected["rows"])
                    == len({r["placement"] for r in rows})
                )
                clock = c.call("episode", operation="clock", reference=ep["reference"])[
                    "estimatedSeconds"
                ]
                for k in ("totals", "known", "target", "balance"):
                    assert clock[k] == expected["clock"][k]
                if ep["episode"] == "2":
                    assert clock["unknown"] and clock["totals"]["scripted"] in (
                        [17, 17],
                        [34, 34],
                    )
                else:
                    clocks.append(clock)
                allowed = page_all(c, "screenplay", ep["reference"], "list")
                assert all(row["kind"] == "scripted" for row in allowed)
        assert [v["totals"]["scripted"][0] for v in clocks] == [65, 52]
        assert [v["known"][0] for v in clocks] == [890, 877] and [
            v["balance"][0] for v in clocks
        ] == [550, 563]
        transition = c.call(
            "episode", operation="transition", reference=b["episodes"][0]["reference"]
        )
        closing = transition["closing"]
        opening = transition["followingOpening"]
        exchange(c)
        last = c.call(
            "screenplay",
            operation="read",
            reference=closing["scene"]["reference"],
            offset=closing["offset"],
        )
        assert (
            last["rows"][-1]["text"]
            == manifest["board"]["B"]["1"]["rows"][-2]["blocks"][-1]["text"]
        )
        lines = c.call(
            "screenplay", operation="read", reference=opening["scene"]["reference"]
        )["rows"]
        speech = next(x for x in lines if x["cue"] == "NIA")
        exchange(c)
        origin = c.call("screenplay", operation="origin", reference=speech["reference"])
        assert (origin["adaptation"], origin["recordedBasis"], origin["recipient"]) == (
            "verbatim",
            "heard",
            "GUARD",
        )
        citation = origin["citations"][0]["reference"]
        exchange(c)
        assert (
            c.call("passage", reference=citation)["text"]
            == manifest["config"]["pins"]["S3"][0]["quote"]
        )
        deps = c.call(
            "episode", operation="dependencies", reference=b["episodes"][1]["reference"]
        )["rows"]
        assert any(
            d.get("state") == "satisfied in recorded order"
            and d["prerequisitePlacements"][0]["reference"]
            == opening["scene"]["reference"]
            for d in deps
        )
        assert any(d.get("payoffState") == "outline only; pending" for d in deps)
        result = c.call("compare", operation="summary", **refs)
        assert [r["scriptedDelta"] for r in result["estimatedSeconds"]] == [
            [-13, -13],
            [17, 17],
        ]
        assert c.call(
            "compare", operation="summary", **{"from": refs["to"], "to": refs["from"]}
        )["estimatedSeconds"][0]["scriptedDelta"] == [13, 13]
        changes = c.call("compare", operation="changes", limit=8, **refs)["rows"]
        assert any(
            r["type"] == "moved placement"
            and r["from"]["episode"] != r["to"]["episode"]
            for r in changes
        )
        for change in changes:
            if change["type"] == "changed block":
                exchange(c)
                assert c.call(
                    "screenplay",
                    operation="read",
                    reference=change["block"]["reference"],
                )["text"]
        hand = c.call(
            "visual", operation="placement", reference=closing["scene"]["reference"]
        )
        assert (
            hand["framing"]
            == manifest["card"]["framing"]
            == ["Keep the face obscured."]
        )
        assert hand["questions"] == [manifest["card"]["questions"][0]["question"]]
        vis = c.call(
            "visual", operation="compare", reference=closing["scene"]["reference"]
        )
        assert [
            v["intrinsicSwatch"] for v in vis["current"] if v["intrinsicSwatch"]
        ] == ["#A45248"]
        assert [
            v["intrinsicSwatch"] for v in vis["earlierRelease"] if v["intrinsicSwatch"]
        ] == ["#88483F"]
        exchange(c)
        assert (
            c.call(
                "visual", operation="sheet", reference=vis["current"][0]["reference"]
            )["period"]
            == vis["period"]
        )
        listed = c.call(
            "visual", operation="list", reference=b["episodes"][0]["reference"]
        )["rows"]
        assert [x["placement"] for x in listed] == [closing["scene"]["reference"]]
        assert "availability" in c.call(
            "visual", operation="placement", reference=opening["scene"]["reference"]
        )
        for name, args in [
            ("screenplay", dict(operation="read", reference="pS2")),
            ("episode", dict(operation="board", reference=refs["from"])),
            ("compare", {"operation": "summary", "from": "A", "to": "B"}),
            ("visual", dict(operation="approve", reference=citation)),
            ("graph", {}),
            ("search", {}),
            ("episode", dict(operation="clock", reference=citation, offset=0)),
            ("screenplay", dict(operation="read", reference=citation, limit=99)),
        ]:
            c.denied(name, **args)
        if tokenizer:
            packet = c.call("compare", operation="packet", **refs)
            n = packet["packetTokens"]
            assert (
                0 < n <= 2000
                and packet["omittedWholeBlocks"] == 0
                and "BurrToken/" in packet["vocabulary"]
            )
            assert (
                c.call("compare", operation="packet", tokens=n, **refs)["packet"]
                == packet["packet"]
            )
            assert (
                c.call("compare", operation="packet", tokens=n - 1, **refs)[
                    "omittedWholeBlocks"
                ]
                >= 1
            )
            assert (
                c.call("compare", operation="packet", tokens=1, **refs)["packet"] == ""
            )
        else:
            c.denied("compare", operation="packet", **refs)
        assert all(
            word not in b" ".join(c.wire)
            for word in (
                b"cobalt-sparrow",
                b"Vale",
                b".scriv",
                b"snapshot.sqlite",
                b"plate-",
                str(path).encode(),
            )
        )
        # An unrelated concealed edit cannot change the projection or the live handles.
        history = source / "visual/history.json"
        old = read(history)
        hidden = copy.deepcopy(old)
        hidden["versions"]["late-coat"][0]["rationale"] = "concealed unrelated change"
        save(history, hidden)
        assert c.call("status") == status
        save(history, old)
    with client(path) as c:
        exchange(c, first=True)
        c.denied("passage", reference=citation)
    return citation


def selection_tests(path):
    source = next(path.parent.glob("screenplay-*"))
    immutable = (source / "current").resolve()
    manifest = read(immutable / "manifest.json")
    policy = ferry_policy()
    scoped = project(manifest, policy, project_label="Test")
    hidden = copy.deepcopy(manifest)
    hidden["config"]["notes"]["dusk"] = "concealed irrelevant edit"
    hidden["board"]["B"]["2"]["rows"][-1]["turn"] = "unreleased identity"
    assert project(hidden, policy, project_label="Test") == scoped
    drift = copy.deepcopy(manifest)
    drift["board"]["A"]["1"]["rows"][-2]["blocks"][0]["text"] += " Changed."
    try:
        project(drift, policy, project_label="Test")
    except ValueError:
        pass
    else:
        raise AssertionError("altered wording silently released")
    scope = read(source / "visual/scope.json")
    pick = policy["A", "1", "pS2"]
    row = next(r for r in manifest["board"]["A"]["1"]["rows"] if r["id"] == "pS2")
    allowed = {b["id"]: pick["blocks"][b["id"]] for b in row["blocks"][:2]}
    spec = dict(
        projectDirectory=str(source),
        label="Restricted rehearsal",
        edition=immutable.name,
        universe=scope["universe"],
        snapshot=scope["sha256"],
        visualScene="midnight",
        placements=[
            dict(
                cut="A",
                episode="1",
                placement="pS2",
                revision=row["revision"],
                title="Landing",
                heading=row["heading"],
                purpose="Observe the crossing.",
                blocks=allowed,
                beats=["S2"],
                visual=True,
            )
        ],
    )
    request = path.parent / "selection.json"
    save(request, spec)
    preview = ops["proposed_selection"](request, path.parent)
    assert not (preview / "grant.json").exists()
    data = read(preview / "edition.json")
    assert (
        len(data["cuts"]) == 1
        and len(data["cuts"][0]["episodes"]) == 1
        and not data["sources"]
    )
    released = data["cuts"][0]["episodes"][0]["rows"]
    assert (
        len(released) == 1
        and len(released[0]["blocks"]) == 2
        and released[0]["visual"]["current"]
    )
    assert not released[0]["visual"]["historical"]
    ops["grant"](preview)
    with client(preview) as c:
        exchange(c, first=True)
        assert "passage" not in c.call("status")["tools"]
    save(request, dict(spec, placements=[]))
    blank = ops["proposed_selection"](request, path.parent)
    assert "No screenplay or design" in (blank / "preview.html").read_text()
    # Reassess a separate existing order with the Java narrative service.
    order = [
        b
        for ep in manifest["board"]["B"].values()
        for r in ep["rows"]
        for b in r["beats"]
    ]
    a = next(i for i, b in enumerate(order) if b["beat"] == "S3")
    b = next(i for i, b in enumerate(order) if b["beat"] == "S4")
    order[a], order[b] = order[b], order[a]
    assessed = ops["demo"]["assess"](
        source / "visual",
        "assess",
        manifest["config"],
        universe=scope["universe"],
        pins={},
        orders={"B": order},
    )
    changed = copy.deepcopy(manifest)
    changed["assessment"]["cuts"]["B"] = assessed["cuts"]["B"]
    changed["board"]["B"]["2"]["rows"][0:2] = changed["board"]["B"]["2"]["rows"][1::-1]
    revised = project(
        changed, policy, project_label="Reordered test", decisions=["dS4"]
    )
    assert revised["cuts"][1]["dependencies"][0]["unmet"]


def tiny(root, foreign):
    # A different story reuses a heading twice. Its placements, cut names and times differ.
    from screenplay.clock import total

    def row(key, sec):
        blocks = [
            dict(
                key="line",
                cue="action",
                text="Ari déplie la carte.",
                mode="adaptation",
                basis=None,
                recipient=None,
                origins=[],
            )
        ]
        return dict(
            key=key,
            title="Landing",
            purpose="Check the bearings.",
            heading="QUAY",
            revision=digest(blocks)[:16],
            kind="scripted",
            blocks=blocks,
            intervals=[sec],
            beats=[],
            visual=None,
        )

    cuts = []
    for label, span in (("North", [11, 11]), ("South", [7, 9])):
        rows = [row("return1", span), row("return2", None)]
        clock = total([dict(r, id=i + 1) for i, r in enumerate(rows)], 75)
        cuts.append(
            dict(
                label=label,
                episodes=[dict(label="3", rows=rows, clock=clock)],
                dependencies=[],
                threads=[],
            )
        )
    data = dict(version=1, project="Survey skiff", cuts=cuts, sources={})
    path = root / "tiny"
    ops["propose"](
        path,
        data,
        dict(universe="invented-survey", snapshot=digest(data), conditions=[], pins={}),
    )
    assert not (path / "grant.json").exists()
    ops["grant"](path)
    with client(path) as c:
        exchange(c, first=True)
        s = c.call("status")
        assert "passage" not in s["tools"] and not s["strictPacket"]
        c.denied("passage", reference=foreign)
        c.denied("screenplay", operation="read", reference=foreign)
        a, b = s["editions"]
        ref = a["episodes"][0]["reference"]
        r = page_all(c, "episode", ref, "board")
        assert r[0]["title"] == r[1]["title"] and r[0]["placement"] != r[1]["placement"]
        line = c.call("screenplay", operation="read", reference=r[0]["placement"])[
            "rows"
        ][0]
        assert line["text"] == "Ari déplie la carte."
        assert c.call("screenplay", operation="origin", reference=line["reference"])[
            "availability"
        ].startswith("unavailable")
        diff = c.call(
            "compare",
            operation="summary",
            **{"from": a["reference"], "to": b["reference"]},
        )
        assert (
            diff["estimatedSeconds"][0]["scriptedDelta"] == [-4, -2]
            and diff["estimatedSeconds"][0]["provisional"]
        )
        (path / "grant.json").unlink()
        c.denied("status")
    data["cuts"][0]["label"] = "revision"
    save(path / "edition.json", data)
    try:
        ops["grant"](path)
    except ValueError:
        pass
    else:
        raise AssertionError("stale preview")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp).resolve()
        tokenizer = os.environ.get("TOMOE_TEST_TOKENIZER")
        folder = ops["prepare"](root, True, tokenizer)
        old = ferry(folder, tokenizer)
        tiny(root, old)
        selection_tests(folder)
        source = next(folder.parent.glob("screenplay-*"))
        history = source / "visual/history.json"
        with client(folder) as c:
            exchange(c, first=True)
            h = read(history)
            del h["releases"]["midnight"]["swatch"]
            save(history, h)
            c.denied("status")
    print("Creative Studio packaged regressions passed.")
