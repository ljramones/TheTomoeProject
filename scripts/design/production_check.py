"""Replay a single design change on an independent, disposable copy of the invented desk."""

from pathlib import Path
import shutil
import sqlite3
import tempfile
from .handoff import inspect
from production.operations import change_swatch
from production.model import need, read
from production.workspace import board_root, STORE


def events(folder):
    with sqlite3.connect(
        (folder / "journal.sqlite").resolve().as_uri() + "?mode=ro", uri=True
    ) as db:
        return db.execute("select seq,id,kind,body from events order by seq").fetchall()


def qualify():
    source = (STORE / "current").resolve(strict=True)
    board = board_root(source)
    with tempfile.TemporaryDirectory(dir=STORE, prefix="design revision trial ") as tmp:
        root = Path(tmp)
        shutil.copytree(
            source,
            root,
            dirs_exist_ok=True,
            ignore=shutil.ignore_patterns(
                "operator.json",
                "private-mapping.json",
                "cli-double",
                "proxy-frames",
                "qa *",
            ),
        )
        prior = inspect(root, board)
        need(
            len(prior["uses"]) == 45
            and prior["setups"] == 17
            and len(prior["requirements"]) == 10
            and str(prior["existingArtCredits"]) == "0"
            and all(p["eligible"] for p in prior["packages"]),
            "Prepared ferry baseline differs",
        )
        journal = events(root)
        assets = read(root / "assets.json")
        change_swatch(root)
        after = inspect(root, board)
        stale = {p["template"] for p in after["packages"] if not p["eligible"]}
        still_valid = {p["template"] for p in after["packages"] if p["eligible"]}
        need(
            "boundaries" in stale
            and "text" in still_valid
            and set(after["staleDesigns"]) == {"ferry/opening", "ferry/closing"}
            and sum(u["status"] == "stale" for u in after["uses"]) == 3,
            "Dependency isolation differs",
        )
        need(
            [k for k, v in read(root / "assets.json").items() if assets.get(k) != v]
            == ["prop"],
            "An unrelated design changed",
        )
        updated = events(root)
        need(
            updated[:-1] == journal and updated[-1][2] == "dependency-review",
            "Change altered previously posted events or added charges",
        )
        try:
            inspect(root, board, prior["manifest"])
        except ValueError:
            pass
        else:
            raise ValueError("Superseded manifest passed")
        return dict(
            placements=45,
            setups=17,
            unfilledSetups=10,
            existingArtCredits=0,
            stalePackages=len(stale),
            unaffectedPackages=len(still_valid),
            preservedEvents=len(journal),
            newCharges=0,
        )
