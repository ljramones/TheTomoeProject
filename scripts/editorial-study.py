"""Prepare fixed invented cohorts and private packets, or execute the frozen local study."""

import argparse
import json
import re
import os
from pathlib import Path
import shutil
import sqlite3
import subprocess
import uuid
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
os.umask(0o077)
p = argparse.ArgumentParser()
p.add_argument("operation", choices=["prepare", "run", "report", "verify"])
p.add_argument("study", type=Path)
p.add_argument("--local-inference", action="store_true")
p.add_argument(
    "--edition",
    default="reading",
    help="Fresh output directory name for a report edition",
)
args = p.parse_args()
study = args.study.resolve()
if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_-]*", args.edition):
    raise SystemExit("Choose a directory name for the report edition.")
if not study.is_relative_to((ROOT / "workfiles/reports").resolve()):
    raise SystemExit("Choose a private report directory.")
jar = ROOT / "target/tomoe.jar" if args.operation == "report" else study / "runner.jar"
tok = ROOT / "workfiles/tokenizers/llama31.json"


def cli(*arguments):
    run = subprocess.run(
        ["java", "-jar", str(jar), *map(str, arguments)], capture_output=True, text=True
    )
    if run.returncode:
        raise SystemExit(
            f"Local {arguments[0]} {arguments[1]} failed: {run.stderr.strip()}"
        )
    return run.stdout


def export(db, req, rule, folder):
    cli(
        "editorial",
        "export",
        db,
        "--request",
        req,
        "--references",
        rule,
        "--tokenizer",
        tok,
        "--out",
        folder,
    )


def prepare():
    if jar.exists() or (study / "plan.json").exists():
        raise SystemExit("Choose a fresh study directory.")
    shutil.copyfile(ROOT / "target/tomoe.jar", jar)
    plans = []
    for name, rule in [("same-item", "none"), ("selected", "previous-item")]:
        target = study / name
        export(study / "archive.sqlite", study / "request.json", rule, target)
        plans.append(
            dict(
                case=name,
                db=str(study / "archive.sqlite"),
                bundle=str(target),
                private=True,
            )
        )
    pairs = json.loads((ROOT / "examples/editorial/pairs.json").read_text())
    for i, pair in enumerate(pairs, 1):
        base = study / f"pair-{i:02}"
        pkg = base / "References.scriv"
        db = base / "archive.sqlite"
        owner = str(uuid.uuid4()).upper()
        folder = pkg / "Files/Data" / owner
        folder.mkdir(parents=True)
        root = ET.Element("ScrivenerProject", Version="2.0")
        draft = ET.SubElement(
            ET.SubElement(root, "Binder"),
            "BinderItem",
            UUID=str(uuid.uuid4()).upper(),
            Type="DraftFolder",
        )
        ET.SubElement(draft, "Title").text = "Manuscript"
        item = ET.SubElement(
            ET.SubElement(draft, "Children"), "BinderItem", UUID=owner, Type="Text"
        )
        ET.SubElement(item, "Title").text = "Earlier scenes"
        ET.ElementTree(root).write(pkg / "References.scrivx", encoding="utf-8")
        distractors = [
            "A margin drawing",
            "An undated receipt",
            "A page of sketches",
            "A faded label",
            "A torn program",
            "The Thursday diary",
            "A stationer's list",
            "An unsigned inventory",
            "The old notebook",
            "A crumpled envelope",
            "An illustrated catalog",
            "An index card",
            "A fragment of a song",
            "A loose sheet",
        ]
        paragraphs = [
            pair["prior"],
            *[
                subject + " mentions " + pair["topic"] + " in passing."
                for subject in distractors
            ],
            pair["later"],
        ]
        (folder / "content.txt").write_text("\n".join(paragraphs))
        cli("archive", "init", db, "--universe", "Invented editorial comparison")
        cli("archive", "add", db, "Exercise", pkg)
        with sqlite3.connect(db.as_uri() + "?mode=ro", uri=True) as con:
            (rev,) = con.execute(
                "select revision from current_file where role='primary'"
            ).fetchone()
        for variant in ("problem", "control"):
            path = base / (variant + ".md")
            path.write_text(pair[variant])
            req = base / (variant + ".json")
            cli(
                "continuity",
                "start",
                db,
                "--project",
                "Exercise",
                "--draft",
                path,
                "--out",
                req,
            )
            target = base / variant
            export(db, req, rev, target)
            plans.append(
                dict(
                    case=pair["family"] + "-" + variant,
                    db=str(db),
                    bundle=str(target),
                    private=False,
                )
            )
    (study / "plan.json").write_text(json.dumps(plans, indent=2))


