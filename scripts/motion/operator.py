"""Local-only case publication, receipt quarantine, and operator report."""

import json
import subprocess
import shutil
import tempfile
from pathlib import Path
from production.model import filehash, identity, dump
from .case import ASSETS, STORE, build, verify, engine_id
from .spec import COUNT, VERSION, require
from .media import stored, inspect, frames, save_frame


def checked(root):
    root = root.resolve(strict=True)
    require(root.parent == STORE.resolve(), "Select a local qualification workspace")
    verify(stored(root / "inputs.json"))
    for name, value in stored(root / "assets.json").items():
        require(
            filehash(root / name) == value,
            "Review media changed; previous decisions are stale",
        )
    data = stored(root / "case.json")
    require(
        data.get("engine") == engine_id(),
        "Qualification methods changed; previous review is stale",
    )
    require(
        filehash(root / "case.json") == stored(root / "case-pin.json"),
        "Stale test revision",
    )
    return data


def publish(root, data, candidate=None):
    data = dict(
        data,
        candidate=candidate,
        reviewKey=identity(
            [data["case"], None if candidate is None else candidate["digest"]]
        ),
    )
    desk = root / "desk"
    for f in ASSETS.iterdir():
        if f.is_file():
            shutil.copyfile(f, desk / f.name)
    stage = desk / ".data.tmp"
    stage.write_text(
        "window.motionCase="
        + json.dumps(data, ensure_ascii=True, allow_nan=False)
        + ";\n"
    )
    stage.replace(desk / "data.js")
    dump(root / "selected.json", candidate)


def paper(root, d):
    lines = [
        "# Ferry motion qualification · private operator report",
        f"Reference edition {d['edition']}; review {d['case']}.",
        "## Three-second proposal",
        "Cut A / A-03 • 24 fps • [708,780), crossing [228,300). Twelve contextual frames on either side. First readable fold at 719, checkpoint 768, last picture 779. Frame 780 belongs to the continuing original shot.",
        f"Camera: {d['framing']}. {d['interpolation']}. The full shot enters with ‘{d['entry']}’ and exits with ‘{d['exit']}’. The test is an interior excerpt: the full shot’s final pose is not promised at 779.",
        "## Measurements",
    ]
    for t in d["technical"]:
        a = t["actual"]
        lines += [
            f"### {t['name']} — {a['outcome']}",
            f"Expected: {t['expected']}. Method: {t['method']}. Tolerance: {t['tolerance']}. Measured: {json.dumps(a['value'], ensure_ascii=False)}. {a['reason']}. Evidence: {t['evidence']}.",
        ]
    lines += [
        "## Failure rehearsal",
        "All virtual fault records exercise the decision rule only. The frame numbers here are clip-local.",
    ]
    for c in d["faults"]:
        lines.append(
            f"- {c['name']}. Expected {c['expected']}; actual {c['actual']['outcome']}. {c['method']}. {json.dumps(c['actual']['value'])}. {c['actual']['reason']}."
        )
    lines += ["## Previous simulated jobs"]
    for t in d["history"]:
        lines.append(
            f"- {t['take']}: {t['frames']} frames, {t['decision']}, edit fault ranges {t['editRanges']}, {t['priorCharge']} prior simulated credits and zero refund."
        )
    lines += [
        "## Review sheet • blocked for transmission",
        "One proposed three-second silent Anime Studio draft, Hand-Drawn Anime Film, no palette override, continuous shore-side tracking, 16:9, 24 drawings/s, proposed 480p. Keep the hood closed as the ferry moves and the red cloth opens; retain the deck, wind and camera direction through the final displayed pose. Inspect silhouettes, edge turns, shadows and both joins. No identity, new dialogue or additional disclosure.",
        "Opening locator: A / edit 708 / source 228. Closing locator: A / edit 779 / source 299. The opening precedes the first readable fold; the closing lies inside the same shot. Inspect whether both poses leave enough motion across the joins. The one-second silent A-03 still grant gives neither endpoint external processing permission.",
        "Opening plus optional closing only. Exact first/last-frame semantics and possible redraw remain unknown. A reference stack would be a different experiment. At 480p a two-pixel native exposure cannot be certified. A 1080p study would need its own scope and estimate.",
        "Exact three-second, two-image price: unknown. Permission to transmit: absent. Permission to generate, including at zero cost: absent. Committed: 0. Spent: 0. Previously quoted durations and simulated grants supply no authority.",
        "Future gates: Larry reviews every outgoing image and the direction for the specified destination; confirms intended personal account and workspace; separately authorizes a reference-bearing quote, creation and a ceiling. No automatic paid fallback, retries, batch or finalization.",
        "A further take could be considered if the fold is readable and the camera is workable but returned motion misses a reviewed pose. Revise the board first if the original boundary pose or staging obscures the clue. Stop for any face exposure, unresolved joins, missing review, rights or price. Larry retains the final choice.",
    ]
    (root / "operator-report.md").write_text("\n\n".join(lines) + "\n")
    (root / "desk" / "review-sheet.txt").write_text(
        "\n\n".join(lines[lines.index("## Review sheet • blocked for transmission") :])
        + "\n"
    )


