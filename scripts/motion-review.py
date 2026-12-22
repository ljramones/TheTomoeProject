"""Open or prepare the private, offline three-second ferry review."""

import argparse
import fcntl
import importlib.util
import os
from pathlib import Path
import shutil
import subprocess
import sys

if not all(importlib.util.find_spec(k) for k in ("PIL", "numpy")):
    for binary in ("python3.14", "python3.13", "python3.12", "python3.11"):
        exe = shutil.which(binary)
        if (
            exe
            and subprocess.run(
                [exe, "-B", "-c", "import numpy,PIL"], capture_output=True
            ).returncode
            == 0
        ):
            os.execv(exe, [exe, "-B", __file__, *sys.argv[1:]])
    raise SystemExit("Use an installed Python with Pillow and NumPy.")
from motion import appearance
from motion.case import STORE, DEFAULT
from motion.operator import prepare, checked, publish, intake, use_candidate
from motion.media import stored
from motion.activity import monitor
from production.model import dump


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "action",
        choices=(
            "prepare",
            "open",
            "verify",
            "import",
            "restore",
            "id",
            "qualify",
            "review-profile",
            "test",
        ),
    )
    parser.add_argument("--edition", type=Path, default=DEFAULT)
    parser.add_argument("--workspace", type=Path, default=STORE / "current")
    parser.add_argument("--journal", type=Path, help="Invented profile directory")
    parser.add_argument(
        "--attempt", action="append", help="Appearance revision used in this shot"
    )
    parser.add_argument("--decision", choices=("consistent", "needs revision"))
    parser.add_argument("--media", type=Path)
    parser.add_argument("--case-id")
    args = parser.parse_args()
    if args.action == "test":
        import unittest

        suite = unittest.defaultTestLoader.loadTestsFromName("motion.regressions")
        return int(not unittest.TextTestRunner().run(suite).wasSuccessful())
    launches = monitor(args.action == "open")
    if args.action == "prepare":
        root = prepare(args.edition)
        dump(
            root / "activity.json",
            dict(
                children=dict(launches),
                providerLaunches=0,
                network="denied",
                outputs="decoded existing pictures and samples only",
            ),
        )
    else:
        root = args.workspace.resolve(strict=True)
        if root.parent != STORE.resolve() or not (root / "case-pin.json").is_file():
            raise ValueError("Select a prepared qualification workspace")
        with (root / ".operator.lock").open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            data = checked(root)
            if args.action == "qualify":
                from motion.qualify import qualify

                completed = qualify(root)
                print(
                    f"{len(completed)} independent checks passed. See {root / 'qualification.json'}"
                )
                return 0
            if args.action == "id":
                print(data["case"])
                return 0
            if args.action == "import":
                if args.media is None or not args.case_id:
                    parser.error("Select --media and the current --case-id")
                record = intake(root, args.media, args.case_id)
                if record["status"] == "pending":
                    appearance.display(root, data, record["digest"])
                print(record["status"])
                return int(record["status"] == "quarantine")
            selected = (
                None if args.action == "restore" else stored(root / "selected.json")
            )
            if selected:
                use_candidate(root, data, selected)
            else:
                publish(root, data)
            candidate = selected["digest"] if selected else None
            try:
                if args.action == "review-profile":
                    if not args.journal or not args.attempt or not args.decision:
                        parser.error("Supply --journal, --attempt and --decision")
                    appearance.record(
                        root, data, candidate, args.journal, args.attempt, args.decision
                    )
            finally:
                note = appearance.display(root, data, candidate)
            if note:
                print(note)
    page = root / "desk/index.html"
    if args.action == "open":
        subprocess.run(["open", str(page)], check=True)
    print(page)
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as e:
        raise SystemExit(str(e))
