"""Prepare a new offline, invented cinematic direction workspace or reopen a saved edition."""

import argparse
import base64
import gzip
import hashlib
import json
import os
from pathlib import Path
import runpy
import shutil
import subprocess
import tempfile

from direction.catalogue import import_catalogue, require

ROOT = Path(__file__).resolve().parents[1]
STORE = ROOT / "workfiles/direction-013"
ASSETS = ROOT / "src/main/resources/tomoe/direction"
JAR = ROOT / "target/tomoe.jar"
studio = runpy.run_path(str(ROOT / "scripts/creative-studio.py"))
read, save = studio["read"], studio["save"]


def bind(root, season=None):
    root = root.resolve()
    season = season or dict(
        numerator=24, denominator=1, width=16, height=9, fovScale=1.0
    )
    save(root / "season.json", season)
    release = studio["prepare"](root, False)
    (screenplay,) = release.parent.glob("screenplay-*")
    manifest = read(screenplay / "current/manifest.json")
    scope = read(release / "edition.json")
    row = next(
        r
        for ep in scope["cuts"][0]["episodes"]
        for r in ep["rows"]
        if r["key"] == "pS2"
    )
    scene = read(screenplay / "handoff/scene.json")
    require(
        scene["status"] == "released"
        and all(
            any(c["text"] == b["text"] for c in scene["blocks"])
            for b in row["blocks"]
            if b["key"] in ("red", "hood")
        ),
        "012 handoff withholds the clue",
    )
    checks = []

    def pin(file, keys):
        value = read(screenplay / file)
        for key in keys:
            value = value[key]
        checks.append(dict(file=file, keys=keys, value=value))

    for key in ("placement", "episode", "references", "context", "contextApproval"):
        pin("approvals.json", ["A", key])
    for k in ("red", "hood"):
        pin("approvals.json", ["A", "blocks", k])
    for k in ("rope", "oar", "red", "hood", "breath", "lastA", "lastB"):
        pin("plan.json", ["timing", k])
    for key in ("midnightBinding", "telling", "variants"):
        pin("plan.json", [key])
    lines = []
    inside = False
    for line in (screenplay / "draft.screenplay").read_text().splitlines():
        if line.startswith(("# ", "@ ")):
            inside = line.startswith("# crossing |")
        if inside and line.strip():
            lines.append(line.strip())
    history = read(screenplay / "visual/history.json")
    loan = history["versions"]["loan"][-1]
    event = manifest["assessment"]["visualPlacement"]["beat"]
    placement = manifest["assessment"]["cuts"]["A"]["placements"]
    require(
        loan["layer"] == "state"
        and loan["feature"] == "possession"
        and loan["after"] == event["event"]
        and placement["pS2"]["event"] == event["event"]
        and "loan"
        in [
            sig.get("proposition")
            for intent in placement["pS5"]["intent"]
            for sig in intent["signals"]
        ],
        "Invented loan and telling order need review",
    )
    authorState = dict(
        loanApproval=history["approvals"]["loan"],
        eventVersion=event["eventVersion"],
        earlier=loan["before"],
        crossing=loan["after"],
        flashbackPlacement="pS5",
        events=[
            dict(storyOrder=2, item="cloak", **{"from": "keeper", "to": "borrower"})
        ],
    )
    save(root / "event-state.json", authorState)
    grant = read(release / "grant.json")
    edition = grant["edition"]
    save(
        root / "binding.json",
        dict(
            schema="direction-binding.v1",
            edition=edition,
            studioGrant=str((release / "grant.json").relative_to(root)),
            screenplay=str(screenplay.relative_to(root)),
            checks=checks,
            crossingLines=lines,
            sourceEdition=(screenplay / "current").resolve().name,
            event=manifest["config"]["midnightBinding"],
            visualPlan="011 Ferry deck and landing",
            priorHandoff=hashlib.sha256(
                (screenplay / "handoff/scene.json").read_bytes()
            ).hexdigest(),
        ),
    )
    save(
        root / "shot-approval.json",
        dict(
            shot="A-03",
            revision=row["revision"],
            season=season,
            studioNonce=grant["nonce"],
            designs=[d["designRevision"] for d in row["visual"]["current"]],
            use="restricted-local-preview",
            previousFrame=None,
        ),
    )


def java(op, root, dest, request=None):
    r = subprocess.run(
        ["java", "-Xmx512m", "-jar", JAR, "direction", op, root, dest],
        input=json.dumps(request) if request is not None else None,
        capture_output=True,
        text=True,
    )
    require(r.returncode == 0, r.stderr.strip() or "Java direction operation failed")


