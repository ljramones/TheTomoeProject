"""Prepare, rebuild or reopen a private offline screenplay edition. Uses the packaged Java services."""

import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import shutil
import subprocess
import sys
import tempfile
import uuid
from screenplay import fixture, views
from screenplay.model import (
    block_review,
    check,
    digest,
    parse,
    restricted,
    schedule,
    stamp,
)

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / "target/tomoe.jar"


def read(p):
    return json.loads(p.read_text(encoding="utf-8"))


def save(p, value):
    p.write_text(
        json.dumps(value, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )


def java(*args, data=None):
    result = subprocess.run(
        ["java", "-jar", JAR, *args],
        input=json.dumps(data) if data else None,
        capture_output=True,
        text=True,
        timeout=90,
    )
    check(result.returncode == 0, result.stderr.strip() or "Java service failed")
    return result.stdout.strip()


def assess(visual, op, cfg, **extra):
    return json.loads(
        java(
            "screenplay",
            op,
            visual,
            data=dict(version=1, telling=cfg["telling"], thread=cfg["thread"], **extra),
        )
    )


def grant(row, cfg, card, index):
    # Fictional author approvals. Only called when creating a NEW invented edition.
    public = dict(
        heading=row["heading"],
        placement="Midnight crossing",
        event="Across the river at midnight",
        visibleSubjects=["Observer on the landing", "Hooded passenger"],
        continuity=["Keep the face obscured."],
        questions=["Where should the last plank meet the water?"],
        timing="Estimated seconds; action and sound in sequence.",
    )
    refs = {d["appearance"]: d["designRevision"] for d in card["designs"]}
    g = dict(
        context=public,
        episode="1",
        placement=row["id"],
        references=list(refs.values()),
        blocks={},
        contextApproval=digest(["A", "1", index, row["id"], row["heading"], public]),
    )
    for block, span in zip(row["blocks"], row["blockSpans"]):
        if block["id"] not in ("rope", "oar", "red", "hood", "breath", "lastA"):
            continue
        requires = {
            "red": [refs["Madder red wool"]],
            "hood": [refs["Hooded silhouette"]],
        }.get(block["id"], [])
        approved = stamp(row, "A", "1", index, cfg, block, span, public)
        g["blocks"][block["id"]] = dict(
            approval=digest([approved, requires]), requires=requires
        )
    return {"A": g}


def build(root, selected=None, restore=None):
    with (root / ".screenplay.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        return edition(root, selected, restore)


def edition(root, selected, restore):
    if restore:
        check(re.fullmatch("[0-9a-f]{20}", restore), "Invalid edition ID")
        draft = root / "editions" / restore
    else:
        draft = root
    cfg = read(draft / "plan.json")
    check(cfg["version"] == 1, "Unsupported plan version")
    source = (draft / "draft.screenplay").read_text()
    title, scenes, cuts = parse(source)
    if selected is None:
        selected = (
            read(draft / "manifest.json")["selected"]
            if restore
            else (
                read(root / "current/manifest.json")["selected"]
                if (root / "current").exists()
                else "A"
            )
        )
    check(selected in cuts, "Unknown cut")
    board, orders = schedule(cfg, scenes, cuts)
    # Evaluate the declared plan separately from the reviewed pages actually present.
    initial = dict(current={k: True for k in cfg["pins"]})
    for cut, episodes in board.items():
        pages = []
        for ep, episode in episodes.items():
            for row in episode["rows"]:
                if row["kind"] == "scripted" and not any(
                    block_review(b, row["scene"], cfg, initial)["issues"]
                    for b in row["blocks"]
                ):
                    pages.extend(row["beats"])
            if ep == "1":
                orders[cut + "-break"] = list(pages)
        orders[cut + "-pages"] = pages
    visual = root / "visual"
    with tempfile.TemporaryDirectory(dir=root / "editions", prefix=".render-") as temp:
        stage = Path(temp)
        # 011 publishes to a fresh, fixed-parent directory and rechecks all grants.
        card_dir = visual / ("screen-" + uuid.uuid4().hex)
        java("visual", "director", visual, "midnight", "illustrated", card_dir.name)
        try:
            card = read(card_dir / "scene.json")
            original = read(visual / "director/scene.json")
            evidence = assess(
                visual,
                "assess",
                cfg,
                universe=cfg["universe"],
                pins=cfg["pins"],
                orders=orders,
                visualScene="midnight",
            )
            reviews = {
                b["id"]: block_review(b, sid, cfg, evidence)
                for sid, page in scenes.items()
                for b in page["blocks"]
            }
            data = dict(
                title=title,
                selected=selected,
                board=board,
                config=cfg,
                assessment=evidence,
                reviews=reviews,
                card=card,
                original=original,
            )
            approvals = read(root / "approvals.json")
            context = evidence["visualPlacement"]
            binding = (
                context["telling"],
                context["placement"],
                context["beat"]["id"],
                context["beat"].get("event"),
            )
            if (
                list(binding) != cfg["midnightBinding"]
                or context["telling"] != cfg["telling"]
            ):
                approvals = {}
            data["releaseBindings"] = approvals
            handoff = restricted(board, selected, cfg, reviews, card, approvals)
            safe = stage / "handoff"
            safe.mkdir()
            for design in handoff["references"]:
                if "image" in design:
                    name = design["image"]
                    check(
                        re.fullmatch(r"plate-\d+\.(png|svg)", name),
                        "Invalid projected visual file",
                    )
                    shutil.copyfile(card_dir / name, safe / name)
            save(safe / "scene.json", handoff)
            release_page(safe, handoff)
            views.write(stage / "author", data)
            for design in card["designs"]:
                if "image" in design:
                    name = design["image"]
                    check(
                        re.fullmatch(r"plate-\d+\.(png|svg)", name),
                        "Invalid projected visual file",
                    )
                    shutil.copyfile(card_dir / name, stage / "author" / name)
        finally:
            shutil.rmtree(card_dir)
        (stage / "draft.screenplay").write_text(source)
        save(stage / "plan.json", cfg)
        save(stage / "manifest.json", data)
        # The edition ID binds the actual published files, including rendering and released assets.
        files = {
            str(p.relative_to(stage)): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in sorted(stage.rglob("*"))
            if p.is_file()
        }
        revision = digest(files)[:20]
        dest = root / "editions" / revision
        if not dest.exists():
            stage.rename(dest)
        pointer = root / (".current-" + uuid.uuid4().hex)
        pointer.symlink_to(Path("editions") / revision)
        pointer.replace(root / "current")
    return revision


def release_page(folder, h):
    e = views.e
    body = "<h1>Scene handoff</h1>"
    if h["status"] == "released":
        ctx = h["context"]
        body += f"<h2>{e(ctx['heading'])}</h2><p>{e(ctx['event'])} · {e(ctx['placement'])}</p>"
        body += (
            f"<p>{e(', '.join(ctx['visibleSubjects']))}</p><p>{e(ctx['timing'])}</p>"
        )
        body += (
            '<article class="scene">'
            + "".join(
                views.paragraph(b)
                + f"<small>{e(views.span(b['estimatedSeconds']))} estimated</small>"
                for b in h["blocks"]
            )
            + "</article>"
        )
        body += "".join(f"<p>{e(v)}</p>" for v in ctx["continuity"] + ctx["questions"])
        for d in h["references"]:
            body += f"<figure><figcaption>{e(d['appearance'])} · {e(d['designRevision'])}</figcaption>"
            if "image" in d:
                body += f'<img src="{e(d["image"])}" alt="{e(d["appearance"])}">'
            if "swatch" in d:
                body += f"<span>{e(d['swatch'])}</span>"
            body += "</figure>"
    else:
        body += "<p>No current script approval for this placement.</p>"
    shutil.copyfile(
        Path(__file__).parent / "screenplay/reader.css", folder / "reader.css"
    )
    (folder / "index.html").write_text(
        '<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><link rel="stylesheet" href="reader.css"><title>Scene handoff</title><main>'
        + body
        + "</main></html>"
    )


def prepare(parent):
    parent.mkdir(parents=True, exist_ok=True)
    root = Path(tempfile.mkdtemp(prefix="screenplay-", dir=parent)).resolve()
    (root / "editions").mkdir()
    visual = runpy.run_path(str(ROOT / "scripts/visual-bible-demo.py"))["build"](root)
    visual.rename(root / "visual")
    visual = root / "visual"
    for op, args in [
        ("propose", [visual / "colour-change.json"]),
        ("approve", ["swatch@2"]),
        ("release", ["swatch@2", "midnight"]),
        ("director", ["midnight", "illustrated", "madder"]),
    ]:
        java("visual", op, visual, *args)
    source = fixture.SCRIPT.read_text()
    title, scenes, cuts = parse(source)
    cfg = fixture.plan()
    seed = assess(
        visual,
        "seed",
        cfg,
        beats=sorted({b for s in cfg["scenes"].values() for b in s["beats"]}),
    )
    cfg.update(
        seed,
        concealedCues=["Vale"],
        reviewed={b["id"]: digest(b) for s in scenes.values() for b in s["blocks"]},
    )
    (root / "draft.screenplay").write_text(source)
    visual_place = assess(
        visual,
        "assess",
        cfg,
        universe=cfg["universe"],
        pins={},
        orders={},
        visualScene="midnight",
    )["visualPlacement"]
    cfg["midnightBinding"] = [
        visual_place["telling"],
        visual_place["placement"],
        visual_place["beat"]["id"],
        visual_place["beat"].get("event"),
    ]
    save(root / "plan.json", cfg)
    board, _ = schedule(cfg, scenes, cuts)
    rows = board["A"]["1"]["rows"]
    idx = next(i for i, r in enumerate(rows) if r["id"] == "pS2")
    save(
        root / "approvals.json",
        grant(rows[idx], cfg, read(visual / "madder/scene.json"), idx),
    )
    build(root, "A")
    for name in ("author", "handoff"):
        (root / name).symlink_to(Path("current") / name)
    return root


def review(root, key, release):
    """Record a deliberate wording review or renew one existing placement grant."""
    check(key, "Choose --block ID from the editable script")
    with (root / ".screenplay.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        edition(root, "A", None)
        data = read(root / "current/manifest.json")
        cfg = data["config"]
        _, scenes, _ = parse((root / "draft.screenplay").read_text())
        matches = [
            (sid, b)
            for sid, page in scenes.items()
            for b in page["blocks"]
            if b["id"] == key
        ]
        check(len(matches) == 1, "Unknown block")
        sid, block = matches[0]
        if release:
            path = root / "approvals.json"
            value = read(path)
            g = value.get("A", {})
            check(
                key in g.get("blocks", {}),
                "No existing placement approval for this block",
            )
            rows = data["board"]["A"][g["episode"]]["rows"]
            index = next(
                (i for i, r in enumerate(rows) if r["id"] == g["placement"]), -1
            )
            check(index >= 0 and rows[index]["scene"] == sid, "Placement differs")
            row = rows[index]
            check(
                not data["reviews"][key]["issues"],
                "Review wording, attribution and sources first",
            )
            check(
                digest(
                    ["A", g["episode"], index, row["id"], row["heading"], g["context"]]
                )
                == g["contextApproval"],
                "Heading or placement requires a new context approval",
            )
            entry = g["blocks"][key]
            available = {d["designRevision"] for d in data["card"]["designs"]}
            check(set(entry["requires"]) <= available, "Visual dependency unavailable")
            span = next(
                t for b, t in zip(row["blocks"], row["blockSpans"]) if b["id"] == key
            )
            signature = stamp(
                row, "A", g["episode"], index, cfg, block, span, g["context"]
            )
            entry["approval"] = digest([signature, entry["requires"]])
        else:
            path = root / "plan.json"
            value = cfg
            cfg["reviewed"][key] = digest(block)
            report = block_review(block, sid, cfg, data["assessment"])
            check(not report["issues"], " ".join(report["issues"]))
        with tempfile.NamedTemporaryFile(dir=root, mode="w", delete=False) as tmp:
            json.dump(value, tmp, ensure_ascii=False, indent=2)
        Path(tmp.name).replace(path)
        return edition(root, "A", None)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument(
        "command",
        nargs="?",
        default="prepare",
        choices=[
            "prepare",
            "build",
            "clock",
            "compare",
            "restore",
            "handoff",
            "review-block",
            "approve-block",
        ],
    )
    ap.add_argument("project", type=Path, nargs="?")
    ap.add_argument("--parent", type=Path, default=ROOT / "workfiles/reports")
    ap.add_argument("--cut", choices=["A", "B"])
    ap.add_argument("--edition")
    ap.add_argument("--block")
    args = ap.parse_args()
    os.umask(0o077)
    if args.command == "prepare":
        check(args.project is None, "Use --parent for a fresh demonstration")
        print(prepare(args.parent))
        return
    check(args.project is not None, "Supply a screenplay project")
    root = args.project.resolve()
    check((root / "plan.json").is_file(), "Choose a screenplay project")
    if args.command in ("review-block", "approve-block"):
        print(review(root, args.block, args.command == "approve-block"))
    elif args.command == "clock":
        d = read(root / "current/manifest.json")
        for cut, board in d["board"].items():
            for ep, v in board.items():
                print(f"{cut} episode {ep}: {views.clockline(v['clock'])}")
    elif args.command == "compare":
        print(root / "author/compare.html")
    else:
        check(
            (args.command == "restore") == bool(args.edition),
            "Restore requires --edition ID",
        )
        rev = build(root, args.cut, args.edition)
        print(
            root / "handoff/index.html"
            if args.command == "handoff"
            else f"{rev}  {root / 'author/index.html'}"
        )


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, TypeError, IndexError) as exc:
        sys.exit(f"Screenplay unavailable: {exc}")
