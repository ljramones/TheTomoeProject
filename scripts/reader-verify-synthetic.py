#!/usr/bin/env python3
"""Verify hosted boundary citations against the sole active synthetic Book Two reader."""
import os
from pathlib import Path
import subprocess
import sys

scripts = Path(__file__).resolve().parent
sys.path.insert(0, str(scripts / "reader"))
import route
from selection import ReaderError, need


def verify_active(work):
    roots = {"supported": work / "reader-010d", "diagnostic": work / "reader-010db-trial"}
    for root in roots.values():
        if root.exists() or root.is_symlink():
            need(root.is_dir() and root == root.resolve() and root.stat().st_mode & 0o077 == 0,
                 "Expected a private reader installation")
        need(not (root / "real/lease.json").exists(), "A real reader lease is present")
    active = [(name, root) for name, root in roots.items() if (root / "synthetic/lease.json").is_file()]
    need(len(active) == 1, "Expected exactly one active synthetic installation")
    name, root = active[0]
    print(f"Checking the {name} synthetic edition. Enter the two citations returned by hosted passage calls.",
          flush=True)
    route.verify(root, "synthetic")
    print(f"Recorded the {name} synthetic receipt.")
    if name == "diagnostic":
        print("Real activation requires a separate hosted boundary check on the supported synthetic installation.")


if __name__ == "__main__":
    os.umask(0o077)
    try:
        need(len(sys.argv) == 1, "Usage: python3 -IB scripts/reader-verify-synthetic.py")
        common = subprocess.check_output(["git", "-C", scripts, "rev-parse", "--path-format=absolute",
                                          "--git-common-dir"], text=True).strip()
        verify_active(Path(common).parent / "workfiles")
    except ReaderError as exc:
        sys.exit(str(exc))
    except (OSError, ValueError, KeyError, subprocess.SubprocessError, EOFError):
        sys.exit("Verification incomplete. Check the active reader, its local health and the hosted citations.")
    except KeyboardInterrupt:
        sys.exit("Verification cancelled.")
