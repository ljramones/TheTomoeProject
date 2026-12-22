"""Open, compare or revise an offline character profile without activating the reader."""

import argparse
import json
import os
import sys
from pathlib import Path
from design.book import need, read, save
from profiles import store, web


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument(
        "action",
        choices=(
            "build",
            "open",
            "serve",
            "compare",
            "edit",
            "preview",
            "import-art",
            "compare-art",
            "restore",
            "restricted",
            "assess",
            "ingest",
            "register-proxy",
            "demo",
        ),
    )
    p.add_argument("edition", choices=("invented", "private"))
    p.add_argument(
        "--input",
        type=Path,
        help="Local JSON request; keep private values outside the shell history",
    )
    p.add_argument("--rehearsal", action="store_true")
    p.add_argument("--source")
    p.add_argument("--version", type=int)
    p.add_argument("--file")
    a = p.parse_args()
    os.umask(0o077)
    folder = store.root(a.edition)
    req = read(a.input) if a.input else {}
    if a.action == "demo" or a.rehearsal:
        from profiles import demo

        need(a.edition == "invented", "Rehearsal is invented only")
        folder = (
            demo.build(folder.parent / "rehearsals")
            if a.action == "demo"
            else demo.installed()
        )
    if a.action == "build":
        store.initialize(folder)
    hist, cfg, src, chs = store.open_state(folder)
    state = hist["entries"][-1]["state"]
    req.setdefault("person", state["lead"])
    req.setdefault("selector", {})
    req.setdefault("sequence", len(hist["entries"]))
    req.setdefault("reason", "Local operator action")
    if a.action in ("build", "ingest"):
        source = a.source or ("selection" if src else cfg["volumes"][0]["id"])
        if a.action == "ingest" or source not in state["sources"]:
            store.change(folder, dict(req, action="ingest", source=source))
    elif a.action in ("open", "serve"):
        web.serve(folder, a.action == "open")
        return
    elif a.action == "compare":
        save(folder / "comparison.json", store.compare(folder, req, req["other"]))
    elif a.action == "compare-art":
        v = store.profile(folder, req)
        wanted = req["revisions"]
        need(
            1 <= len(wanted) <= 3
            and all(any(r["id"] == k for r in v["art"]) for k in wanted),
            "Choose scoped attempts",
        )
        save(
            folder / "portrait-comparison.json",
            [next(r for r in v["art"] if r["id"] == k) for k in wanted],
        )
    elif a.action == "restricted":
        save(
            folder / "restricted.json",
            store.profile(folder, dict(req, audience="restricted")),
        )
    elif a.action == "restore":
        store.change(folder, dict(req, action="restore", version=a.version))
    elif a.action == "register-proxy":
        store.change(folder, dict(req, action="register proxy"), art_file=a.file)
    elif a.action == "import-art":
        store.change(folder, dict(req, action="import"), art_file=a.file)
    elif a.action in ("edit", "preview"):
        delta = store.change(folder, req, preview=a.action == "preview")
        if a.action == "preview":
            save(folder / "impact.json", delta)
    v = store.profile(folder, req)
    print(
        json.dumps(
            dict(
                sources=len(v["sources"]),
                paragraphs=sum(v["sources"].values()),
                details=len(v["rows"]),
                uncertain=sum(
                    r["timing"] == "uncertain" or not r["detail"]["subject"]
                    for r in v["rows"]
                ),
                approvedArtwork=bool(v["portrait"]),
            )
        )
    )


if __name__ == "__main__":
    try:
        main()
    except (
        OSError,
        ValueError,
        KeyError,
        IndexError,
        TypeError,
        RuntimeError,
        StopIteration,
    ):
        sys.exit(
            "Profile unavailable. Check the local edition, source authority and requested operation."
        )
