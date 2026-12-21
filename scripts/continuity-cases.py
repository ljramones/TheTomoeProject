"""Score invented editorial controls through the packaged CLI, with independent expected outcomes."""
from collections import Counter
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time

os.umask(0o077)
jar = Path(os.environ.get("TOMOE_JAR", "target/tomoe.jar")).resolve()
scripts = Path(__file__).resolve().parent
example = Path(subprocess.check_output([sys.executable, "-B", str(scripts/"continuity-demo.py")], text=True).strip())
ferry = Path(sys.argv[1])  # Completed output of continuity-ferry.py, containing only invented writing.
base = Path(tempfile.mkdtemp(dir="workfiles/reports", prefix="continuity-controls-")).resolve()
qty, prop, place = "Quantities", "Possession and physical state", "Time and location"
identity, know, reveal = "Identity and relationships", "Knowledge and attribution", "Narrative disclosure"
ask, hard, accounts = "Check this", "Contradiction", "Competing accounts"
ledger = []
elapsed = time.monotonic()
request = json.loads((example/"check.json").read_text())
draft = base/"variant.md"
request["draft"] = str(draft)
req = base/"request.json"
req.write_text(json.dumps(request))


def score(label, folder, family, expected):
    report = json.loads((folder/"review.json").read_text())
    got = [c["priority"] for c in report["findings"] if c["family"] == family]
    wanted = [] if expected in ("clean", "abstain") else [expected]
    diag = json.loads((folder/"diagnostics.json").read_text())
    ledger.append(dict(case=label, family=family, expected=expected, observed=got,
                       missed=sum((Counter(wanted)-Counter(got)).values()),
                       spurious=sum((Counter(got)-Counter(wanted)).values()),
                       citations=diag["verifiedFindingCitations"], elapsedMs=diag["elapsedMilliseconds"]))
    for other in {c["family"] for c in report["findings"]} - {family}:
        extras = [c["priority"] for c in report["findings"] if c["family"] == other]
        ledger.append(dict(case=label, family=other, expected="clean", observed=extras,
                           missed=0, spurious=len(extras)))


start = "The sealed quiver held seven arrows. "
loan = "Lio passed the ivory seal to Tavi. "
use = "Then Lio raised the ivory seal."
dated = "At 13:10 on 1601-02-11, Eda stood in the city of Lorn. "
for i, (family, expected, text) in enumerate([
    (qty, hard, start+"Uma spent nine arrows from the quiver."),
    (qty, "clean", start+"Uma put two arrows into the quiver. Uma spent nine arrows from the quiver."),
    (qty, "abstain", "Three soldiers were disabled. One soldier reappeared."),
    (prop, ask, loan+use),
    (prop, "clean", loan+"Tavi handed Lio the ivory seal. "+use),
    (prop, "clean", loan+use.replace("ivory","brass")),
    (prop, "abstain", "Lio intended to lend the ivory seal to Tavi. "+use),
    (place, ask, dated+"At that instant, she stood in the city of Rill."),
    (place, "abstain", dated+"In a flashback she stood in the city of Rill."),
    (know, accounts, "“The north door was barred,” said Yra. “The north door was not barred,” Vito said."),
    (know, "clean", "“The north door was barred,” said Yra. “The south door was not barred,” Vito said."),
    (identity, "clean", "Mina thought Sol was her sister. “She is not my sister,” Mina said."),
    (identity, "abstain", "The Chancellor held office in 1130. The Chancellor held office in 1580."),
]):
    draft.write_text(text)
    folder = base/str(i+1)
    subprocess.run(["java","-jar",str(jar),"continuity","check",str(example/"archive.sqlite"),"--request",str(req),
                    "--out",str(folder)], check=True, stdout=subprocess.DEVNULL)
    score("prose-"+str(i+1), folder, family, expected)

for label, family, expected in [
    ("sighting",know,ask),("hearsay",know,"clean"),("unknown-speaker",know,"abstain"),
    ("early-reveal",reveal,ask),("after-reveal",reveal,"clean"),("adjacent-wording",reveal,"clean"),("removed-setup",reveal,ask),
    ("retained-setup",reveal,"clean"),("alternative-setup",reveal,"clean"),
    ("unlinked",identity,"abstain"),("linked",identity,ask),("undo-link",identity,"abstain"),
    ("registered-loan",prop,ask),("handoff",prop,"clean"),
]:
    score(label, ferry/label, family, expected)
summary = {}
for row in ledger:
    group = summary.setdefault(row["family"], Counter())
    group[row["expected"]] += 1
    for key in ("missed","spurious"):
        group[key] += row[key]
(base/"results.json").write_text(json.dumps(dict(cases=ledger, families=summary,
    elapsedSeconds=time.monotonic()-elapsed), indent=2))
print(base)
if any(r["missed"] or r["spurious"] for r in ledger):
    raise SystemExit("An invented case differed from its expected editorial outcome.")
