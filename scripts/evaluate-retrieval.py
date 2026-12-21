#!/usr/bin/env python3
"""Repeatable invented questions. The answer key is independent of Tomoe's ranking."""
import argparse
import json
import sqlite3
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET

SHARED = "Nera left the winter ferry at the east landing."
EXTRA = "Her ticket also named the copper passenger."
NEGATIVE = "The winter ferry does not carry lamps."
EARLY = "The lantern trial began in year 12 according to the harbor register."
LATE = "The lantern trial began in year 19 according to the island register."
SALT = "Blue salt turns amber when the assay is complete."
# (question, allowed source aliases/native items and verbatim evidence). Each requirement is independent.
CASES = [
    ("character", "Nera", [(("A/log", "B/copy", "B/variant"), SHARED), (("B/variant",), EXTRA)]),
    ("research", '"blue salt" assay', [(("A/assay",), SALT)]),
    ("addition", "copper passenger", [(("B/variant",), EXTRA)]),
    ("negation", "winter ferry lamps", [(("A/rule",), NEGATIVE)]),
    ("conflict", "lantern trial year", [(("A/early",), EARLY), (("B/late",), LATE)]),
    ("table", "quartz toll", [(("B/grid",), "Quartz toll"), (("B/grid",), "Seven shells")]),
    ("private copy", '"blue salt"', [(("A/assay",), SALT)]),
    ("absent", "azimuthal zephyrglass", []),
]
FILL = "At the station the clerk counted empty crates and stacked them along the wall. " * 12
DOCS = {
    "A/log": ("East register", SHARED), "B/copy": ("Copied register", SHARED),
    "B/variant": ("West register", SHARED + "\n" + EXTRA), "A/rule": ("Boat rules", NEGATIVE),
    "A/assay": ("Assays", SALT), "B/restricted": ("Private consultation", SALT),
    "A/early": ("Harbor dates", EARLY), "B/late": ("Island dates", LATE),
    "A/chapter": ("Travel", ("winter " * 70) + "ends."),
    "B/grid": ("Toll book", r"{\rtf1\ansi Before\par \trowd\clmgf\cellx40\clmrg\cellx80 Quartz toll\cell\cell\row \trowd\cellx40\cellx80 Ticket\cell Seven shells\cell\row After\par " + FILL + "}"),
}

def fixtures(directory):
    for alias in ("A", "B"):
        package = directory / (alias + ".scriv")
        root = ET.Element("ScrivenerProject")
        binder = ET.SubElement(root, "Binder")
        for branch, kind in (("research", "ResearchFolder"), ("draft", "DraftFolder")):
            parent = ET.SubElement(binder, "BinderItem", ID=branch, Type=kind)
            ET.SubElement(parent, "Title").text = branch
            children = ET.SubElement(parent, "Children")
            for key, (title, body) in DOCS.items():
                book, item = key.split("/")
                manuscript = item in {"chapter", "log", "copy", "variant"}
                if book != alias or manuscript != (branch == "draft"):
                    continue
                node = ET.SubElement(children, "BinderItem", ID=item, Type="Text")
                ET.SubElement(node, "Title").text = title
                dest = package / "Files" / "Data" / item
                dest.mkdir(parents=True)
                if item == "grid":
                    (dest / "content.rtf").write_text(body)
                else:
                    (dest / "content.txt").write_text(body + "\n" + FILL)
        ET.ElementTree(root).write(package / (alias + ".scrivx"), encoding="utf-8")


BREAK = re.compile(r"\r\n|[\r\n\u0085\u2028\u2029]")
ADDRESS = re.compile("\ufdd0\ufdd0([0-9.,/:>@]+)\ufdd2")


def readable(raw):
    raw = ADDRESS.sub(lambda m: "[cell " + m[1] + "]", raw)
    return raw.translate({0xfdd0: "[row]", 0xfdd1: "[cell end]", 0xfdd2: "[row end]"})


def catalog(db):
    with sqlite3.connect(db.resolve().as_uri() + "?mode=ro", uri=True) as conn:
        conn.row_factory = sqlite3.Row
        return {r["revision"]: dict(r) for r in conn.execute("""
            SELECT f.*, p.raw, EXISTS(SELECT 1 FROM label l WHERE l.occurrence=f.occurrence
            AND l.name='authorial-knowledge') restricted FROM current_file f JOIN payload p ON p.id=f.payload
            WHERE f.status='extracted' AND f.branch!='trash' ORDER BY f.alias,f.path""")}


def parts(ref):
    match = re.fullmatch(r"(.+):p(\d+)(?:-(\d+))?", ref)
    return match[1], int(match[2]), int(match[3] or match[2])


def resolve(docs, ref):
    revision, first, last = parts(ref)
    item = docs[revision]
    assert not item["restricted"]
    raw = item["raw"]
    breaks = list(BREAK.finditer(raw))
    assert 1 <= first <= last <= len(breaks) + 1
    return raw[breaks[first - 2].end() if first > 1 else 0:
               breaks[last - 1].start() if last <= len(breaks) else len(raw)]


