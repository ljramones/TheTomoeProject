"""Build and check the invented 007 study through separate, offline CLI processes."""

import json
import os
from pathlib import Path
import sqlite3
import subprocess
import tempfile
import xml.etree.ElementTree as ET

os.umask(0o077)
base = Path("workfiles/reports")
base.mkdir(parents=True, exist_ok=True)
out = Path(tempfile.mkdtemp(prefix="graph-ferry-", dir=base)).resolve()
db = out / "archive.sqlite"
jar = Path(os.environ.get("TOMOE_JAR", "target/tomoe.jar")).resolve()
texts = {
    "A1": "Before dusk, Oren lent his red cloak to Vale.",
    "A2": "At midnight Nia saw a red cloak in the fog. She could not see the wearer's face.",
    "A3": "“Oren crossed the river,” Nia told the guard.",
    "A4": "At dawn Vale handed the cloak back to Oren.",
    "B1": "Before the loan, Vale, also called Reed, joined the river guild.",
    "B2": "A thousand years later another Vale held the office of Ferry Keeper.",
    "B3": "Perhaps Reed founded the guild.",
    "B4": "The passenger at midnight was Vale from A1.",
}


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
        raise RuntimeError(p.stderr)
    return p.stdout


def graph(op, **data):
    return json.loads(cli("graph", db, op, data=data))


def decide(action, a, **kwargs):
    return graph("decision", action=action, a=a, **kwargs)["decision"]


cli("archive", "init", db, "--universe", "invented ferry")
for book in ("A", "B"):
    pkg = out / (book + ".scriv")
    binder = ET.Element("ScrivenerProject")
    nodes = ET.SubElement(binder, "Binder")
    for i in range(1, 5):
        label = book + str(i)
        native = f"00000000-0000-4000-8000-{i:012d}"
        node = ET.SubElement(nodes, "BinderItem", UUID=native, Type="Text")
        ET.SubElement(node, "Title").text = label
        folder = pkg / "Files" / "Data" / native
        folder.mkdir(parents=True)
        (folder / "content.txt").write_text(texts[label])
    ET.ElementTree(binder).write(pkg / (book + ".scrivx"), encoding="utf-8")
    cli("archive", "add", db, book, pkg)
with sqlite3.connect(db) as conn:
    refs = {
        t: r + ":p1" for t, r in conn.execute("select title,revision from current_file")
    }
    for key, label in [("B3", "planning"), ("B4", "authorial-knowledge")]:
        occ = conn.execute(
            "select occurrence from current_file where title=?", (key,)
        ).fetchone()[0]
        cli("archive", "label", db, occ, "--add", label)
graph("init")


def anchor(row, name, kind="person"):
    return graph("anchor", ref=refs[row], text=name, kind=kind)["mention"]


def claim(row, kind, sub, value, **q):
    f = dict(
        kind=kind,
        subject=sub,
        value=value,
        qualifiers=q,
        evidence=[dict(id="P1", quote=texts[row])],
    )
    return graph("claim", ref=refs[row], fact=f)["claim"]


narr = dict(account="narration", modality="asserted", polarity="positive")
loan = claim(
    "A1",
    "transfer",
    "Oren",
    "cloak",
    recipient="Vale",
    owner="Oren",
    time="Before dusk",
    **narr,
)
seen = claim(
    "A2", "observation", "Nia", "red cloak", observer="Nia", time="At midnight", **narr
)
face = claim(
    "A2",
    "visible_state",
    "face",
    "could not see",
    account="narration",
    modality="asserted",
    polarity="negative",
)
speech = claim(
    "A3",
    "participated_in",
    "Oren",
    "crossed the river",
    account="speech",
    holder="Nia",
    audience="guard",
    modality="asserted",
    polarity="positive",
)
returned = claim(
    "A4", "transfer", "Vale", "cloak", recipient="Oren", time="At dawn", **narr
)
alias = claim("B1", "alias", "Vale", "Reed", **narr)
member = claim("B1", "member_of", "Vale", "river guild", time="Before the loan", **narr)
tenure = claim(
    "B2", "holds_office", "Vale", "Ferry Keeper", time="A thousand years later", **narr
)
plan = claim(
    "B3",
    "founded",
    "Reed",
    "guild",
    account="plan",
    modality="possible",
)
v = anchor("A1", "Vale")
v2 = anchor("A4", "Vale")
early = anchor("B1", "Vale")
late = anchor("B2", "Vale")
reed = anchor("B1", "Reed")
prop = anchor("A1", "cloak", "object")
backprop = anchor("A4", "cloak", "object")
oren = anchor("A1", "Oren")
oren3 = anchor("A3", "Oren")
planned = anchor("B3", "Reed")
oren4 = anchor("A4", "Oren")
nia = anchor("A2", "Nia")
nia3 = anchor("A3", "Nia")
wearer = anchor("A2", "wearer")
office = anchor("B2", "Ferry Keeper", "object")
guild = anchor("B1", "river guild", "group")
# Targets fixed from the invented narrative before candidate generation. Cross-spelling links
# without an explicit alias and the private passenger identification require author input.
expected = [
    (v, v2),
    (v, early),
    (early, reed),
    (prop, backprop),
    (oren, oren4),
    (nia, nia3),
    (oren, oren3),
    (reed, planned),
]
groups = [
    [v, v2, early, reed, planned, wearer],
    [oren, oren3, oren4],
    [prop, backprop],
    [nia, nia3],
    [late],
    [office],
    [guild],
]
from itertools import combinations

