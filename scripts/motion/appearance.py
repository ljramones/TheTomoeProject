"""Placement-specific appearance review, independent of the pinned media and ledger."""

from datetime import datetime, timezone
from pathlib import Path

from production.model import dump, identity, read
from profiles import portraits, store
from .spec import require

MARKER = '<p id="appearanceReview" hidden></p>'
DECISIONS = ("consistent", "needs revision")


def dependency(state, attempt, placement):
    row = state["art"][attempt]
    require(
        row["kind"] in ("artwork", "metadata rehearsal")
        and row["status"] != "rejected"
        and portraits.current(state, row),
        "The selected appearance revision needs review",
    )
    if row["kind"] == "artwork":
        require(
            portraits.approved(state, row, "depiction"), "Depiction approval required"
        )
    if row["production"]:
        require(
            placement in row["production"]["placements"], "Different shot placement"
        )
    slot = portraits.approval_slot(row, "depiction")
    rehearsal = portraits.approval_slot(row, "rehearsal")
    brief = state["briefs"].get(store.digest([row["person"], row["selector"]]))
    return identity(
        [
            row["id"],
            row["signature"],
            row["asset"],
            row["brief"],
            row["status"],
            state["approvals"].get(slot),
            state["approvals"].get(rehearsal),
            brief,
            state["people"][row["person"]].get("casting"),
        ]
    )


def edition(path):
    folder = Path(path).resolve(strict=True)
    require(
        folder.name == "invented",
        "The ferry accepts only an invented profile installation",
    )
    return store.open_state(folder)[0]


def history(root):
    path = root / "appearance-reviews.json"
    return read(path) if path.exists() else []


def record(root, case, candidate, journal, attempts, decision):
    require(
        decision in DECISIONS and attempts and len(set(attempts)) == len(attempts),
        "Select distinct appearance revisions and a decision",
    )
    hist = edition(journal)
    state = hist["entries"][-1]["state"]
    placement = case["cut"] + "/" + case["shot"]
    pins = {a: dependency(state, a, placement) for a in attempts}
    entry = dict(
        case=case["case"],
        candidate=candidate,
        placement=placement,
        journal=str(journal.resolve()),
        authority=hist["authority"],
        planningOnly=any(state["art"][a]["kind"] != "artwork" for a in attempts),
        sequence=len(hist["entries"]),
        revisions=pins,
        decision=decision,
        recorded=datetime.now(timezone.utc).isoformat(),
    )
    dump(root / "appearance-reviews.json", [*history(root), entry])


def status(root, case, candidate):
    matches = [
        r
        for r in history(root)
        if (r["case"], r["candidate"]) == (case["case"], candidate)
    ]
    if not matches:
        return None
    r = matches[-1]
    try:
        hist = edition(r["journal"])
        require(
            hist["authority"] == r["authority"]
            and 1 <= r["sequence"] <= len(hist["entries"]),
            "Different profile edition",
        )
        require(
            r["placement"] == case["cut"] + "/" + case["shot"]
            and r["decision"] in DECISIONS,
            "Different placement or decision",
        )
        for entry in hist["entries"][r["sequence"] - 1 :]:
            require(
                all(
                    dependency(entry["state"], a, r["placement"]) == pin
                    for a, pin in r["revisions"].items()
                ),
                "Appearance changed",
            )
    except (ValueError, OSError, KeyError, IndexError, TypeError):
        return "Appearance review is stale. Review the current revision for this shot."
    label = "Appearance planning review" if r["planningOnly"] else "Appearance review"
    return label + " for this shot: " + r["decision"] + "."


def display(root, case, candidate):
    message = status(root, case, candidate)
    if message:
        # publish() has just restored the trusted desk template. Only fixed status text enters it.
        page = root / "desk/index.html"
        text = page.read_text()
        require(text.count(MARKER) == 1, "Appearance review slot unavailable")
        update = page.with_suffix(".tmp")
        update.write_text(
            text.replace(MARKER, '<p id="appearanceReview">' + message + "</p>")
        )
        update.replace(page)
    return message
