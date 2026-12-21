#!/usr/bin/env python3
"""Restore a closed, fingerprinted SQLite snapshot for a new local trial."""

import argparse
import hashlib
import os
from pathlib import Path
import shutil
import sqlite3
import tempfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("snapshot", type=Path)
parser.add_argument(
    "fingerprint", type=Path, help="file containing the accepted SHA-256 hex digest"
)
args = parser.parse_args()
os.umask(0o077)
root = Path("workfiles/reports")
root.mkdir(parents=True, exist_ok=True)
expected = args.fingerprint.read_text().strip()


def fingerprint(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def verify_closed():
    for suffix in ("-wal", "-journal"):
        sidecar = Path(str(args.snapshot) + suffix)
        if sidecar.exists() and sidecar.stat().st_size:
            raise SystemExit(
                "Use a closed, verified snapshot without pending transactions."
            )
    if fingerprint(args.snapshot) != expected:
        raise SystemExit("Snapshot differs from accepted fingerprint.")


verify_closed()
trial = Path(tempfile.mkdtemp(prefix="lore-pilot-", dir=root))
copy = trial / "archive.sqlite"
with args.snapshot.open("rb") as source, copy.open("xb") as destination:
    shutil.copyfileobj(source, destination)
verify_closed()
if fingerprint(copy) != expected:
    raise SystemExit("Copy verification failed.")
with sqlite3.connect(copy.resolve().as_uri() + "?mode=ro", uri=True) as db:
    if (
        db.execute("PRAGMA integrity_check").fetchall() != [("ok",)]
        or db.execute("PRAGMA foreign_key_check").fetchone()
    ):
        raise SystemExit("Restored database failed integrity checks.")
print(trial)
