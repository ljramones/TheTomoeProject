"""Create a separate offline CODEX-008 telling. Optionally reuse a completed invented 007 demo."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import sqlite3
import uuid
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--graph-demo", type=Path)
args = parser.parse_args()
os.umask(0o077)
jar = Path(os.environ.get("TOMOE_JAR", "target/tomoe.jar")).resolve()
graph_dir = args.graph_demo or Path(
    subprocess.check_output(
        ["python3", str(Path(__file__).with_name("ferry-graph.py"))], text=True
    ).strip()
)
fixture = json.loads((graph_dir / "fixture.json").read_text())
out = Path(
    tempfile.mkdtemp(prefix="narrative-ferry-", dir="workfiles/reports")
).resolve()
db = out / "archive.sqlite"


def cli(*args, data=None, fail=False):
    p = subprocess.run(
        ["java", "-jar", str(jar), *map(str, args)],
        input=json.dumps(data or {}),
        text=True,
        capture_output=True,
    )
    if fail:
        assert p.returncode == 2, p.stdout
        return p.stderr
    if p.returncode:
        raise RuntimeError(str(args) + " " + p.stderr)
    return p.stdout


def graph(op, **data):
    return json.loads(cli("graph", db, op, data=data))


def nar(op, **data):
    return json.loads(cli("narrative", db, op, data=data))


def request(name, obj):
    (out / (name + ".json")).write_text(json.dumps(obj, indent=2) + "\n")


def decision(action, a, **kwargs):
    return graph("decision", action=action, a=a, **kwargs)["decision"]


cli("archive", "backup", graph_dir / "archive.sqlite", db)
universe = nar("init")["universe"]
texts = {
    "S1": "At dusk Oren, the Ferry Keeper, hung up his red cloak.",
    "S2": "At midnight a passenger in red crossed through fog. The face stayed hidden.",
    "S3": "“I saw the keeper cross,” Nia told the guard.",
    "S4": "At dawn the guard questioned the keeper.",
    "S5": "In a flashback the keeper lent Vale the cloak between dusk and midnight.",
    "S6": "Later the passenger identified herself. Vale had crossed in red.",
    "X1": "Before questioning, a runner separately told the guard about the crossing.",
    "X2": "The guard accepted the report about the crossing.",
    "X3": "The guard revised his belief after seeing the log.",
    "X4": "Reed greeted Reed beside the ferry.",
}
secret = "cobalt-sparrow-private"
refs = {}
for alias, labels in [
    ("ScreenA", ["S1", "S2", "S3", "S4", "X1", "X2", "X3", "X4"]),
    ("ScreenB", ["S5", "S6"]),
]:
    pkg = out / (alias + ".scriv")
    root = ET.Element("ScrivenerProject")
    binder = ET.SubElement(root, "Binder")
    for i, label in enumerate(labels, 1):
        native = f"10000000-0000-4000-8000-{i:012d}"
        item = ET.SubElement(binder, "BinderItem", UUID=native, Type="Text")
        ET.SubElement(item, "Title").text = secret + " " + label
        folder = pkg / "Files" / "Data" / native
        folder.mkdir(parents=True)
        (folder / "content.txt").write_text(texts[label])
    ET.ElementTree(root).write(pkg / (alias + ".scrivx"), encoding="utf-8")
    cli("archive", "add", db, alias, pkg)
    for label in labels:
        # Use a unique literal word sequence at the public graph search entry point.
        word = texts[label].strip("“").split(" ")[:3]
        ref = graph("search", text=" ".join(word))["rows"][0]["ref"]
        refs[label] = ref
        graph("decision", action="permit", ref=ref)


def anchor(label, text, offset=None):
    return graph(
        "anchor",
        kind="person",
        text=text,
        ref=refs[label],
        offset=texts[label].index(text) if offset is None else offset,
    )["mention"]


def fact(label, kind, subject, value="", **qualifiers):
    return graph(
        "claim",
        ref=refs[label],
        fact=dict(
            kind=kind,
            subject=subject,
            value=value,
            qualifiers=qualifiers,
            evidence=[dict(id="P1", quote=texts[label])],
        ),
    )["claim"]


narration = dict(account="narration", modality="asserted", polarity="positive")
events = {}
for label, word in dict(
    S3="told",
    S4="questioned",
    S5="lent",
    S6="identified",
    X1="told",
    X2="accepted",
    X3="revised",
).items():
    events[label] = fact(label, "event", word, **narration)
    decision("establish", events[label])
for a, b in [
    ("S5", "S3"),
    ("S3", "S4"),
    ("S3", "S6"),
    ("S4", "S6"),
    ("X1", "S4"),
    ("X2", "X3"),
]:
    decision("before", events[a], b=events[b])
# The listener is taken only from a relationship argument. Registering a standalone mention is unnecessary.
speech = fact(
    "S3",
    "participated_in",
    "keeper",
    "cross",
    account="speech",
    holder="Nia",
    audience="guard",
    modality="asserted",
    polarity="positive",
)


def argument(label, text):
    return next(
        r["mention"]["id"]
        for r in graph("lookup", text=text)["rows"]
        if r["mention"]["ref"] == refs[label]
    )


# The office persists across eras. Its original and later holders remain distinct.
tenure = fact("S1", "holds_office", "Oren", "Ferry Keeper", **narration)
decision("establish", tenure)
early_keeper = argument("S1", "Oren")
decision("link", early_keeper, b=fixture["oren"])
decision("link", argument("S1", "Ferry Keeper"), b=fixture["office"])
tenures = [
    r
    for r in graph("relations", id=fixture["office"])["rows"]
    if r["predicate"] == "holds_office"
]
assert len(tenures) == 2
assert (
    len(
        {
            graph("inspect", id=r["roles"]["subject"]["mention"])["entity"]
            for r in tenures
        }
    )
    == 2
)
guard = argument("S3", "guard")
speaker = argument("S3", "Nia")
guards = {"S3": guard}
character_links = []
for label in ["S4", "X1", "X2", "X3"]:
    guards[label] = anchor(label, "guard")
    character_links.append(decision("link", guards[label], b=guard))
first_reed = anchor("X4", "Reed")
second_reed = anchor("X4", "Reed", texts["X4"].rindex("Reed"))
wearer = next(
    r["mention"]["id"]
    for r in graph("lookup", text="wearer")["rows"]
    if r["mention"]["ref"] == fixture["refs"]["A2"]
)
book = []


def span(label):
    return dict(ref=refs[label], quote=texts[label], offset=0)


for label, description in texts.items():
    beat = dict(
        type="beat",
        id=label,
        name=label,
        description=description,
        planned=False,
        spans=[span(label)],
    )
    if label in events:
        beat["event"] = events[label]
    if label == "S2":
        beat.update(event=fixture["seen"], roles={"passenger": wearer})
        original = graph("inspect", id=wearer)
        beat["spans"].append(
            dict(
                ref=fixture["refs"]["A2"],
                quote="wearer",
                offset=original["mention"]["offset"],
            )
        )
    if label == "S3":
        beat["roles"] = dict(listener=guard, speaker=speaker)
    if label == "S4":
        beat["roles"] = dict(actor=guards[label])
    if label == "X1":
        beat["roles"] = dict(listener=guards[label])
    if label in ("X2", "X3"):
        beat["roles"] = dict(believer=guards[label])
    if label == "X4":
        beat["roles"] = dict(viewpoint=second_reed)
    book.append(beat)
book.extend(
    [
        dict(
            type="beat",
            id="planned",
            name="Unwritten ending",
            description="Reserve an unwritten payoff.",
            planned=True,
        ),
        dict(
            type="thread",
            id="mystery",
            name="Passenger mystery",
            disposition="resolved",
        ),
        dict(
            type="thread",
            id="silence",
            name="An unanswered question",
            disposition="intentionally-unanswered",
        ),
        dict(type="thread", id="future", name="A later promise", disposition="planned"),
    ]
)


def signal(view, basis, text):
    return dict(view=view, basis=basis, text=text, span=0)


def audience(basis, text):
    return signal("audience", basis, text)


def intent(label, role, purpose, signals=(), **kwargs):
    return dict(
        type="intent",
        id="d" + label,
        beat=label,
        thread="mystery",
        role=role,
        status="accepted",
        purpose=purpose,
        scope=["main", "spin"],
        signals=list(signals),
        **kwargs,
    )


def dep(beat, strength, reason, **kw):
    return dict(any=[beat], strength=strength, reason=reason, **kw)


book.extend(
    [
        intent(
            "S1",
            "setup",
            "Establish the keeper's visual association.",
            [audience("observation", "The keeper hangs up a red cloak.")],
            emotion="recognition",
        ),
        intent(
            "S2",
            "misdirection",
            "Let the viewer suspect the keeper.",
            [
                audience("clue", "A figure in red crosses through fog."),
                audience("suggestion", "The cloak suggests the keeper."),
                signal("director", "instruction", "Keep the face obscured."),
            ],
            emotion="recognition",
            withhold="The passenger's identity",
            rationale=secret,
            dependencies=[
                dep("S1", "required", "The crossing loses its visual setup.")
            ],
        ),
        intent(
            "S3",
            "clue",
            "Let the allegation reach the guard.",
            [
                audience("report", "The keeper was said to have crossed."),
                signal("character", "heard", "The keeper was said to have crossed."),
            ],
        ),
        intent(
            "S4",
            "promise",
            "Explain the questioning.",
            [audience("observation", "The guard questions the keeper.")],
            dependencies=[
                dep(
                    "S3",
                    "required",
                    "The audience lacks the report motivating the questioning.",
                    actor="actor",
                )
            ],
        ),
        intent(
            "S5",
            "clue",
            "Undermine the first interpretation.",
            [
                dict(
                    audience(
                        "confirm", "The keeper lent the cloak before the crossing."
                    ),
                    proposition="loan",
                )
            ],
            emotion="doubt",
        ),
        intent(
            "S6",
            "payoff",
            "Identify the passenger.",
            [audience("confirm", "Vale was the passenger.")],
            emotion="recognition revised",
            dependencies=[
                dep(
                    "S5", "preferred", "The loan no longer prepares the identification."
                )
            ],
        ),
        dict(
            intent("planned", "payoff", "Leave room for a later payoff."),
            thread="future",
        ),
        dict(intent("X4", "promise", "Keep the question open."), thread="silence"),
    ]
)
placements = [
    dict(id="p" + x, beat=x, scene=x) for x in ["S1", "S2", "S3", "S4", "S5", "S6"]
]
book.extend(
    [
        dict(
            type="telling",
            id="main",
            name="Novels in screen order",
            policy="main",
            characterLinks=character_links,
            placements=placements,
            boundaries={"mystery": "pS4"},
        ),
        dict(
            type="telling",
            id="spin",
            name="Spin-off",
            policy="spin",
            placements=[placements[-1], *placements[:-1]],
        ),
    ]
)
by_id = {r["id"]: r for r in book}


def batch(rows):
    return dict(version=1, universe=universe, records=rows)


def put(*rows):
    return nar("import", **batch(rows))


def undo(receipt):
    return nar("undo", batch=receipt["batch"])


def view(label, view="audience", boundary="after", telling="main", **kw):
    return nar(
        "view",
        telling=telling,
        placement="p" + label,
        boundary=boundary,
        view=view,
        **kw,
    )


def first(label="S6", **kw):
    return nar(
        "first",
        **(
            dict(
                telling="main",
                placement="p" + label,
                boundary="after",
                view="audience",
                thread="mystery",
            )
            | kw
        ),
    )


def edit(label, action="cut", **kw):
    return dict(action=action, placement="p" + label, **kw)


def comparison(change=None, **kw):
    return nar(
        "compare",
        telling="main",
        limit=100,
        **({"edit": change} if change else {}),
        **kw,
    )


def findings(report, change="new"):
    return [r["finding"] for r in report["findings"]["rows"] if r["change"] == change]


def clone(record, **updates):
    return json.loads(json.dumps(record)) | updates


receipt = put(*book)
initial = nar("export")
assert put(*book)["changed"] == 0 and nar("import", **initial)["changed"] == 0
request("registration", batch(book))


def bases(results):
    return [r["basis"] for r in results["rows"]]


def review(label, **kw):
    return view(label, "author", **kw)


def restricted_snapshot():
    requests = [
        (
            op,
            dict(
                telling="main",
                placement="p" + label,
                boundary="after",
                view=v,
                **extras,
            ),
        )
        for op, label, v, extras in [
            ("view", "S2", "director", {}),
            ("view", "S3", "audience", {}),
            ("view", "S4", "character", {"character": guard}),
            ("first", "S5", "audience", {"thread": "mystery"}),
        ]
    ]
    content = [
        cli("narrative", db, op, *fmt, data=q)
        for op, q in requests
        for fmt in [(), ("--markdown",)]
    ]
    assert all(
        x not in "".join(content)
        for x in [
            "Vale",
            "Reed",
            secret,
            ".scriv",
            fixture["refs"]["B4"],
            "Ferry Keeper",
        ]
    )
    return content


snapshot = restricted_snapshot()
assert "Keep the face obscured" in snapshot[0]
private = review("S2", item=fixture["prop"])
assert (
    private["possession"]["status"] == "derived"
    and private["possession"]["assumption"]
    and private["possession"]["evidence"]
)
assert "Vale" in private["bindings"]["passenger"]["names"]
link = next(
    d
    for d in private["bindings"]["passenger"]["identityDecisions"]
    if d["ref"] == fixture["refs"]["B4"]
)
graph("decision", action="undo", target=link["id"])
assert (
    "Vale" not in review("S2")["bindings"]["passenger"]["names"]
    and restricted_snapshot() == snapshot
)
decision("link", wearer, b=fixture["v"], ref=fixture["refs"]["B4"])
assert restricted_snapshot() == snapshot
assert (
    graph("inspect", id=fixture["v"])["entity"]
    != graph("inspect", id=fixture["late"])["entity"]
)
assert (
    graph("inspect", id=fixture["office"])["entity"]
    != graph("inspect", id=fixture["late"])["entity"]
)
assert bases(first("S3")) == ["clue", "report"] and bases(
    view("S3", "character", character=guard)
) == ["heard"]
assert view("S3", "character", "before", character=guard)["state"] == "unknown"
assert view("S3", "character", character=speaker)["state"] == "unknown"
assert view("S5", "character", character=guard)["state"] == "unknown"
assert "lent the cloak" in json.dumps(view("S5")) and bases(
    first(boundary="before")
) == ["clue", "report"]
assert bases(first("S5", proposition="loan")) == ["confirm"]
assert first("S3", proposition="loan")["total"] == 0
assert bases(first()) == ["clue", "report", "confirm"]
assert bases(view("S6", "character", character=guard)) == ["heard"]
assert bases(first(telling="spin")) == ["confirm"]
assert (
    view("S1", "character", character=guard)["state"] == "unknown"
    and view("S1")["total"] == 1
)
assert nar("inspect", id="planned")["record"]["planned"]
assert comparison()["proposedCoverage"] == dict(
    mystery="resolved", future="open", silence="intentionally-unanswered"
)
# Attribution is independent of reception. The wording records the allegation without smuggling in its source.
s3 = by_id["S3"]
for keep in ["listener", "speaker"]:
    receipt = put(clone(s3, roles={keep: s3["roles"][keep]}))
    audience_row = view("S3")["rows"][-1]
    heard = view("S3", "character", character=guard)["rows"]
    assert audience_row["basis"] == "report" and audience_row["speaker"] == (
        "Nia" if keep == "speaker" else None
    )
    assert audience_row["recipient"] == ("guard" if keep == "listener" else None)
    assert bool(heard) == (keep == "listener") and (
        not heard or heard[0]["speaker"] is None
    )
    assert not view("S3", "character", character=speaker)["rows"]
    undo(receipt)
# Even a reviewed graph link in the same released paragraph cannot transfer knowledge
# until the telling's character policy explicitly allows that decision.
private_link = decision("link", speaker, b=guard, ref=refs["S3"])
assert (
    view("S3", "character", character=speaker)["state"] == "unknown"
    and restricted_snapshot() == snapshot
)
approved = put(clone(by_id["main"], characterLinks=[*character_links, private_link]))
assert bases(view("S3", "character", character=speaker)) == ["heard"]
graph("decision", action="undo", target=private_link)
assert view("S3", "character", character=speaker)["state"] == "unknown"
undo(approved)

# Off-screen learnings and belief revisions persist independently of audience placement.
x1 = intent(
    "X1",
    "clue",
    "Record the second communication.",
    [signal("character", "heard", "A second report reached the guard.")],
)
new_belief = intent(
    "X2",
    "clue",
    "Record acceptance.",
    [signal("character", "belief", "The guard accepts the allegation.")],
)
correction = intent(
    "X3",
    "clue",
    "Correct the belief.",
    [signal("character", "correction", "The guard revises the belief.")],
)
variant = clone(by_id["main"], placements=placements + [dict(id="pX3", beat="X3")])
receipt = put(x1, new_belief, correction, variant)
impact = next(f for f in findings(comparison(edit("S3"))) if f["decision"] == "dS4")
assert len(impact["characterBasis"]["rows"]) == 2
assert any(
    row["citation"]["ref"] == refs["X1"] for row in impact["characterBasis"]["rows"]
)
belief = view("X3", "character", character=guard)["rows"]
assert {r["basis"]: r["superseded"] for r in belief if "superseded" in r} == {
    "belief": True,
    "correction": False,
}
undo(receipt)
# Repeated spelling and relationship-only role stay attached to their selected original occurrences.
twin = clone(by_id["main"], placements=placements + [dict(id="pX4", beat="X4")])
receipt = put(twin)
binding = lambda: review("X4")["bindings"]["viewpoint"]
assert (
    binding()["mention"]["offset"] == texts["X4"].rindex("Reed")
    and binding()["entity"] is None
)
linked = decision("link", second_reed, b=fixture["v"])
assert binding()["entity"] and binding()["mention"]["id"] == second_reed
assert graph("inspect", id=first_reed)["entity"] is None
graph("decision", action="undo", target=linked)
assert binding()["entity"] is None and binding()["mention"]["id"] == second_reed
assert (
    "argument-derived" in graph("inspect", id=guard)["origins"]
    and graph("inspect", id=guard)["sourceKinds"] == []
)
linked = decision("link", guard, b=fixture["oren"], ref=fixture["refs"]["B4"])
assert (
    review("S3")["bindings"]["listener"]["entity"] and restricted_snapshot() == snapshot
)
graph("decision", action="undo", target=linked)
assert (
    review("S3")["bindings"]["listener"]["entity"] is None
    and restricted_snapshot() == snapshot
)
undo(receipt)
# Dependencies, optional setups, downstream chains and cycles.
for label, target, kind in [
    ("S1", "dS2", "required"),
    ("S3", "dS4", "required"),
    ("S5", "dS6", "preferred"),
    ("S6", "dS6", "open promise"),
]:
    report = comparison(edit(label))
    assert any(
        f["decision"] == target
        and f["kind"] == kind
        and f["evidence"]
        and f["thread"] == "mystery"
        for f in findings(report)
    )
    assert report["proposedCoverage"]["mystery"] == (
        "open" if label == "S6" else "resolved"
    )
moved = edit("S6", "move", before="pS2")
assert {f["kind"] for f in findings(comparison(moved))} >= {"preferred", "required"}
assert "confirm" not in bases(first("S5", edit=moved))
assert first(edit=moved)["rows"] == []
assert (
    bases(first("S5", edit=edit("S6"))) == ["clue", "report"]
    and review("S2")["bindings"]["passenger"]["entity"]
)
double = clone(by_id["main"], placements=placements + [dict(id="again", beat="S6")])
receipt = put(double)
one = first(placement="again")["rows"][-1]
two = first(placement="again", edit=edit("S6"))["rows"][-1]
assert one["citation"] == two["citation"] and one["placement"] != two["placement"]
undo(receipt)
setup = clone(
    by_id["dS4"],
    dependencies=[
        dict(
            any=["S1", "S3"],
            reason="Either introduction motivates the questioning.",
            strength="required",
        )
    ],
)
receipt = put(setup)
assert not any(f["decision"] == "dS4" for f in findings(comparison(edit("S3"))))
undo(receipt)
cycle = clone(
    by_id["dS1"], dependencies=[dep("S2", "required", "Requires the crossing.")]
)
down = clone(
    by_id["dS3"], dependencies=[dep("S2", "required", "Depends on the crossing.")]
)
receipt = put(cycle, down)
cycle_report = comparison()
assert any(f["kind"] == "cycle" for f in findings(cycle_report, "persistent"))
assert any(
    f["decision"] == "dS4" and f["chain"][-3:] == ["S2", "S3", "S4"]
    for f in findings(cycle_report, "persistent")
)
undo(receipt)
shot = clone(
    by_id["dS2"],
    signals=by_id["dS2"]["signals"]
    + [signal("director", "confirm", "Show Vale's face.")],
)
receipt = put(shot)
assert any(
    f["decision"] == "dS2" and "silhouette" in f["repair"]
    for f in findings(comparison(), "persistent")
)
assert restricted_snapshot() == snapshot
undo(receipt)
suggested = clone(shot, status="suggested", id="unconfirmed")
receipt = put(suggested)
assert restricted_snapshot() == snapshot and not any(
    f["decision"] == "unconfirmed" for f in findings(comparison(), "persistent")
)
undo(receipt)
# An invalid or cross-universe batch leaves no journal trace.
before = nar("history", limit=1)
bad = clone(by_id["S3"], id="bad", spans=[dict(span("S3"), offset=999)])
for body in [
    batch([clone(by_id["future"], id="transient"), bad]),
    dict(batch(book), universe="foreign"),
    batch([clone(by_id["dS3"], scope=["absent"])]),
]:
    err = cli("narrative", db, "import", data=body, fail=True)
    assert secret not in err and "Vale" not in err
assert nar("history", limit=1) == before and nar("export") == initial
# Previews are read-only, reproducible and independent of the private identity link.
preview = comparison(moved)
assert comparison(moved) == preview and nar("history", limit=1) == before
save = nar(
    "save", telling="main", edit=moved, saveAs="early", name="Early identification"
)
assert comparison(against="early") == preview
assert first("S5", telling="early") == first("S5", edit=moved)
assert view("S2", "director", telling="early") == view("S2", "director")
assert nar("inspect", id="main")["record"] == by_id["main"]
saved = nar("export")
cli("archive", "backup", db, out / "restored.sqlite")
assert json.loads(cli("narrative", out / "restored.sqlite", "export")) == saved
assert (
    json.loads(
        cli(
            "narrative",
            out / "restored.sqlite",
            "compare",
            data=dict(telling="main", against="early", limit=100),
        )
    )
    == preview
)
assert nar("list")["total"] > 10 and len(nar("list")["rows"]) == 10
# Stage an invented successor revision only in the disposable database backup.
with sqlite3.connect(out / "restored.sqlite") as dbcopy:
    columns = [r[1] for r in dbcopy.execute("pragma table_info(revision)")]
    old_ref = refs["S3"].split(":")[0]
    row = dict(
        zip(
            columns,
            dbcopy.execute("select * from revision where id=?", (old_ref,)).fetchone(),
        )
    )
    row.update(
        id="r-" + str(uuid.uuid4()),
        fingerprint="invented successor",
        payload=dbcopy.execute(
            "select payload from revision where id=?", (refs["S4"].split(":")[0],)
        ).fetchone()[0],
    )
    dbcopy.execute(
        "insert into revision values(" + ",".join("?" for _ in columns) + ")",
        list(row.values()),
    )
    dbcopy.execute(
        "update occurrence set head=? where id=?", (row["id"], row["occurrence"])
    )


def drift(op, **q):
    return json.loads(cli("narrative", out / "restored.sqlite", op, data=q))


old = drift("inspect", id="S3")
assert not old["current"] and old["record"]["spans"][0]["ref"] == refs["S3"]
assert drift("inspect", id="dS3")["record"]["purpose"] == by_id["dS3"]["purpose"]
assert not drift("inspect", id="dS3")["current"]
effects = findings(drift("compare", telling="main", limit=100), "persistent")
assert any(f["kind"] == "review" and f["decision"] == "dS3" for f in effects)
assert any(f["kind"] == "required" and f["decision"] == "dS4" for f in effects)
assert "report" not in bases(
    drift(
        "first",
        telling="main",
        placement="pS3",
        boundary="after",
        view="audience",
        thread="mystery",
    )
)
# Copyable author registration starts with a real citation, without altering the six-beat telling.
walk_span = dict(
    ref=refs["S2"],
    offset=texts["S2"].index("face stayed hidden"),
    quote="face stayed hidden",
)
walk = clone(
    by_id["S2"],
    id="fog-detail",
    name="Face in the fog",
    description="Reserve the face for the later identification.",
    roles={},
    spans=[walk_span],
)
walk_intent = dict(
    intent(
        "S2",
        "clue",
        "Keep the passenger unrecognizable.",
        [audience("observation", "The face stays hidden.")],
    ),
    id="fog-intent",
    beat="fog-detail",
    scope=["walk"],
)
walk_order = (
    placements[:2] + [dict(id="detail", beat="fog-detail", scene="S2")] + placements[2:]
)
walk_telling = dict(
    type="telling",
    id="walk",
    name="Passage walkthrough",
    policy="walk",
    placements=walk_order,
)
registration = batch([walk, walk_intent, walk_telling])
walk_view = dict(telling="walk", placement="detail", view="audience", boundary="after")
walk_cut = dict(telling="walk", edit=dict(action="cut", placement="detail"))
request("register-passage", registration)
request("walk-view", walk_view)
request("walk-cut", walk_cut)
check = nar("import", **registration)
assert nar("view", **walk_view)["rows"][0]["text"] == "The face stays hidden."
assert "detail" not in nar("compare", **walk_cut)["proposed"]
undo(check)
request(
    "first-before",
    dict(
        telling="main",
        placement="pS6",
        boundary="before",
        view="audience",
        thread="mystery",
    ),
)
request(
    "first-after",
    dict(
        telling="main",
        placement="pS6",
        boundary="after",
        view="audience",
        thread="mystery",
    ),
)
request(
    "guard",
    dict(
        telling="main",
        placement="pS6",
        boundary="after",
        view="character",
        character=guard,
    ),
)
request(
    "director", dict(telling="main", placement="pS2", boundary="after", view="director")
)
request(
    "author",
    dict(
        telling="main",
        placement="pS2",
        boundary="after",
        view="author",
        item=fixture["prop"],
    ),
)
request("cut", dict(telling="main", edit=edit("S3")))
request("saved-comparison", dict(telling="main", against="early"))
for filename, op, body in [
    ("private-comparison.md", "compare", dict(telling="main", edit=edit("S3"))),
    (
        "director-brief.md",
        "view",
        dict(telling="main", placement="pS2", view="director", boundary="after"),
    ),
]:
    (out / filename).write_text(cli("narrative", db, op, "--markdown", data=body))
print(out)
