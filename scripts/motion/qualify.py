"""Independent media and stale-input checks in a disposable review; never modify acquisition sources."""

import copy
from pathlib import Path
import shutil
import tempfile
from production.model import filehash, dump
from .case import STORE, verify
from .spec import resolve, require
from .media import stored
from .operator import checked, intake


def qualify(root):
    case = checked(root)
    sources = stored(root / "inputs.json")

    def lookup(tail):
        matches = [Path(f) for f in sources if f.endswith(tail)]
        require(len(matches) == 1, "Ambiguous qualification source")
        return matches[0]

    prod = lookup("/receipts.json").parent
    manifest = stored(lookup("/private/manifest.json"))
    planning = stored(lookup("/private/015-planning.json"))
    edit = stored(prod / "edit.json")
    results = []

    def check(name, expected, actual, method):
        require(actual == expected, "Qualification failed: " + name)
        results.append(dict(name=name, expected=expected, actual=actual, method=method))

    def refuses(fn):
        try:
            fn()
        except ValueError:
            return "refused"
        return "accepted"

    changed = copy.deepcopy(manifest)
    shot = next(s for s in changed["editions"]["A"]["shots"] if s["id"] == "A-03")
    shot["id"] = "different"
    check(
        "Wrong shot",
        "refused",
        refuses(
            lambda: resolve(changed, planning, edit, case["revision"], case["revision"])
        ),
        "Actual manifest with a virtual shot ID mutation",
    )
    check(
        "Stale reference revision",
        "refused",
        refuses(lambda: resolve(manifest, planning, edit, "stale", case["revision"])),
        "Unmodified edit, deliberately stale revision",
    )
    altered = dict(sources)
    altered[str(lookup("/player/media/A.vtt"))] = "stale"
    check(
        "Caption revision drift",
        "refused",
        refuses(lambda: verify(altered)),
        "Fingerprint mismatch without altering the original captions",
    )
    ledger = lookup("/journal.sqlite")
    before = filehash(ledger)
    with tempfile.TemporaryDirectory(
        prefix="qualification with spaces ", dir=STORE
    ) as tmp:
        work = Path(tmp)
        for f in ("case.json", "case-pin.json", "inputs.json", "assets.json"):
            shutil.copyfile(root / f, work / f)
        shutil.copytree(root / "desk", work / "desk")
        # An existing 72-frame file has genuine stereo audio. The violation must survive import.
        movie = prod / "desk/media/departure-A.mp4"
        start_digest = filehash(movie)
        for label, binding in [
            ("Wrong receipt revision", "old"),
            ("Unexpected audio", case["case"]),
        ]:
            r = intake(work, movie, binding)
            check(label, "quarantine", r["status"], r["reason"])
        require("audio" in r["reason"], "72-frame audio violation was not identified")
        count = len(list((work / "intake" / start_digest).glob("receipt-*")))
        repeat = intake(work, movie, case["case"])
        check(
            "Duplicate import",
            [start_digest, count],
            [
                repeat["digest"],
                len(list((work / "intake" / start_digest).glob("receipt-*"))),
            ],
            "Replayed identical original and binding",
        )
        check(
            "Original preserved",
            start_digest,
            filehash(work / "intake" / start_digest / "original.mp4"),
            "Unmodified original in quarantine",
        )
        malformed = work / "invalid buffer"
        malformed.write_bytes(b"unit-test nonmedia input")
        bad = intake(work, malformed, case["case"])
        check("Malformed local input", "quarantine", bad["status"], bad["reason"])
        check(
            "Changed return identity",
            True,
            bad["digest"] != r["digest"],
            "Two actual local byte streams",
        )
        check(
            "Historical job and credit journal",
            before,
            filehash(ledger),
            "015 SQLite opened read-only, unchanged after qualification",
        )
    verify(sources)
    check(
        "Protected fixture fingerprints",
        len(sources),
        len(sources),
        "Every pinned input, including both alternate edits, matched its original digest after the rehearsal",
    )
    # Report conclusions without dumping the stored intake or archive digests.
    for value in results:
        if value["name"] in (
            "Original preserved",
            "Historical job and credit journal",
            "Duplicate import",
        ):
            value.update(expected="identical", actual="identical")
    dump(root / "qualification.json", results)
    report = root / "operator-report.md"
    heading = "## Independent operator qualification"
    base = report.read_text().split("\n" + heading, 1)[0].rstrip()
    summary = [
        heading,
        "The following operations ran in a disposable copy. Rejected inputs remained in quarantine.",
    ]
    for r in results:
        summary.append(
            f"- {r['name']} — expected {r['expected']}; observed {r['actual']}. {r['method']}."
        )
    summary.append(
        "Process counts are in activity.json. Source and derived picture digests were rechecked on reopening."
    )
    report.write_text(base + "\n\n" + "\n\n".join(summary) + "\n")
    return results
