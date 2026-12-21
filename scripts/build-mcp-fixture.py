"""Rebuild the portable invented fixture using the existing ferry and a verified Burr config."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import tempfile
import zipfile
import xml.etree.ElementTree as ET

os.umask(0o077)
root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--ferry", type=Path)
parser.add_argument("--out", type=Path, required=True)
args = parser.parse_args()
jar = root / "target/tomoe.jar"


def cli(*a, data=None):
    return subprocess.check_output(
        ["java", "-jar", str(jar), *map(str, a)],
        input=json.dumps(data or {}),
        text=True,
    )


def save(p, v):
    p.write_text(json.dumps(v, indent=2) + "\n")


def load(p):
    return json.loads(p.read_text())


def digest(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()


base = Path(
    tempfile.mkdtemp(dir=root / "workfiles/reports", prefix="mcp-seed-")
).resolve()
ferry = args.ferry or Path(
    subprocess.check_output(
        ["python3", str(root / "scripts/ferry-narrative.py")], text=True
    ).strip()
)
db = base / "snapshot.sqlite"
cli("archive", "backup", ferry / "archive.sqlite", db)
book = json.loads(cli("narrative", db, "export"))
records = {r["id"]: r for r in book["records"]}
assert (
    records["S3"]["spans"][0]["quote"]
    == "“I saw the keeper cross,” Nia told the guard."
)
pkg = base / "Sources.scriv"
folder = pkg / "Files/Data/before"
folder.mkdir(parents=True)
xml = ET.fromstring(
    '<ScrivenerProject Version="2.0"><Binder><BinderItem UUID="draft" Type="DraftFolder"><Title>Manuscript</Title><Children><BinderItem UUID="before" Type="Text"><Title>Witness accounts</Title></BinderItem></Children></BinderItem></Binder></ScrivenerProject>'
)
grid = ET.SubElement(xml.find(".//Children"), "BinderItem", UUID="grid", Type="Text")
ET.SubElement(grid, "Title").text = "Tide board"
gridfolder = pkg / "Files/Data/grid"
gridfolder.mkdir(parents=True)
(gridfolder / "content.rtf").write_text(
    r"{\rtf1\ansi \itap1\trowd\clmgf\cellx40\clmrg\cellx80\cellx120 Tide board\cell\cell Berth\cell\row \itap1\trowd\cellx40\cellx80\cellx120 Highwater\cell Noon\cell East\cell\row}"
)
ET.ElementTree(xml).write(pkg / "Sources.scrivx", encoding="utf-8")
rows = ["Nia told the guard what she had seen. He heard her account from the quay."]
rows += [
    "The ferry register mentions the crossing on leaf " + str(i) + "."
    for i in range(2, 16)
]
rows += ["The watch ledger placed the guard indoors during the crossing."]
rows[1] = (
    "The spiral brooch identified the passenger. The hearing was the first approved disclosure."
)
(folder / "content.txt").write_text("\n".join(rows))
cli("archive", "add", db, "Sources", pkg)
# Synthetic source roots have no operational role on this immutable backup.
with sqlite3.connect(db) as con:
    con.execute(
        "update project set root='/invented/'||alias||'.scriv',source=alias||'.scrivx'"
    )
    rev = con.execute(
        "select revision from current_file where alias='Sources' and title='Witness accounts'"
    ).fetchone()[0]
    uid = con.execute("select uuid from archive").fetchone()[0]
    for bid, body in con.execute("select id,inventory from binder").fetchall():
        ob = json.loads(body)
        if isinstance(ob, dict) and "root" in ob:
            ob["root"] = "/invented"
        con.execute("update binder set inventory=? where id=?", (json.dumps(ob), bid))
    con.commit()
    con.execute("vacuum")
projects = ["A", "B", "ScreenA", "ScreenB", "Sources"]
reviews = []


def review(label, text, options=None, editorial=False):
    dest = base / label
    dest.mkdir()
    draft = dest / "draft.md"
    draft.write_text(text)
    request = dest / "request.json"
    save(
        request,
        dict(
            universe=uid,
            audience="author",
            project="ScreenA",
            evidenceProjects=projects,
            draft="draft.md",
        )
        | (options or {}),
    )
    desk = dest / "java"
    cli("continuity", "check", db, "--request", request, "--out", desk)
    spec = dict(
        label=label,
        snapshot=digest(db),
        request=str(request.relative_to(base)),
        review=str((desk / "review.json").relative_to(base)),
        pins={},
    )
    files = [request, draft, desk / "review.json"]
    if editorial:
        heads = {}
        for tag, rule in [("selected", rev), ("single", "none")]:
            bundle = dest / tag
            cli(
                "editorial",
                "export",
                db,
                "--request",
                request,
                "--references",
                rule,
                "--tokenizer",
                root / "workfiles/tokenizers/llama31.json",
                "--out",
                bundle,
            )
            m = load(bundle / "manifest.json")
            for arm, p in m["packets"].items():
                name = "draft" if tag == "single" else arm
                key = p["key"]
                witnesses = [
                    r
                    for r in p["ids"]
                    if r
                    in (
                        ("R002",)
                        if label in ("Brooch", "Covered")
                        else ("R001", "R016")
                    )
                ]
                assert witnesses or name == "draft"
                if name == "draft":
                    ev = "D001"
                else:
                    ev = ", ".join(witnesses)
                answer = dest / "synthetic-answer.md"
                answer.write_text(
                    f"Request: {key}\n## Did the guard witness the crossing?\nDraft: D001\nEvidence: {ev}\nType: question\nTension: The guard claims a personal sighting. "
                    + (
                        "The separate watch ledger also places him indoors."
                        if name == "F"
                        else "Hearing testimony leaves his own opportunity to observe unresolved."
                    )
                    + "\nAlternative: He could be deliberately misleading the listener."
                )
                if label in ("Brooch", "Covered") and name != "draft":
                    answer.write_text(
                        f"Request: {key}\n## Is the passenger identifiable before the hearing?\nDraft: D001\nEvidence: {ev}\nTension: The timing of the visible brooch may disclose the passenger.\nAlternative: A coat could conceal the brooch."
                    )
                if label == "Covered" and name == "F":
                    answer.write_text(f"Request: {key}\nNo supported concern.")
                out = bundle / ("import-" + arm)
                cli(
                    "editorial",
                    "import",
                    db,
                    "--bundle",
                    bundle,
                    "--arm",
                    arm,
                    "--reader",
                    "Invented reader",
                    "--answer",
                    answer,
                    "--out",
                    out,
                )
                heads[name] = dict(
                    bundle=str(bundle.relative_to(base)),
                    result=str(out.relative_to(base)),
                )
                files.extend(
                    [out / "response.md", out / "result.json", bundle / (arm + ".md")]
                )
            files.extend([bundle / "manifest.json", bundle / "review.json"])
        desk = dest / "desk"
        cli(
            "editorial",
            "render",
            db,
            "--bundle",
            dest / "selected",
            "--full",
            dest / "selected/import-F",
            "--compact",
            dest / "selected/import-P",
            "--single-bundle",
            dest / "single",
            "--single",
            dest / "single/import-F",
            "--out",
            desk,
        )
        for tag in ("selected", "single"):
            path = dest / tag / "manifest.json"
            m = load(path)
            m.update(request="request.json", draftPath="draft.md")
            save(path, m)
        spec.update(
            bundle=str((dest / "selected").relative_to(base)),
            companion=str((desk / "comparison.json").relative_to(base)),
            readings=heads,
        )
        files.append(desk / "comparison.json")
    for f in files:
        spec["pins"][str(f.relative_to(base))] = digest(f)
    reviews.append(spec)


review(
    "Witness", "I witnessed the ferry crossing myself, said the guard.", editorial=True
)
review("Reveal", "Vale had crossed in red.", dict(telling="main", placement="pS2"))
review(
    "Inventory",
    "The sealed case held two coins. Hana withdrew four coins from the case.",
)
review(
    "Balanced", "The sealed case held two coins. Hana withdrew one coin from the case."
)
review(
    "Brooch",
    "The passenger showed a distinctive spiral brooch in the crowd.",
    editorial=True,
)
review(
    "Covered",
    "The passenger kept the spiral brooch covered beneath a coat.",
    editorial=True,
)
common = dict(
    archive=db.name, sha256=digest(db), universe=uid, projects={s: s for s in projects}
)
save(
    base / "author.json",
    common
    | dict(
        audience="author",
        capabilities=[
            "status",
            "search",
            "passage",
            "context",
            "graph",
            "narrative",
            "review",
        ],
        telling="main",
        placements={"crossing": "pS2", "testimony": "pS3", "reveal": "pS6"},
        thread="mystery",
        reviews=reviews,
    ),
)
save(
    base / "director.json",
    common
    | dict(
        audience="director",
        capabilities=["status", "narrative"],
        telling="main",
        placement="pS2",
    ),
)
paths = {"author.json", "director.json", db.name}
for r in reviews:
    paths.update(r["pins"])
args.out.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(args.out, "x", zipfile.ZIP_DEFLATED) as z:
    for f in sorted(paths):
        z.write(base / f, f)
print("Invented fixture written.")
