"""Replay the two-volume correction and portrait-branch example in a separate invented journal."""

from pathlib import Path
import tempfile
from . import store
from design.book import save, read, need


def installed():
    base = store.root("invented").parent / "rehearsals"
    name = read(base / "current.json")
    need(
        isinstance(name, str) and name.startswith("run-") and Path(name).name == name,
        "Unavailable rehearsal",
    )
    return base / name / "invented"


def build(base):
    base.mkdir(parents=True, exist_ok=True, mode=0o700)
    dest = Path(tempfile.mkdtemp(prefix="run-", dir=base))
    folder = dest / "invented"
    store.initialize(folder)

    def change(action, reason, **options):
        hist = store.open_state(folder)[0]
        req = dict(
            person="mira",
            selector={},
            sequence=len(hist["entries"]),
            action=action,
            reason=reason,
        )
        return store.change(folder, dict(req, **options))

    change("ingest", "First invented volume", source="quays")
    s = store.open_state(folder)[0]["entries"][-1]["state"]
    eye = next(c["id"] for c in s["claims"].values() if c["feature"] == "eyes")
    change("accept", "Keep the witness account as testimony", id=eye)
    change(
        "author fact",
        "Invented private correction; retain the printed account",
        feature="eyes",
        value="amber",
        persistence="enduring",
    )
    change("mark reviewed", "Close the first-volume review")
    change("ingest", "Add the second authorized invented volume", source="market-days")
    change("lock features", "Hold the eye treatment across variants", values=["eyes"])
    q = dict(selector={"moment": "lamp"})
    change(
        "attempt", "Plan the early portrait", brief="Soft side light at the lamp.", **q
    )
    change(
        "attempt",
        "Explore a narrower contour",
        parent="attempt-1",
        feedback="Keep the eyes and expression. Make the jaw narrower.",
        **q,
    )
    change("reject art", "Decline this rehearsal branch", revision="attempt-2")
    change(
        "attempt",
        "Return to the first composition",
        parent="attempt-1",
        feedback="Keep the eyes.",
        **q,
    )
    change(
        "rehearse acceptance",
        "Record a metadata rehearsal without artwork or reference authority",
        revision="attempt-3",
    )
    change(
        "promote", "Retain the supporting identity for a later appearance", person="kit"
    )
    save(base / "current.json", dest.name)
    return folder
