#!/usr/bin/env python3
"""Private operator entry point. Run with python3 -IB."""

import argparse
import os
from pathlib import Path
import subprocess
import sys

scripts = Path(__file__).resolve().parent
sys.path.insert(0, str(scripts / "reader"))
import edition  # noqa: E402
import route  # noqa: E402
from selection import ReaderError  # noqa: E402


def packet(root):
    proposal = edition.proposal(root)
    if proposal["result"]["status"] != "verified":
        stamp = edition.load(root / "real/selection.json")
        edition.need(
            stamp
            == dict(edition=proposal["edition"], proposal=edition.digest(proposal)),
            "Select the archive wording first",
        )
    label = input("Chapter ordinal (1 or 2): ")
    number = input("Local paragraph number: ")
    edition.need(label in ("1", "2") and number.isdecimal(), "Invalid locator")
    parts = proposal["result"]["selections"][int(label) - 1]["parts"]
    edition.need(1 <= int(number) <= len(parts), "Invalid paragraph")
    path = root / "local-packet.txt"
    path.write_text(
        f"{proposal['edition']}-{label} ¶{int(number)}\n"
        + parts[int(number) - 1]["text"]
        + "\n"
    )
    print(
        "Local citation packet written under the private reader directory. Review it before sharing."
    )


def main():
    os.umask(0o077)
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest="action", required=True)
    sub.add_parser("prepare").add_argument(
        "--originals", nargs=2, metavar=("FIRST", "SECOND")
    )
    for name in (
        "select",
        "approve",
        "packet",
        "bind",
        "setup",
        "stop",
        "disable",
        "ready",
    ):
        sub.add_parser(name)
    for name in ("verify", "start"):
        sub.add_parser(name).add_argument("mode", choices=("synthetic", "real"))
    args = p.parse_args()
    common = subprocess.check_output(
        [
            "git",
            "-C",
            str(scripts),
            "rev-parse",
            "--path-format=absolute",
            "--git-common-dir",
        ],
        text=True,
    ).strip()
    root = Path(common).parent / "workfiles/reader-010d"
    edition.need(
        root.is_dir() and not root.is_symlink() and root.stat().st_mode & 0o077 == 0,
        "Use the private reader directory",
    )
    if args.action == "prepare":
        with route.state_lock(root):
            edition.prepare(root, args.originals)
    elif args.action in ("select", "approve"):
        with route.state_lock(root):
            edition.decision(root, args.action)
    elif args.action == "packet":
        packet(root)
    elif args.action in ("disable", "stop"):
        route.stop(root, args.action == "disable")
    elif args.action in ("start", "verify"):
        getattr(route, args.action)(root, args.mode)
    else:
        getattr(route, args.action)(root)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, subprocess.SubprocessError, EOFError) as e:
        # Never echo filenames, JSON or subprocess arguments from implicit exceptions.
        print(
            str(e)
            if isinstance(e, ReaderError)
            else "Reader unavailable. Check the private input, binding, approval and active edition.",
            file=sys.stderr,
        )
        sys.exit(2)
    except KeyboardInterrupt:
        print("Stopped.")
