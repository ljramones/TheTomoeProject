"""Verify protected inputs and assess the accepted 008A locations using only local Java."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import sqlite3
import subprocess
import tempfile

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("archive", type=Path)
p.add_argument("fingerprints", type=Path)
p.add_argument("previous", type=Path, help="008A trial directory containing archive.sqlite")
args = p.parse_args()
os.umask(0o077)


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def source_files(roots):
    return sorted(f for root in roots for f in root.rglob("*") if f.is_file())


def verify(expected):
    if any(not f.is_file() or digest(f) != value for f, value in expected.items()):
        raise SystemExit("Protected file fingerprint mismatch.")


def ro(path):
    return sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True)


accepted = {Path(k).resolve(): v for k, v in json.loads(args.fingerprints.read_text()).items()}
if args.archive.resolve() not in accepted:
    raise SystemExit("An accepted archive fingerprint is required.")
verify(accepted)
with ro(args.archive) as db:
    roots = [Path(r[0]) for r in db.execute("select root from project")]
if not all(r.is_dir() for r in roots):
    raise SystemExit("A registered source root is unavailable for fingerprint verification.")
roots.append(args.previous)
protected = {f: digest(f) for f in source_files(roots)}
out = Path(tempfile.mkdtemp(prefix="continuity-pilot-", dir="workfiles/reports")).resolve()
restored = out / "archive.sqlite"
try:
    if any(f.exists() and f.stat().st_size for f in
           (Path(str(args.archive) + suffix) for suffix in ("-wal", "-journal"))):
        raise SystemExit("The archive needs a closed checkpointed snapshot.")
    shutil.copyfile(args.archive, restored)
    before = digest(restored)
    if before != accepted[args.archive.resolve()]:
        raise SystemExit("The restored archive differs from the accepted fingerprint.")
    with ro(restored) as db:
        if db.execute("pragma integrity_check").fetchone() != ("ok",) or db.execute("pragma foreign_key_check").fetchone():
            raise SystemExit("Failed restore verification.")
    subprocess.run(["java", "-jar", "target/tomoe.jar", "continuity", "pilot", str(restored),
                    "--previous", str(args.previous / "archive.sqlite"), "--out", str(out / "editorial")], check=True)
    if digest(restored) != before:
        raise SystemExit("The read-only restore changed.")
finally:
    verify(accepted)
    verify(protected)
    if set(source_files(roots)) != set(protected):
        raise SystemExit("The protected source or prior pilot file list changed.")
(out / "preservation.json").write_text(json.dumps({"acceptedFingerprints": len(accepted),
        "sourceAndPreviousFiles": len(protected), "restoreMatched": True}))
print(out / "editorial" / "reading" / "index.html")