def serialize(query, coverage, selections):
    result = (f"# Evidence\n\n{query}\n\nCoverage: {coverage['affectedFiles']} unresolved files, "
              f"{coverage['inventoryWarnings']} inventory warnings.\n")
    return result + "".join(f"\n[{ref}]\n{readable(raw)}\n" for ref, raw in selections)


def baseline(docs, revisions):
    distinct = {}
    for rev in revisions:
        raw = docs[rev]["raw"]
        assert not docs[rev]["restricted"]
        paragraphs = len(BREAK.findall(raw)) + 1
        ref = rev + ":p1" + (f"-{paragraphs}" if paragraphs > 1 else "")
        distinct.setdefault(raw, ref)
    return [(ref, raw) for raw, ref in distinct.items()]


def verify_export(docs, query, preview, path):
    if not preview["selectedSpans"]:
        assert not path.exists() and not Path(str(path) + ".manifest.json").exists()
        return []
    manifest = json.loads(Path(str(path) + ".manifest.json").read_bytes())
    evidence, sources = [], []
    for span in manifest["selected"]:
        ref = span["reference"]
        raw = resolve(docs, ref)
        evidence.append((ref, raw))
        assert ref in [s["reference"] for s in span["sources"]]
        for source in span["sources"]:
            copy = source["reference"]
            assert resolve(docs, copy) == raw
            rev, _, _ = parts(copy)
            loc, doc = source["location"], docs[rev]
            assert all(loc[k] == doc[v] for k, v in (("revision","revision"), ("occurrence","occurrence"),
                       ("project","alias"), ("branch","branch"), ("path","path"), ("role","role"), ("title","title")))
            sources.append((copy, raw))
    assert manifest["tokens"] == preview["tokens"]
    assert path.read_bytes() == serialize(query, preview["coverage"], evidence).encode()
    return sources


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tokenizer", type=Path, required=True)
    parser.add_argument("--jar", type=Path, default=Path("target/tomoe.jar"))
    args = parser.parse_args()
    os.umask(0o077)
    output = Path("workfiles/reports")
    output.mkdir(parents=True, exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix="invented-005-", dir=output)).resolve()
    db = directory / "test.sqlite"

    def cli(command, *options):
        result = subprocess.run(["java", "-jar", args.jar, "archive", command, db, *options,
                                 "--format", "json"], check=True, capture_output=True)
        return json.loads(result.stdout)

    def count(path):
        return cli("tokens", "--tokenizer", args.tokenizer, "--input", path)["tokens"]

    fixtures(directory)
    cli("init", "--universe", "invented")
    for alias in "AB":
        cli("add", alias, directory / (alias + ".scriv"))
    docs = catalog(db)
    named = {d["alias"] + "/" + json.loads(d["location"])["items"][-1]["nativeId"]: r for r,d in docs.items()}
    cli("label", docs[named["B/restricted"]]["occurrence"], "--add", "authorial-knowledge")
    docs = catalog(db)
    scores = []
    for name, query, required in CASES:
        revisions = dict.fromkeys(named[key] for keys, _ in required for key in keys)
        whole = baseline(docs, revisions)
        for budget in (2000, 8000):
            dest = directory / f"{name}-{budget}.md"
            start = time.monotonic()
            result = cli("context", query, "--budget", str(budget), "--tokenizer", args.tokenizer, "--out", dest)
            elapsed = round(time.monotonic() - start, 3)
            sources = verify_export(docs, query, result, dest)
            missed = [i + 1 for i, (keys, fact) in enumerate(required)
                      if not any(parts(ref)[0] in {named[k] for k in keys} and fact in raw for ref,raw in sources)]
            baseline_path = directory / (name + "-whole.md")
            baseline_path.write_bytes(serialize(query, result["coverage"], whole).encode())
            base = count(baseline_path) if whole else 0
            final = count(dest) if sources else 0
            assert final == result["tokens"] and final <= budget
            assert bool(sources) == bool(required)
            if name == "research" and budget == 2000:
                for ceiling in (final, final - 1, 1):
                    boundary = directory / f"boundary-{ceiling}.md"
                    preview = cli("context", query, "--tokenizer", args.tokenizer,
                                  "--budget", str(ceiling), "--out", boundary)
                    assert preview["tokens"] == (final if ceiling == final else 0)
                    verify_export(docs, query, preview, boundary)
                # Inclusion is deliberate even when identical wording has an unrestricted copy.
                explicit = directory / "explicit-private.md"
                cli("context", query, "--tokenizer", args.tokenizer, "--budget", "2000",
                    "--include-private", "--out", explicit)
                manifest = json.loads(Path(str(explicit) + ".manifest.json").read_bytes())
                assert any(source["location"]["revision"] == named["B/restricted"]
                           for span in manifest["selected"] for source in span["sources"])
            scores.append(dict(case=name, budget=budget, whole=base, packet=final, required=len(required),
                               found=len(required)-len(missed), missed=missed, citations=len(sources), seconds=elapsed,
                               savingsPct=round(100*(base-final)/base,2) if not missed and base else None))
    (directory / "scores.json").write_text(json.dumps(scores, indent=2) + "\n")
    for score in scores:
        print(json.dumps(score))
    print(directory)
    return int(any(score["missed"] for score in scores))


if __name__ == "__main__":
    raise SystemExit(main())