def verify():
    import hashlib

    for k, v in json.loads((study / "protected.json").read_text()).items():
        with Path(k).open("rb") as f:
            if hashlib.file_digest(f, "sha256").hexdigest() != v:
                raise SystemExit("Protected fingerprint mismatch.")


if args.operation == "prepare":
    verify()
    prepare()
    verify()
elif args.operation == "verify":
    verify()
else:
    verify()
    plans = json.loads((study / "plan.json").read_text())
    if args.operation == "run" and not args.local_inference:
        raise SystemExit("Local inference requires explicit opt-in.")
    for plan in plans:
        bundle = Path(plan["bundle"])
        db = Path(plan["db"])
        arms = json.loads((bundle / "manifest.json").read_text())["packets"]
        # No additional runs if the frozen reference selection is empty for this private case.
        alias = (
            plan["case"] == "selected"
            and len(arms) == 1
            and not json.loads((bundle / "manifest.json").read_text())["references"]
        )
        if alias:
            continue
        if args.operation == "run":
            for arm in arms:
                repeats = (
                    2
                    if plan["case"] in ("disclosure-problem", "witness-control")
                    else 1
                )
                for i in range(repeats):
                    out = bundle / ("local-" + arm + ("-repeat" if i else ""))
                    if out.exists():
                        continue
                    cli(
                        "editorial",
                        "local",
                        db,
                        "--bundle",
                        bundle,
                        "--arm",
                        arm,
                        "--local-inference",
                        "--out",
                        out,
                    )
                    r = json.loads((out / "result.json").read_text())
                    print(plan["case"], arm, i + 1, r["parsed"]["status"], flush=True)
                    if r["stats"]["calls"] == 0 and r["completion"] in (
                        "service unavailable",
                        "tag unavailable",
                        "digest drift",
                    ):
                        raise SystemExit(
                            "Local reader unavailable; the remaining requests are ready for offline use."
                        )
        else:
            opts = []
            for arm, flag in [("F", "--full"), ("P", "--compact")]:
                if (bundle / ("local-" + arm)).exists():
                    opts.extend([flag, bundle / ("local-" + arm)])
            cli(
                "editorial",
                "render",
                db,
                "--bundle",
                bundle,
                *opts,
                "--out",
                bundle / args.edition,
            )
            if (bundle / "local-P-repeat").exists():
                cli(
                    "editorial",
                    "render",
                    db,
                    "--bundle",
                    bundle,
                    "--full",
                    bundle / "local-F-repeat",
                    "--compact",
                    bundle / "local-P-repeat",
                    "--out",
                    bundle / (args.edition + "-repeat"),
                )
    if args.operation == "report":
        selected = study / "selected"
        same = study / "same-item"
        opts = [
            "--full",
            selected / "local-F",
            "--single-bundle",
            same,
            "--single",
            same / "local-F",
        ]
        if (selected / "local-P").exists():
            opts.extend(["--compact", selected / "local-P"])
        if (selected / "local-F").exists():
            cli(
                "editorial",
                "render",
                study / "archive.sqlite",
                "--bundle",
                selected,
                *opts,
                "--out",
                study / (args.edition + "-desk"),
            )
    verify()
