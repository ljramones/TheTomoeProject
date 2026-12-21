"""Restore a fingerprinted archive, run the bounded study, and write local reports."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import sqlite3
import subprocess
import tempfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("archive", type=Path)
parser.add_argument(
    "fingerprints",
    type=Path,
    help="Accepted JSON map of protected file paths to SHA-256",
)
parser.add_argument("--local-inference", action="store_true")
args = parser.parse_args()
os.umask(0o077)
manifest = json.loads(args.fingerprints.read_text())


def verify():
    for filename, expected in manifest.items():
        with open(filename, "rb") as src:
            if hashlib.file_digest(src, "sha256").hexdigest() != expected:
                raise SystemExit(
                    "A protected input differs from its accepted fingerprint."
                )


verify()
accepted = {Path(f).resolve(): v for f, v in manifest.items()}
if args.archive.resolve() not in accepted:
    raise SystemExit("The source archive needs an accepted fingerprint.")
dest = Path(tempfile.mkdtemp(prefix="focus-study-", dir="workfiles/reports"))
db = dest / "archive.sqlite"


def run(*items, database=db):
    return json.loads(
        subprocess.check_output(
            ["java", "-jar", "target/tomoe.jar", "focus", str(database), *items],
            text=True,
        )
    )


try:
    # Restore a byte-identical closed snapshot, including its archive UUID and revision IDs.
    with args.archive.open("rb") as src, db.open("xb") as copy:
        shutil.copyfileobj(src, copy)
    with db.open("rb") as copy:
        if (
            hashlib.file_digest(copy, "sha256").hexdigest()
            != accepted[args.archive.resolve()]
        ):
            raise SystemExit("Restored copy differs from the accepted archive.")
    with sqlite3.connect(db.resolve().as_uri() + "?mode=ro", uri=True) as copy:
        if (
            copy.execute("pragma integrity_check").fetchall() != [("ok",)]
            or copy.execute("pragma foreign_key_check").fetchone()
        ):
            raise SystemExit("Archive restore failed integrity verification.")
    # A closed fingerprinted snapshot also precludes pending transactions outside the protected main file.
    for side in ["-wal", "-journal"]:
        path = Path(str(args.archive) + side)
        if path.exists() and path.stat().st_size:
            raise SystemExit("Use a closed, checkpointed snapshot.")
    verify()
    run("init")
    selected = run("select")["eligibleWindows"]
    for split in ["dev", "held", "pilot"]:
        run("run", split, "java")
    if args.local_inference:
        for model in ["inkling", "mistral", "qwen"]:
            for split in ["dev"] if model == "qwen" else ["dev", "held", "pilot"]:
                try:
                    run("run", split, model, "--local-inference")
                except subprocess.CalledProcessError:
                    print(
                        f"{model} could not finish {split}. The report will use completed runs."
                    )
                    break
    run("report", "study", str(dest / "report"))
    literary = dest / "report" / "literary.md"
    if not selected:
        example = Path(subprocess.check_output(
            ["python3", "-B", str(Path(__file__).with_name("ferry-narrative.py"))],
            text=True,
        ).strip())
        run("report", "ferry", str(dest / "ferry"), database=example / "archive.sqlite")
        literary = dest / "ferry" / "literary.md"
        print("No unique eligible Book Two scene. Showing the invented ferry example.")
finally:
    verify()
print(literary)
