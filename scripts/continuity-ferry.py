"""Exercise the continuity CLI on a disposable copy of the registered invented ferry."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

os.umask(0o077)
demo = Path(sys.argv[1]).resolve()
jar = Path(os.environ.get("TOMOE_JAR", "target/tomoe.jar")).resolve()
base = Path(tempfile.mkdtemp(prefix="continuity-ferry-", dir="workfiles/reports")).resolve()
db = base / "archive.sqlite"


def cli(*args, data=None):
    run = subprocess.run(["java", "-jar", str(jar), *map(str, args)], text=True,
                         input=json.dumps(data or {}), capture_output=True)
    if run.returncode:
        raise RuntimeError(run.stderr)
    return json.loads(run.stdout) if args[0] != "archive" else None


def landmark(op, **kw):
    return cli("narrative", db, op, data=kw)


def graph(op, **kw):
    return cli("graph", db, op, data=kw)


cli("archive", "backup", demo / "archive.sqlite", db)
registration = landmark("export")
records = {r["id"]: r for r in registration["records"]}
assert {"S1", "S2", "S3", "S4", "S5", "S6"} <= records.keys()


def review(label, text, **extra):
    path = base / "passage.md"
    path.write_text(text)
    req = dict(universe=registration["universe"], project="ScreenA", evidenceProjects=["ScreenB", "A", "B"],
               draft=str(path), audience="author", telling="main", placement="pS2") | extra
    request = base / (label + ".json")
    request.write_text(json.dumps(req))
    out = base / label
    cli("continuity", "check", db, "--request", request, "--out", out)
    return json.loads((out / "review.json").read_text())


def family(report, name):
    return [c for c in report["findings"] if c["family"] == name]


def receipt(*rows):
    return landmark("import", version=1, universe=registration["universe"], records=rows)["batch"]


speech = "I witnessed the crossing myself."
guard = records["S3"]["roles"]["listener"]
speaker = records["S3"]["roles"]["speaker"]
context = dict(placement="pS3", viewpoint=guard, thread="mystery", statement=speech)
assert family(review("sighting", speech, **context), "Knowledge and attribution")
hearsay = "Nia told me the keeper crossed."
assert not family(review("hearsay", hearsay, **(context | {"statement": hearsay})), "Knowledge and attribution")
batch = receipt(records["S3"] | {"roles": {"listener": guard}})
assert not family(review("unknown-speaker", speech, **context), "Knowledge and attribution")
landmark("undo", batch=batch)

reveal = "Vale had crossed in red."
assert family(review("early-reveal", reveal), "Narrative disclosure")
assert not family(review("adjacent-wording", "Later the passenger identified herself."), "Narrative disclosure")
assert not family(review("after-reveal", reveal, placement="pS6"), "Narrative disclosure")
review("director", reveal, audience="director")
s3ref = records["S3"]["spans"][0]["ref"]
change = graph("decision", action="link", a=speaker, b=guard, ref=s3ref)["decision"]
review("director-with-new-link", "cobalt-sparrow-private " + reveal, audience="director")
for name in ("review.json", "index.html"):
    raw = (base/"director"/name).read_bytes()
    assert raw == (base/"director-with-new-link"/name).read_bytes()
    assert b"Keep the face obscured" in raw
    for forbidden in (b"Vale", b"cobalt-sparrow", b"Nia", b"pS6", b"r-0000", b"passenger"):
        assert forbidden not in raw
graph("decision", action="undo", target=change)

rev = s3ref.split(":")[0]
replacement = dict(replaces=rev, placement="pS3")
removed = review("removed-setup", "The guard shut the gate.", **replacement)
assert any("motivating" in c["reading"] for c in family(removed, "Narrative disclosure"))
retained = review("retained-setup", records["S3"]["spans"][0]["quote"], **replacement)
assert not family(retained, "Narrative disclosure")
# Register a second approved setup before the dependent beat in this disposable telling.
main = records["main"]
order = list(main["placements"])
order.insert(3, dict(id="pX1", beat="X1", scene="gate"))
dep = records["dS4"]
batch = receipt(main | {"placements": order},
                dep | {"dependencies": [dep["dependencies"][0] | {"any": ["S3", "X1"]}]})
assert not family(review("alternative-setup", "The guard shut the gate.", **replacement), "Narrative disclosure")
landmark("undo", batch=batch)

# A private graph link joins two local occurrences only for its active lifetime.
left = graph("lookup", text="Nia")["rows"]
a = next(x["mention"]["id"] for x in left if x["mention"]["ref"] == s3ref)
anchors = dict(identity={"left": a, "right": guard})
identity = "Nia and guard were different people."
assert not family(review("unlinked", identity, **anchors), "Identity and relationships")
link = graph("decision", action="link", a=a, b=guard, ref=s3ref)["decision"]
assert family(review("linked", identity, **anchors), "Identity and relationships")
graph("decision", action="undo", target=link)
assert not family(review("undo-link", identity, **anchors), "Identity and relationships")

item = json.loads((demo/"author.json").read_text())["item"]
actor = next(x["mention"]["id"] for x in graph("lookup", text="Oren")["rows"]
             if x["mention"]["ref"] == records["S1"]["spans"][0]["ref"])
bindings = dict(item=item, wearer=actor, storyEvent=records["S2"]["event"], persistPossession=True)
loan = review("registered-loan", "At midnight, Oren wore the cloak.", **bindings)
assert any("recorded loan" in c["title"] for c in family(loan, "Possession and physical state"))
assert {"Earlier", "Later"} <= {e["basis"].split(" · ")[0] for c in family(loan,"Possession and physical state") for e in c["evidence"]}
fixed = review("handoff", "Vale returned the cloak to Oren. Then Oren wore the cloak.", **bindings)
assert not family(fixed, "Possession and physical state")
print(base)