def catalogue_js(root, data):
    (root / "viewer/catalogue.js").write_text(
        "window.privateCatalogue=" + json.dumps(data, ensure_ascii=True) + ";\n"
    )


def prepare(styles, season=None):
    STORE.mkdir(parents=True, exist_ok=True)
    root = Path(tempfile.mkdtemp(prefix="crossing-", dir=STORE))
    bind(root, season)
    viewer = root / "viewer"
    java("build", root, viewer)
    compressed = gzip.compress((viewer / "sequence.json").read_bytes(), mtime=0)
    (viewer / "frames.js").write_text(
        "window.frameArchive='" + base64.b64encode(compressed).decode() + "';\n"
    )
    for file in ASSETS.iterdir():
        if file.is_file():
            shutil.copyfile(file, viewer / file.name)
    catalogue_js(root, import_catalogue(styles, root) if styles else None)
    java("release", root, root / "restricted")
    link = STORE / (".latest-" + root.name)
    link.symlink_to(root.name)
    link.replace(STORE / "current")
    return root


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument(
        "action",
        nargs="?",
        default="prepare",
        choices=["prepare", "import-styles", "release", "browser", "revise", "inspect"],
    )
    p.add_argument("--workspace", type=Path, default=STORE / "current")
    p.add_argument("--styles", type=Path)
    p.add_argument("--cut", choices=["A", "B"], default="A")
    p.add_argument("--shot", choices=["01", "02", "03", "04", "05"], default="03")
    p.add_argument("--mark", choices=["Safe", "Side mark", "Far mark"], default="Safe")
    p.add_argument("--treatment", default="Painted Film")
    p.add_argument("--reason")
    p.add_argument("--choices", type=Path, help="Selection JSON saved from the viewer")
    p.add_argument("--fps", default="24/1", help="Rational frames per second")
    p.add_argument("--aspect", default="16/9")
    p.add_argument("--fov-scale", type=float, default=1.0)
    args = p.parse_args()
    os.umask(0o077)
    if args.action == "prepare":
        n, d = map(int, args.fps.split("/"))
        w, h = map(int, args.aspect.split("/"))
        root = prepare(
            args.styles,
            dict(
                numerator=n, denominator=d, width=w, height=h, fovScale=args.fov_scale
            ),
        )
    else:
        root = args.workspace.resolve(strict=True)
        require(
            root.is_relative_to(STORE.resolve()) and (root / "binding.json").is_file(),
            "Choose an invented direction workspace",
        )
        if args.action == "import-styles":
            require(args.styles is not None, "Supply --styles ZIP or directory")
            catalogue_js(root, import_catalogue(args.styles, root))
        elif args.action == "inspect":
            cut = read(root / "viewer/sequence.json")["cuts"][args.cut]
            findings = [
                f
                for f in cut["findings"]
                if f["mode"] == args.mark and f["shot"] == args.shot
            ]
            print(
                json.dumps(
                    dict(frameCoverage=cut["coverage"], findings=findings), indent=2
                )
            )
        elif args.action == "revise":
            request = (
                read(args.choices)
                if args.choices
                else dict(
                    edition=read(root / "binding.json")["edition"],
                    cut=args.cut,
                    shot=args.shot,
                    mark=args.mark,
                    treatment=args.treatment,
                    reason=args.reason,
                )
            )
            with tempfile.TemporaryDirectory(dir=root) as stage:
                d = Path(stage) / "selected"
                java("revise", root, d, request)
                key = hashlib.sha256((d / "014-handoff.json").read_bytes()).hexdigest()[
                    :18
                ]
                dest = root / ("direction-" + key)
                if not dest.exists():
                    d.rename(dest)
                print(dest / "014-handoff.json")
        elif args.action == "release":
            with tempfile.TemporaryDirectory(dir=root) as stage:
                d = Path(stage) / "restricted"
                java("release", root, d)
                receipt = hashlib.sha256(
                    (d / "shot.json").read_bytes() + (d / "clue.png").read_bytes()
                ).hexdigest()[:18]
                out = root / ("restricted-" + receipt)
                if not out.exists():
                    d.rename(out)
                print(out / "index.html")
        else:
            subprocess.run(
                ["node", ROOT / "scripts/direction-browser.cjs", root], check=True
            )
    print(root / "viewer/index.html")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError) as exc:
        raise SystemExit(str(exc))
