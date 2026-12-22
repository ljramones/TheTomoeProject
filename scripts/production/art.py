"""Original, synthetic production inputs and simulated destination permissions."""

from pathlib import Path
from PIL import Image, ImageDraw
from .model import (
    ANIME,
    PROMPT,
    STILLS,
    allow,
    dump,
    filehash,
    identity,
    need,
    package,
    package_id,
    read,
    settings,
)


def fixture(root, frames, refs, count):
    folder = root / "art"
    folder.mkdir()
    assets = {}
    grants = {}

    def add(key, path, subject, kind, state, view, dependencies=None, rights=True):
        assets[key] = dict(
            file=str(path.relative_to(root)),
            sha=filehash(path),
            revision=identity([key, filehash(path), dependencies or {}])[:16],
            subject=subject,
            model=kind,
            state=state,
            view=view,
            source="New offline rehearsal artwork",
            safe=True,
            dependencies=dependencies or {},
            sourceDesigns=refs if kind == "boundary composite" else [],
            downstream=["recognition"],
            providerPermission="simulation only",
        )
        for route in ("cli", "plugin", "website"):
            if rights:
                grants[key + "@" + route] = allow(
                    assets[key], route, "simulated-external-input"
                )

    for key, subject, kind in [
        ("cast", "Hooded silhouette", STILLS[0]),
        ("location", "Landing and ferry", STILLS[1]),
        ("prop", "Madder cloth panel", STILLS[2]),
    ]:
        im = Image.new("RGB", (768, 432), "#607876")
        d = ImageDraw.Draw(im)
        if key == "cast":
            d.ellipse((325, 65, 447, 188), fill="#343d49")
            d.polygon([(350, 145), (422, 145), (474, 358), (298, 358)], fill="#424853")
            d.polygon([(413, 155), (431, 191), (449, 259), (421, 234)], fill="#a45248")
        elif key == "location":
            d.rectangle((0, 218, 768, 432), fill="#446a70")
            d.polygon([(106, 235), (618, 235), (550, 284), (198, 282)], fill="#6c5948")
            for x in (180, 324, 480):
                d.rectangle((x, 193, x + 6, 238), fill="#695847")
            d.line((151, 202, 539, 202), fill="#89705b", width=6)
            d.polygon(
                [(0, 338), (290, 272), (400, 289), (52, 431), (0, 431)], fill="#967d62"
            )
        else:
            d.polygon(
                [(224, 116), (470, 91), (535, 210), (430, 332), (248, 299), (201, 222)],
                fill="#a45248",
            )
            d.polygon([(224, 116), (374, 168), (430, 332), (317, 272)], fill="#753e39")
        path = folder / (key + ".png")
        im.save(path)
        add(key, path, subject, kind, "proposed sheet", "Profile / material study")
        assets[key]["attributes"] = {
            k: None
            for k in (
                "age",
                "build",
                "face",
                "eyes",
                "skin",
                "hair",
                "armour",
                "handedness",
                "propPlacement",
                "relativeScale",
            )
        }
        assets[key]["attributes"]["clothing"] = (
            "Hood and cloak" if key == "cast" else None
        )
        # Only these matching registered releases inform the staging, never external processing rights.
        assets[key]["sourceDesigns"] = [
            r
            for r in refs
            if r["role"]
            .lower()
            .startswith({"cast": "hood", "location": "ferry", "prop": "madder"}[key])
        ]
    for key, i in (("opening", 0), ("closing", count - 1)):
        path = folder / (key + ".png")
        with Image.open(frames / "usable" / f"{i:05}.png") as im:
            im.convert("RGB").save(path)
        add(
            key,
            path,
            "Repaired shore camera",
            "boundary composite",
            "wind-open fold",
            "16:9 frame",
            {k: assets[k]["revision"] for k in ("cast", "location", "prop")},
        )
    for key, word in [
        ("wording", PROMPT),
        ("cast-note", "Keep the hood closed in profile."),
        ("location-note", "Keep the ferry moving across the landing."),
        ("prop-note", "Preserve the muted madder colour."),
    ]:
        path = folder / (key + ".txt")
        path.write_text(word)
        add(
            key,
            path,
            "Shot-specific wording",
            "text",
            "independently reviewed",
            "simulation",
        )
    dump(root / "assets.json", assets)
    dump(root / "permissions.json", grants)
    return assets, grants


def build_packages(root):
    assets = read(root / "assets.json")
    grants = read(root / "permissions.json")
    out = root / "outgoing"
    out.mkdir(exist_ok=True)
    plans = {}
    for name, route, style in [
        ("boundaries", "plugin", "film"),
        ("new-angle", "plugin", "film"),
        ("text", "plugin", "film"),
        ("mystery", "plugin", "film"),
        ("seinen", "plugin", "seinen"),
        ("manual", "website", "film"),
        ("kling", "cli", "film"),
    ]:
        s = settings(route, "kling3_0" if route == "cli" else ANIME)
        if name == "kling":
            s.update(mode="std", resolution="unspecified")
        s["style"] = style
        if name == "mystery":
            s["palette"] = "mystery"
        if name in ("new-angle", "text"):
            s.update(
                strategy="text" if name == "text" else "references",
                opening=None,
                closing=None,
            )
            if name == "new-angle":
                for k in ("cast", "location", "prop"):
                    s["refs"].append(
                        dict(
                            asset=k,
                            guidance=k + "-note",
                            feature=(root / assets[k + "-note"]["file"]).read_text(),
                        )
                    )
        temp = out / (name + "-draft")
        h = package(root, temp, s, assets, grants)
        dest = out / (name + "-" + h[:12])
        if dest.exists():
            import shutil

            shutil.rmtree(temp)
        else:
            temp.rename(dest)
        plans[name] = dict(
            path=str(dest.relative_to(root)),
            fingerprint=h,
            settings=s,
            files=sorted(p.name for p in dest.iterdir()),
        )
    dump(root / "packages.json", plans)
    return plans


def checked_package(root, name):
    import tempfile

    p = read(root / "packages.json")[name]
    folder = root / p["path"]
    with tempfile.TemporaryDirectory(dir=root) as t:
        h = package(
            root,
            Path(t) / "proof",
            p["settings"],
            read(root / "assets.json"),
            read(root / "permissions.json"),
        )
    need(
        h == p["fingerprint"] == package_id(folder), "Release or outgoing bytes changed"
    )
    return p, folder
