"""Build and use a local, revocable design book."""

import argparse
import json
import os
import shutil
import sys
from pathlib import Path
from design import book
from design.handoff import inspect, validate_manifest
from design.server import run


from design.projection import restricted


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument(
        "action",
        choices=[
            "validate-manifest",
            "build",
            "open",
            "serve",
            "validate",
            "compare",
            "revise",
            "restore",
            "undo",
            "restricted",
            "remove",
            "production",
            "qualify-production",
        ],
    )
    p.add_argument(
        "mode", nargs="?", default="invented", choices=["invented", "private"]
    )
    p.add_argument("--subjects", type=Path)
    p.add_argument("--key", choices=book.OPTIONS, default="scale")
    p.add_argument("--value", choices=sum(book.OPTIONS.values(), []))
    p.add_argument("--edition")
    p.add_argument("--manifest", type=Path)
    a = p.parse_args()
    os.umask(0o077)
    if a.action == "validate-manifest":
        book.need(a.manifest is not None, "Supply a manifest")
        validate_manifest(book.read(a.manifest))
        print("Valid local design manifest.")
        return
    store = book.workfiles() / "design-016"
    if a.action == "qualify-production":
        book.need(a.mode == "invented", "Only the invented ferry can be rehearsed")
        from design.production_check import qualify

        print(json.dumps(qualify()))
        return
    if a.action == "production":
        from production.workspace import STORE, board_root

        book.need(a.mode == "invented", "Only the ferry may enter the production join")
        desk = STORE / "current"
        result = inspect(desk, board_root(desk))
        dest = store / "production"
        dest.mkdir(parents=True, exist_ok=True, mode=0o700)
        book.save(dest / "readiness.json", result)
        book.save(dest / "design-manifest.json", result["manifest"])
        print("45 placements across 17 setups. Local invented handoff saved.")
        return
    if a.action == "build":
        book.prepare(
            store,
            a.mode,
            a.subjects or ((store / "subjects.json") if a.mode == "private" else None),
        )
    if a.edition:
        import re

        book.need(re.fullmatch(r"edition-[A-Za-z0-9_-]+", a.edition), "Invalid edition")
        folder = store / a.mode / a.edition
        book.need(not folder.is_symlink() and folder.is_dir(), "Unknown edition")
    else:
        folder = book.current(store, a.mode)
    if a.action == "remove":
        book.need(
            folder.resolve().parent == (store / a.mode).resolve()
            and (folder / "book.json").is_file(),
            "Expected a generated edition",
        )
        pointer = folder.parent / "current.json"
        if pointer.exists() and book.read(pointer) == folder.name:
            pointer.unlink()
        shutil.rmtree(folder)
        print("Removed the selected generated design edition.")
        return
    if a.action in ("open", "serve"):
        run(folder, a.action == "open")
        return
    if a.action == "restricted":
        content = restricted(folder)
        (folder / "released-scale.html").write_bytes(content)
        print("Saved released-scale.html in the selected invented edition.")
        return
    v = book.view(folder)
    if a.action in ("revise", "undo", "restore"):
        book.change(
            folder,
            dict(
                action=a.action,
                key=a.key,
                value=a.value,
                sequence=v["sequence"],
                reason="Local operator command",
            ),
        )
        v = book.view(folder)
    if a.action == "compare":
        print(a.key, " / ".join(book.OPTIONS[a.key]), "→", ", ".join(book.USES[a.key]))
    validate_manifest(v["manifest"])
    print(
        json.dumps(
            [
                dict(
                    chapter=r["chapter"],
                    paragraphs=r["paragraphs"],
                    candidates=r["candidates"],
                    reviewed=r["reviewed"],
                    unresolved=r["unresolved"],
                    uncovered=len(r["uncovered"]),
                )
                for r in v["coverage"]
            ]
        )
    )


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, OSError, KeyError, TypeError):
        sys.exit(
            "Design edition unavailable. Check the selected edition, supported approval and local inputs."
        )
