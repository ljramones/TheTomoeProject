"""Prepare and operate a zero-expenditure rehearsal with fresh invented sources."""

import argparse
import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

if not all(importlib.util.find_spec(k) for k in ("PIL", "numpy")):
    for name in ("python3.14", "python3.13", "python3.12", "python3.11"):
        p = shutil.which(name)
        if (
            p
            and subprocess.run(
                [p, "-c", "import PIL,numpy"], capture_output=True
            ).returncode
            == 0
        ):
            os.execv(p, [p, "-B", __file__, *sys.argv[1:]])
    raise SystemExit("An installed Python with NumPy and Pillow is required.")
from production.workspace import ROOT, STORE, prepare, summary
from production.model import read, need, dump, mappings
from production.art import checked_package
from production.rates import art_cases, fictional_rates
from production.operations import (
    change_swatch,
    manual_exchange,
    manual_media,
    manual_settlement,
    manual_intent,
    custom_package,
)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument(
        "action",
        nargs="?",
        default="prepare",
        choices=[
            "test",
            "qualify",
            "prepare",
            "open",
            "serve",
            "rates",
            "audit",
            "export",
            "package",
            "import-quote",
            "import-media",
            "receipt",
            "manual-intent",
            "private-mapping",
            "change-swatch",
            "account-event",
            "reconcile",
        ],
    )
    p.add_argument("--board", type=Path)
    p.add_argument("--workspace", type=Path, default=STORE / "current")
    p.add_argument("--operator-snapshot", type=Path)
    p.add_argument("--open", action="store_true")
    p.add_argument("--port", type=int, default=0)
    p.add_argument("--input", type=Path)
    p.add_argument("--media", type=Path)
    p.add_argument("--style-local")
    p.add_argument("--template", default="manual")
    p.add_argument("--approve-simulated-wording", action="store_true")
    p.add_argument("--job")
    p.add_argument("--price")
    p.add_argument("--ceiling", default="0")
    p.add_argument("--period-ceiling", default="0")
    a = p.parse_args()
    os.umask(0o077)
    if a.action == "test":
        import unittest

        suite = unittest.defaultTestLoader.loadTestsFromName("production.regressions")
        raise SystemExit(
            0 if unittest.TextTestRunner(verbosity=1).run(suite).wasSuccessful() else 1
        )
    if a.action == "prepare":
        b = a.board
        if b is None:
            result = subprocess.run(
                [sys.executable, "-B", ROOT / "scripts/storyboard-demo.py"],
                capture_output=True,
                text=True,
                check=True,
            )
            b = Path(result.stdout.strip().splitlines()[-1]).resolve().parents[1]
        root = prepare(b, a.operator_snapshot)
    else:
        root = a.workspace.resolve(strict=True)
        need(
            root.is_relative_to(STORE.resolve()) and (root / "hero.json").is_file(),
            "Select an invented 015 workspace",
        )
    if a.action in ("serve", "open") or a.open:
        from production.server import serve

        serve(root, a.port, a.open or a.action == "open")
        return
    if a.action == "qualify":
        from production.operator_qa import qualify

        qualify(root)
        return
    if a.action == "rates":
        print(
            json.dumps(
                art_cases(
                    read(root / "operator.json")["rates"]
                    if (root / "operator.json").exists()
                    else fictional_rates()
                ),
                indent=2,
            )
        )
    if a.action == "audit":
        from production.verify import audit

        print(json.dumps(audit(root), indent=2))
    if a.action == "package":
        checked_package(root, a.template)
        if a.input or a.style_local:
            text = (
                a.input.read_text()
                if a.input
                else (
                    root
                    / read(root / "packages.json")[a.template]["path"]
                    / "prompt.txt"
                ).read_text()
            )
            print(
                root
                / custom_package(
                    root, a.template, text, a.approve_simulated_wording, a.style_local
                )
            )
        else:
            print(root / read(root / "packages.json")[a.template]["path"])
    if a.action == "import-quote":
        d = read(a.input)
        print(manual_exchange(root, d["request"], d["observation"]))
    if a.action == "import-media":
        print(manual_media(root, a.media, read(a.input))["status"])
    if a.action == "receipt":
        manual_settlement(root, read(a.input))
    if a.action == "manual-intent":
        manual_intent(root, a.job, a.price, a.ceiling, a.period_ceiling)
    if a.action == "private-mapping":
        d = read(a.input)
        result = mappings(d["mapping"], d["catalogue"])
        dump(
            root / "private-mapping.json",
            dict(catalogue=d["catalogue"], mapping=d["mapping"]),
        )
        print("Private correspondence saved locally.")
    if a.action == "change-swatch":
        change_swatch(root)
    if a.action in ("account-event", "reconcile"):
        from production.operations import account_event

        account_event(root, read(a.input), a.action)
    if a.action == "export":
        summary(root)
        print(root / "desk/journal.csv")
    print(root / "desk/index.html")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError) as e:
        raise SystemExit(str(e))