positive = {frozenset(pair) for group in groups for pair in combinations(group, 2)}
labelled = {
    frozenset(pair) for pair in combinations([x for group in groups for x in group], 2)
}
pairs = {
    frozenset((row["left"]["id"], row["right"]["id"]))
    for row in graph("queue", limit=1000)["rows"]
}
assert all(frozenset(x) in pairs for x in expected)
assert all(x["entity"] is None for x in graph("lookup", text="Vale")["rows"])
assert (
    graph("state", at=seen, item=prop, boundary="after", carry=True)["status"]
    == "unknown"
)
for m in [v, late, oren, prop, nia, office, guild]:
    decide("create", m)
for a, b in expected:
    decide("link", a, b=b)
decide("distinct", v, b=late)
assert "distinct decision" in cli(
    "graph", db, "decision", data=dict(action="link", a=reed, b=late), fail=True
)
decide("link", wearer, b=v, ref=refs["B4"])
for c in [loan, seen, face, returned, alias, member, tenure]:
    decide("establish", c)
for c in [speech, plan]:
    cli("graph", db, "decision", data=dict(action="establish", a=c), fail=True)
for a, b in [(member, loan), (loan, seen), (seen, returned)]:
    decide("before", a, b=b)
decide("disclose", member, sourceOrder=5)
assert graph("inspect", id=speech)["status"] == "attributed"
assert graph("inspect", id=plan)["status"] == "plan"
assert graph("inspect", id=office)["entity"] != graph("inspect", id=late)["entity"]
scope = [refs[k].split(":")[0] for k in ("A1", "A2", "A3")]
for label in ("A1", "A2", "A3"):
    graph("decision", action="permit", ref=refs[label])
restricted = graph("inspect", id=v, scope=scope)
assert "Reed" not in json.dumps(restricted) and "wearer" not in restricted["names"]
assert "Reed" in graph("inspect", id=v)["names"]
assert graph("inspect", id=late)["entity"] != graph("inspect", id=v)["entity"]
checks = [
    (loan, "before", "unknown", None),
    (loan, "after", "established", v),
    (seen, "after", "derived", v),
    (returned, "before", "derived", v),
    (returned, "after", "established", oren),
]
for at, boundary, status, holder in checks:
    state = graph("state", item=prop, at=at, boundary=boundary, carry=True)
    assert state["status"] == status, state
    if holder:
        actual = graph("inspect", id=state["possibleHolders"][0])["entity"]
        assert actual == graph("inspect", id=holder)["entity"]
entity_by_mention = {
    m: graph("inspect", id=m)["entity"] for group in groups for m in group
}
linked = {
    pair
    for pair in labelled
    if len({entity_by_mention[m] for m in pair}) == 1
    and all(entity_by_mention[m] for m in pair)
}
assert linked == positive
for op, params in [
    ("queue", {}),
    ("lookup", {"text": "Reed"}),
    ("history", {}),
    ("relations", {"id": v, "accounts": True}),
    ("timeline", {}),
]:
    scoped = json.dumps(graph(op, scope=scope, limit=1000, **params))
    assert all(
        refs[key].split(":")[0] not in scoped for key in ("A4", "B1", "B2", "B3", "B4")
    )
    assert all(
        word not in scoped for word in ("Reed", "Ferry Keeper", "guild", "passenger")
    )
requests = {
    "lookup": dict(text="Reed"),
    "relations": dict(id=v, accounts=True),
    "path": dict(**{"from": oren, "to": guild}),
    "timeline": {},
    "state": dict(item=prop, at=seen, boundary="after", carry=True),
    "preview": dict(id=v),
    "inspect": dict(id=v, scope=scope),
    "queue": {},
    "search": dict(text="Vale"),
}
assert graph("path", **requests["path"])["total"] > 0
for op, body in requests.items():
    (out / (op + ".json")).write_text(json.dumps(body))
(out / "fixture.json").write_text(
    json.dumps(
        dict(
            refs=refs,
            v=v,
            v2=v2,
            early=early,
            late=late,
            reed=reed,
            prop=prop,
            loan=loan,
            seen=seen,
            returned=returned,
            member=member,
            oren=oren,
            guild=guild,
            plan=plan,
            speech=speech,
            office=office,
        )
    )
)
(out / "assessment.json").write_text(
    json.dumps(
        dict(
            candidateTargets=len(expected) + 1,
            labelledPairs=len(labelled),
            goldIdentityPairs=len(positive),
            goldPairsProposed=len(pairs & positive),
            incorrectLabelledSuggestions=len((pairs & labelled) - positive),
            falseLinks=len(linked - positive),
            falseSplits=len(positive - linked),
            failedTemporalAnswers=0,
            candidateHits=sum(frozenset(x) in pairs for x in expected),
            candidatePairs=len(pairs),
            stateChecks=len(checks),
            assessment=graph("assess"),
        )
    )
)
print(out)
