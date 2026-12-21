"""Prepare and inspect a separate read-only Creative Studio. The rehearsal uses invented inputs only."""

import argparse
import hashlib
import html
import json
import os
import re
from pathlib import Path
import runpy
import secrets
import shlex
import shutil
import sys
import tempfile

from screenplay.model import check, digest
from screenplay.studio import ferry_policy, project

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
demo = runpy.run_path(str(HERE / "screenplay-demo.py"))
read = demo["read"]


def hashfile(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def save(path, value):
    with tempfile.NamedTemporaryFile(
        dir=path.parent, mode="w", encoding="utf-8", delete=False
    ) as f:
        json.dump(value, f, ensure_ascii=False, indent=2)
        f.write("\n")
    Path(f.name).replace(path)


def proof(value):
    text = json.dumps(value, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
    return hashlib.sha256(
        text.replace(chr(0x2028), "\\u2028").replace(chr(0x2029), "\\u2029").encode()
    ).hexdigest()


def propose(folder, data, binding):
    folder.mkdir(mode=0o700, exist_ok=True)
    (folder / "grant.json").unlink(missing_ok=True)
    binding = dict(
        binding,
        pins={
            **binding["pins"],
            str(ROOT / "target/tomoe.jar"): hashfile(ROOT / "target/tomoe.jar"),
        },
    )
    save(folder / "edition.json", data)
    # Show every approved field. This file is offline and never a protocol response.
    page = folder / "preview.html"
    page.write_text(
        '<!doctype html><html lang="en"><meta charset="utf-8"><title>Creative Studio scope</title>'
        "<style>body{max-width:64rem;margin:2rem auto;font:17px/1.5 system-ui}pre{white-space:pre-wrap}</style>"
        "<h1>Creative Studio scope</h1><p>Only these editions, blocks, references and text-based visual releases "
        "are proposed. Repeated calls can retrieve the whole selection. A host may retain returned text.</p>"
        + (
            "<p>No screenplay or design available for this selection.</p>"
            if not data["cuts"]
            else ""
        )
        + "<pre>"
        + html.escape(json.dumps(data, ensure_ascii=False, indent=2))
        + "</pre></html>"
    )
    save(
        folder / "proposal.json",
        dict(
            binding, edition=hashfile(folder / "edition.json"), preview=hashfile(page)
        ),
    )


def grant(folder, tokenizer=None):
    proposal = read(folder / "proposal.json")
    check(
        read(folder / "edition.json")["cuts"],
        "No approved screenplay or design is available to launch",
    )
    check(
        proposal["edition"] == hashfile(folder / "edition.json")
        and proposal["preview"] == hashfile(folder / "preview.html"),
        "Scope changed. Prepare and review another preview.",
    )
    for path, value in proposal["pins"].items():
        check(hashfile(Path(path)) == value, "Source binding changed")
    for condition in proposal.get("conditions", []):
        value = read(Path(condition["file"]))
        for k in condition["keys"]:
            value = value[k]
        check(proof(value) == condition["proof"], "Source approval changed")
    if tokenizer:
        demo["java"]("reader", "tokenizer", tokenizer)
        proposal["tokenizer"] = str(Path(tokenizer).resolve())
    save(
        folder / "grant.json",
        dict(proposal, profile="creative-studio", nonce=secrets.token_hex(16)),
    )


def prepare(parent, sources, tokenizer=None):
    parent.mkdir(parents=True, exist_ok=True)
    root = Path(tempfile.mkdtemp(prefix="studio-", dir=parent)).resolve()
    source = demo["prepare"](root)
    visual = source / "visual"
    book = read(visual / "book.json")
    # This additional permission belongs solely to the new invented copy and
    # names a question, never a physical state or an approval for another scene.
    scene = next(s for s in book["scenes"] if s["id"] == "midnight")
    scene["uses"].append("hem-question")
    save(visual / "book.json", book)
    question = read(visual / "history.json")["versions"]["hem"][0]
    design = dict(
        id="hem-question",
        sheet=question["sheet"],
        feature="question",
        layer="permission",
        value=question["value"],
        rationale="Leave this staging question open at this placement.",
        universe=book["universe"],
        visibility="neutral",
    )
    request = root / "invented-question.json"
    save(request, design)
    rev = demo["java"]("visual", "propose", visual, request)
    demo["java"]("visual", "approve", visual, rev)
    demo["java"]("visual", "release", visual, rev, "midnight")
    demo["build"](source, "A")
    manifest = read(source / "current/manifest.json")
    data = project(
        manifest,
        ferry_policy(),
        project_label=manifest["title"],
        source_beats=["S3"] if sources else [],
        visual_placements=[("A", "1", "pS2"), ("B", "1", "pS2")],
        decisions=["dS4"],
        threads=["mystery"],
    )
    scope = read(visual / "scope.json")
    db = visual / scope["archive"]
    check(hashfile(db) == scope["sha256"], "Snapshot changed")
    # Keep operative authority separate from the studio edition. Monitor only
    # selected decisions, so an unrelated concealed edit cannot change an answer.
    conditions = []

    def require_value(path, keys):
        value = read(path)
        for key in keys:
            value = value[key]
        conditions.append(dict(file=str(path), keys=keys, proof=proof(value)))

    history = visual / "history.json"
    for id in ("swatch", "silhouette", "deck", "hem-question"):
        require_value(history, ["releases", "midnight", id])
    for id in ("swatch", "family", "silhouette", "deck", "hem-question"):
        require_value(history, ["approvals", id])
        require_value(history, ["versions", id])
    for row in (
        r for cut in data["cuts"] for ep in cut["episodes"] for r in ep["rows"]
    ):
        for b in row["blocks"]:
            if not any(c["keys"] == ["reviewed", b["key"]] for c in conditions):
                require_value(source / "plan.json", ["reviewed", b["key"]])
    binding = dict(
        synthetic=True,
        universe=scope["universe"],
        project=manifest["title"],
        snapshot=scope["sha256"],
        sourceEdition=(source / "current").resolve().name,
        pins={
            str(db): scope["sha256"],
            str(visual / "scope.json"): hashfile(visual / "scope.json"),
        },
        conditions=conditions,
    )
    folder = root / "release"
    propose(folder, data, binding)
    # Only the freshly created, known invented fixture receives an automatic rehearsal grant.
    grant(folder, tokenizer)
    return folder


def proposed_selection(request, parent):
    """Prepare only the named immutable 012 edition. The policy is a local operator input."""
    spec = read(request)
    parent.mkdir(parents=True, exist_ok=True)
    out = Path(tempfile.mkdtemp(prefix="preview-", dir=parent)).resolve()
    binding = dict(
        project=spec["label"],
        universe=spec["universe"],
        snapshot=spec["snapshot"],
        conditions=[],
        pins={},
    )
    if not spec.get("placements"):
        data = dict(version=1, project=spec["label"], cuts=[], sources={})
        propose(out, data, binding)
        return out
    root = (request.parent / spec["projectDirectory"]).resolve(strict=True)
    name = spec["edition"]
    check(re.fullmatch("[0-9a-f]{20}", name), "Select an immutable screenplay edition")
    edition = root / "editions" / name
    hashes = {
        str(f.relative_to(edition)): hashfile(f)
        for f in sorted(edition.rglob("*"))
        if f.is_file()
    }
    check(digest(hashes)[:20] == name, "Edition fingerprint differs")
    manifest = read(edition / "manifest.json")
    cfg = manifest["config"]
    visual = root / "visual"
    scope = read(visual / "scope.json")
    db = visual / scope["archive"]
    check(
        scope["universe"] == cfg["universe"] == spec["universe"]
        and hashfile(db) == scope["sha256"] == spec["snapshot"],
        "Wrong project or snapshot",
    )
    policy = {}
    orders = {}
    visual_at = set()
    for choice in spec["placements"]:
        cut, ep, pid = key = (choice["cut"], choice["episode"], choice["placement"])
        check(key not in policy, "Duplicate selection")
        row = next(r for r in manifest["board"][cut][ep]["rows"] if r["id"] == pid)
        check(row["revision"] == choice["revision"], "Wrong scene revision")
        policy[key] = dict(
            scene=row["scene"],
            title=choice["title"],
            purpose=choice["purpose"],
            heading=choice["heading"],
            blocks=choice["blocks"],
            beats=choice.get("beats", []),
        )
        if choice.get("visual"):
            visual_at.add(key)
    for cut, episodes in manifest["board"].items():
        for ep, episode in episodes.items():
            for row in episode["rows"]:
                choice = policy.get((cut, ep, row["id"]))
                if choice:
                    orders.setdefault(cut, []).extend(
                        b for b in row["beats"] if b["beat"] in choice["beats"]
                    )
    pins = {k: cfg["pins"][k] for k in spec.get("sourceBeats", [])}
    options = (
        dict(visualScene=spec["visualScene"], releasedCard=True) if visual_at else {}
    )
    assessed = demo["assess"](
        visual,
        "assess",
        cfg,
        universe=cfg["universe"],
        pins=pins,
        orders=orders,
        **options,
    )
    manifest["assessment"] = assessed
    manifest["card"] = assessed.get("card", {})
    manifest["original"] = {
        "designs": []
    }  # historical assets require their own prior release
    data = project(
        manifest,
        policy,
        project_label=spec["label"],
        visual_placements=visual_at,
        source_beats=pins,
        decisions=spec.get("decisions", []),
        threads=spec.get("threads", []),
    )
    watched = [
        db,
        visual / "scope.json",
        edition / "manifest.json",
        root / "approvals.json",
    ]
    if visual_at:
        watched.extend([visual / "history.json", visual / "book.json"])
    for path in watched:
        binding["pins"][str(path)] = hashfile(path)
    for key in {k for val in policy.values() for k in val["blocks"]}:
        binding["conditions"].append(
            dict(
                file=str(root / "plan.json"),
                keys=["reviewed", key],
                proof=proof(cfg["reviewed"][key]),
            )
        )
    binding["sourceEdition"] = name
    propose(out, data, binding)
    return out


def main():
    os.umask(0o077)
    p = argparse.ArgumentParser(description=__doc__)
    s = p.add_subparsers(dest="action", required=True)
    make = s.add_parser("prepare")
    make.add_argument(
        "--sources",
        action="store_true",
        help="separately grant the single invented testimony source",
    )
    make.add_argument("--tokenizer", type=Path)
    s.add_parser("propose").add_argument("selection", type=Path)
    for action in ("preview", "grant", "revoke", "exercise", "synthetic-upstream"):
        cmd = s.add_parser(action)
        cmd.add_argument("folder", type=Path)
    a = p.parse_args()
    if a.action == "prepare":
        print(prepare(ROOT / "workfiles/studios", a.sources, a.tokenizer))
    elif a.action == "propose":
        print(proposed_selection(a.selection, ROOT / "workfiles/studios"))
    elif a.action == "synthetic-upstream":
        folder = a.folder.resolve(strict=True)
        check(
            folder.is_relative_to((ROOT / "workfiles/studios").resolve())
            and read(folder / "grant.json").get("synthetic") is True,
            "Select a fresh invented studio",
        )
        print(
            shlex.join(
                [
                    "/usr/bin/env",
                    "-i",
                    "PATH=/usr/bin:/bin",
                    str(Path(shutil.which("java")).resolve()),
                    "-jar",
                    str(ROOT / "target/tomoe.jar"),
                    "studio",
                    "serve",
                    "--config",
                    str(folder / "grant.json"),
                ]
            )
        )
    elif a.action == "preview":
        print((a.folder / "preview.html").resolve(strict=True))
    elif a.action == "grant":
        check(
            sys.stdin.isatty()
            and input(
                "Reviewed every field on the offline preview? Type grant studio: "
            )
            == "grant studio",
            "Explicit local approval required",
        )
        grant(a.folder)
    elif a.action == "revoke":
        (a.folder / "grant.json").unlink(missing_ok=True)
    else:
        runpy.run_path(str(HERE / "studio-rehearsal.py"))["exercise"](a.folder)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError, StopIteration):
        sys.exit(
            "Studio unavailable. Check the selected edition, local preview and grant."
        )
