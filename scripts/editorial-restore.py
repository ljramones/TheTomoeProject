"""Verify the 009 restore and reproduce its actual baseline without opening the live archive or blind review."""

from pathlib import Path
import hashlib
import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile

os.umask(0o077)
prior = Path(sys.argv[1]).resolve()
accepted = {
    str(Path(k).resolve()): v
    for k, v in json.loads(Path(sys.argv[2]).read_text()).items()
}
source = prior / "archive.sqlite"


def digest(file):
    with file.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def protected():
    return {str(p): digest(p) for p in prior.rglob("*") if p.is_file()}


before = protected()
if digest(source) != accepted[str(Path("workfiles/archives/tomoe.sqlite").resolve())]:
    raise SystemExit("The independent 009 restore differs from the accepted archive.")
out = Path(
    tempfile.mkdtemp(dir="workfiles/reports", prefix="editorial-study-")
).resolve()
db = out / "archive.sqlite"
shutil.copyfile(source, db)
if digest(db) != digest(source):
    raise SystemExit("Restore fingerprint mismatch.")
with sqlite3.connect(db.as_uri() + "?mode=ro", uri=True) as conn:
    if (
        conn.execute("pragma integrity_check").fetchone() != ("ok",)
        or conn.execute("pragma foreign_key_check").fetchone() is not None
    ):
        raise SystemExit("Restore integrity check failed.")
request = out / "request.json"
shutil.copyfile(prior / "editorial/reading-request.json", request)
subprocess.run(
    [
        "java",
        "-jar",
        "target/tomoe.jar",
        "continuity",
        "check",
        str(db),
        "--request",
        str(request),
        "--out",
        str(out / "baseline"),
    ],
    stdout=subprocess.DEVNULL,
    check=True,
)
if (out / "baseline/review.json").read_bytes() != (
    prior / "editorial/reading/review.json"
).read_bytes():
    raise SystemExit("The reproduced Java baseline differs from 009.")
if protected() != before:
    raise SystemExit("A protected input changed.")
(out / "protected.json").write_text(json.dumps(before | {str(db): digest(db)}))
print(out)
