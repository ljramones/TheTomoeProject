"""Verify a 009A archive restore with a local, non-model MCP harness. Print aggregates only."""

from pathlib import Path
import hashlib
import json
import os
import runpy
import shutil
import sqlite3
import sys
import tempfile

os.umask(0o077)
root = Path(__file__).resolve().parents[1]
client = runpy.run_path(str(root / "scripts/mcp-client.py"))
study = Path(sys.argv[1]).resolve()
private = (root / "workfiles/reports").resolve()
if not study.is_relative_to(private):
    raise SystemExit("Choose an ignored local 009A study.")
dest = Path(tempfile.mkdtemp(dir=private, prefix="mcp-compatibility-")).resolve()


def read(p):
    return json.loads(p.read_text())


def digest(p):
    with p.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def verify(flag):
    if not flag:
        raise SystemExit("Compatibility check failed.")


def copied(name):
    origin = study / name
    target = dest / name
    target.parent.mkdir(exist_ok=True, parents=True)
    shutil.copyfile(origin, target)
    verify(digest(origin) == digest(target))
    return target


accepted = read(study / "protected.json")
original = study / "archive.sqlite"
expected = accepted[str(original)]
verify(
    digest(original) == expected
    and all(not Path(str(original) + s).exists() for s in ("-wal", "-shm", "-journal"))
)
db = copied("archive.sqlite")
with sqlite3.connect(db.as_uri() + "?mode=ro&immutable=1", uri=True) as conn:
    verify(
        conn.execute("pragma integrity_check").fetchone() == ("ok",)
        and not conn.execute("pragma foreign_key_check").fetchone()
    )
base = "baseline/review.json"
comp = "reading-desk/comparison.json"
req = copied("request.json")
q = read(req)
verify(q["audience"] == "author" and "spans" in q and "draft" not in q)
java = read(copied(base))
companion = read(copied(comp))
verify(digest(study / base) in accepted.values())
files = ["request.json", base, comp]
heads = {}
for scope, arms in [("selected", ("F", "P")), ("same-item", ("F",))]:
    bundle = Path(scope)
    verify(read(study / bundle / "manifest.json")["archiveDigest"] == expected)
    for f in ["manifest.json", "review.json"] + [a + ".md" for a in arms]:
        copied(bundle / f)
        files.append(str(bundle / f))
    for arm in arms:
        key = "draft" if scope == "same-item" else arm
        result = bundle / ("local-" + arm)
        for f in ["response.md", "result.json"]:
            copied(result / f)
            files.append(str(result / f))
        heads[key] = dict(bundle=str(bundle), result=str(result))
spec = dict(
    label="Scoped reading",
    snapshot=expected,
    bundle="selected",
    request="request.json",
    review=base,
    companion=comp,
    readings=heads,
    pins={f: digest(dest / f) for f in files},
)
projects = sorted({q["project"], *q.get("evidenceProjects", [])})
config = dict(
    archive=db.name,
    sha256=expected,
    universe=q["universe"],
    projects={f"project{i + 1}": a for i, a in enumerate(projects)},
    audience="author",
    capabilities=["status", "review", "passage"],
    reviews=[spec],
)
cfg = dest / "operator.json"
cfg.write_text(json.dumps(config, indent=2))
before = client["fingerprint"](dest)
with client["session"](cfg) as c:
    status = c.call("status")
    h = status["reviews"]["Scoped reading"]
    summary = c.call("review", review=h)
    verify(
        summary["issues"] == len(java["findings"])
        and summary["coverage"] == java["coverage"]
    )
    for k in (
        "internalCompared",
        "independentlyComparableClaims",
        "javaStatus",
        "modelCoverage",
    ):
        verify(summary[k] == companion[k])
    verify(
        summary["scope"]["paragraphs"] == companion["draftParagraphs"]
        and summary["scope"]["eligibleSearchParagraphs"]
        == companion["javaNormalEvidenceParagraphs"]
    )
    totals = {}
    for arm, label in [
        ("P", "Compact reading"),
        ("F", "Full reading"),
        ("draft", "Draft-only reading"),
    ]:
        got = c.call("review", review=h, view="leads", reading=arm)
        valid = got.get("matches", {}).get("total", 0)
        verify(valid == companion["arms"][label]["leads"])
        for lead in got.get("matches", {}).get("rows", []):
            detail = c.call(
                "review", review=h, view="evidence", reading=arm, handle=lead["handle"]
            )
            for ref in (
                detail["affected"]
                + detail["internalEvidence"]
                + detail["independentlyEligibleEvidence"]
            ):
                verify(bool(c.call("passage", reference=ref)["text"]))
        totals[arm] = valid
    verify(summary["scope"]["readingTypes"]["draft"] == "no citation-valid leads")
verify(
    before == client["fingerprint"](dest)
    and digest(original) == expected
    and digest(study / base) == digest(dest / base)
)
summary = dict(
    paragraphs=summary["scope"]["paragraphs"],
    eligible=summary["scope"]["eligibleSearchParagraphs"],
    javaIssues=summary["issues"],
    independent=summary["independentlyComparableClaims"],
    internal=summary["internalCompared"],
    citationValid=totals,
    verifiedFiles=len(before),
    archiveAndReviewBytesUnchanged=True,
)
(dest / "aggregate-parity.json").write_text(json.dumps(summary, indent=2))
print(json.dumps(summary))