def prepare(edition):
    STORE.mkdir(parents=True, exist_ok=True)
    root = Path(tempfile.mkdtemp(prefix="Ferry review ", dir=STORE))
    try:
        case = build(root, edition)
        dump(root / "case-pin.json", filehash(root / "case.json"))
        paper(root, case)
        publish(root, case)
    except (ValueError, KeyError, OSError, subprocess.SubprocessError) as e:
        from .rehearsal import exercise

        dump(
            root / "blocked.json",
            dict(version=VERSION, outcome="unknown", reason=str(e), virtual=exercise()),
        )
        raise ValueError(
            f"Reference readiness blocked. See {root / 'blocked.json'}"
        ) from e
    link = root.parent / (".current-" + root.name)
    link.symlink_to(root.name)
    link.replace(STORE / "current")
    return root


def intake(root, path, binding):
    data = checked(root)
    require(
        path.is_file()
        and not path.is_symlink()
        and 0 < path.stat().st_size <= 256 * 1024 * 1024,
        "Select one bounded local movie",
    )
    h = filehash(path)
    base = root / "intake"
    base.mkdir(exist_ok=True)
    dest = base / h
    if not dest.exists():
        with tempfile.TemporaryDirectory(dir=base) as tmp:
            stage = Path(tmp) / "take"
            stage.mkdir()
            shutil.copyfile(path, stage / "original.mp4")
            require(filehash(stage / "original.mp4") == h, "Input changed during copy")
            try:
                stage.rename(dest)
            except OSError:
                if not dest.exists():
                    raise
    original = dest / "original.mp4"
    require(filehash(original) == h, "Quarantined original changed")
    rec = dest / ("receipt-" + identity([binding, data["case"]]) + ".json")
    if rec.exists():
        prior = stored(rec)
        if prior["status"] == "pending":
            use_candidate(root, data, prior)
        return prior
    try:
        require(binding == data["case"], "Stale reference revision")
        _, pts, test = inspect(original, COUNT, True)
        require(test["outcome"] == "pass", test["reason"] + "; " + str(test["value"]))
        w, hgt = test["value"]["dimensions"]
        pictures = {}
        target = root / "desk" / ("take-" + h)
        with tempfile.TemporaryDirectory(dir=root) as tmp:
            stage = Path(tmp) / "frames"
            stage.mkdir()
            for n, rgb in frames(original, 0, COUNT, w, hgt):
                image = stage / f"{n}.png"
                save_frame(image, rgb, w, hgt)
                pictures[image.name] = filehash(image)
            if not target.exists():
                stage.rename(target)
        repeats = [
            n
            for n in range(1, COUNT)
            if pictures[f"{n}.png"] == pictures[f"{n - 1}.png"]
        ]
        record = dict(
            status="pending",
            digest=h,
            case=binding,
            proof=test,
            pictures=pictures,
            pts=pts,
            directory=target.name,
            repeatPictures=repeats,
            review="Inspect holds, overlays, watermarks, intermediate motion and both joins.",
        )
    except (
        OSError,
        ValueError,
        KeyError,
        TypeError,
        TimeoutError,
        subprocess.SubprocessError,
    ) as e:
        record = dict(status="quarantine", digest=h, case=binding, reason=str(e))
    dump(rec, record)
    if record["status"] == "pending":
        use_candidate(root, data, record)
    return record


def use_candidate(root, data, record):
    import re

    require(
        re.fullmatch(r"[0-9a-f]{64}", record["digest"])
        and record["directory"] == "take-" + record["digest"]
        and set(record["pictures"]) == {f"{i}.png" for i in range(COUNT)},
        "Invalid candidate frame manifest",
    )
    require(
        data["case"] == record["case"] and record["status"] == "pending",
        "Stale or invalid return",
    )
    require(
        filehash(root / "intake" / record["digest"] / "original.mp4")
        == record["digest"],
        "Received media changed",
    )
    folder = root / "desk" / record["directory"]
    require(
        len(record["pictures"]) == 72
        and all(filehash(folder / k) == v for k, v in record["pictures"].items()),
        "Candidate frame views changed",
    )
    publish(root, data, record)
