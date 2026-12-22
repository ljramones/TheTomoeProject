"""Destination-scoped simulation plans, positive releases and exact scenario arithmetic."""

import hashlib
import json
import re
from decimal import Decimal, InvalidOperation
from fractions import Fraction
from pathlib import Path

ROUTES = ("plugin", "cli", "website", "direct-kling", "prepaid-api")
STILLS = (
    "animation_studio_image",
    "animation_studio_location",
    "animation_studio_prop",
)
ANIME = "animation_studio_video"
PROMPT = (
    "From the landing, follow the ferry moving across the water. A muted red fold opens in the moonlight, "
    "then settles. Keep the hood in silhouette and the deck level. Finish with the shoulder turned away."
)
PUBLIC_STYLES = {"version": "study-1", "builtins": ["film", "seinen"]}


def need(ok, message):
    if not ok:
        raise ValueError(message)


def read(p):
    return json.loads(Path(p).read_bytes())


def dump(p, obj):
    p = Path(p)
    p.parent.mkdir(parents=True, exist_ok=True)
    import tempfile
    import os

    with tempfile.NamedTemporaryFile(
        dir=p.parent, mode="w", encoding="utf-8", delete=False
    ) as f:
        temp = Path(f.name)
        try:
            json.dump(obj, f, indent=2, ensure_ascii=False, allow_nan=False)
            f.write("\n")
            f.flush()
            os.replace(temp, p)
        finally:
            temp.unlink(missing_ok=True)


def canonical(obj):
    return json.dumps(
        obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False, allow_nan=False
    ).encode()


def digest(data):
    return hashlib.sha256(data).hexdigest()


def filehash(p):
    with Path(p).open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def identity(obj):
    return digest(canonical(obj))


def amount(v, negative=False):
    need(type(v) in (str, int, Decimal), "Supply exact decimals as strings")
    try:
        d = Decimal(v)
    except InvalidOperation:
        raise ValueError("Invalid decimal") from None
    need(d.is_finite() and (negative or d >= 0), "Invalid amount")
    return d


def decimalstr(v):
    return format(amount(v, True), "f")


def workspace(owner, choices, selected=None):
    eligible = [
        w for w in choices if w["owner"] == owner and w["private"] and w["eligible"]
    ]
    if selected:
        eligible = [w for w in eligible if w["id"] == selected]
    need(len(eligible) == 1, "Select the verified personal owner workspace")
    return eligible[0]["id"]


def mappings(values, styles):
    need(values["version"] == styles["version"], "Review the style mapping version")
    seen = set()
    for row in values["rows"]:
        key = row["local"]
        value = row.get("provider")
        need(
            re.fullmatch(r"S[0-9]{2}", key)
            and 1 <= int(key[1:]) <= 33
            and key not in seen,
            "Invalid private style row",
        )
        need(value is None or value in styles["builtins"], "Unsupported catalogue ID")
        seen.add(key)
    return {row["local"]: row.get("provider") for row in values["rows"]}


def settings(route="plugin", model=ANIME):
    return dict(
        route=route,
        vendor="Higgsfield" if route != "direct-kling" else "Kling",
        model=model,
        version="catalogue-study-1",
        mode="video",
        seconds=8,
        resolution="1080p",
        aspect="16:9",
        audio=False,
        outputs=1,
        strategy="boundary",
        refs=[],
        opening="opening",
        closing="closing",
        style="film",
        styleSource="builtin",
        styleVersion="study-1",
        palette=None,
        light="moonlight",
        tempo="auto",
        fixedRanges=False,
        direction="auto",
        drawings=24,
        language="English",
        seed=None,
        required=["concealment", "blocking"],
        optional=["contour"],
    )


def validate(s, styles=PUBLIC_STYLES):
    need(
        s["route"] in ROUTES
        and type(s["outputs"]) is int
        and 1 <= s["outputs"] <= 4
        and isinstance(s["audio"], bool),
        "Unknown channel or output controls",
    )
    need(s["styleVersion"] == styles["version"], "Stale style mapping")
    need(s["seed"] is None, "Seed support unverified")
    refs = s["refs"]
    need(
        isinstance(refs, list)
        and all(
            isinstance(r, dict) and r.get("asset") and r.get("feature") for r in refs
        ),
        "Each reference needs a preserved feature",
    )
    need(len({r["asset"] for r in refs}) == len(refs), "Duplicate reference")
    strategy = s["strategy"]
    start = s.get("opening")
    end = s.get("closing")
    need(
        strategy in ("boundary", "references", "text") and (not end or start),
        "A closing frame requires an opening",
    )
    need(
        (strategy == "boundary" and start and not refs)
        or (strategy == "references" and refs and not start and not end)
        or (strategy == "text" and not refs and not start and not end),
        "Reference strategies cannot be mixed",
    )
    need(
        s["styleSource"] == "builtin"
        and s["style"] in styles["builtins"]
        or s["model"] in STILLS
        and s["styleSource"] == "personal"
        and s["style"] in styles.get("personal", []),
        "Style is unavailable on this model",
    )
    need(
        s["palette"] in (None, "mystery")
        and (not s.get("protectPalette") or s["palette"] is None),
        "Review the protected palette change",
    )
    if s["model"] in STILLS:
        need(
            s["resolution"] in ("1K", "2K", "4K")
            and s["aspect"] == "16:9"
            and len(refs) <= 5
            and strategy != "boundary"
            and s["outputs"] == 1,
            "Unsupported sheet controls",
        )
    elif s["model"] == ANIME:
        need(
            type(s["seconds"]) is int
            and 3 <= s["seconds"] <= 45
            and s["resolution"] in ("480p", "1080p"),
            "Unsupported Anime Studio duration or resolution",
        )
        need(
            len(refs) <= 10 and (strategy != "references" or s["aspect"] == "16:9"),
            "Unsupported reference count or aspect",
        )
        need(
            s["tempo"] in ("auto", "slow", "steady", "fast", "rapid", "one_take")
            and (not s["fixedRanges"] or s["tempo"] == "auto"),
            "Fixed ranges need auto tempo",
        )
        need(
            s["drawings"] in (8, 12, 16, 24)
            and s["language"] in ("Japanese", "English")
            and s["direction"] in ("auto", "fight", "thriller", "family", "romance"),
            "Unsupported motion controls",
        )
        need(
            s["tempo"] != "one_take" or s.get("coherentPath"),
            "Single take needs a coherent path",
        )
    elif s["model"] == "kling3_0" and s["route"] == "cli":
        need(
            strategy == "boundary"
            and s["outputs"] == 1
            and s["mode"] in ("std", "pro", "4k")
            and s["aspect"] in ("16:9", "9:16", "1:1")
            and type(s["seconds"]) is int
            and s["seconds"] > 0
            and s["resolution"] == "unspecified",
            "Unsupported CLI model controls",
        )
    else:
        raise ValueError("Manual comparison only; exact controls unverified")
    return s


def finalization(draft_id, fields):
    need(
        bool(re.fullmatch(r"[A-Za-z0-9_-]{1,120}", draft_id)) and not fields,
        "Finalization accepts only the draft job ID and needs a new quote",
    )
    return dict(operation="finalize-1080p", draft=draft_id, credits_exact=None)


def allow(asset, route, use):
    return dict(
        revision=asset["revision"],
        sha=asset["sha"],
        route=route,
        use=use,
        simulation=True,
        active=True,
    )


def current_asset(key, assets, grants, route, root, seen=()):
    need(key not in seen, "Cyclic visual dependency")
    a = assets[key]
    g = grants.get(key + "@" + route, {})
    need(
        g == allow(a, route, "simulated-external-input"),
        "Missing, stale or revoked destination permission",
    )
    need(
        a.get("safe") is True and filehash(root / a["file"]) == a["sha"],
        "Unsafe or changed input",
    )
    for dep, revision in a.get("dependencies", {}).items():
        need(assets[dep]["revision"] == revision, "Dependent design changed")
        current_asset(dep, assets, grants, route, root, seen + (key,))
    return a


def package(root, dest, s, assets, grants, prompt="wording", styles=PUBLIC_STYLES):
    from PIL import Image

    validate(s, styles)
    need(not dest.exists(), "Use a new simulated package")
    route = s["route"]
    ids = [
        (v, k + ".png")
        for k, v in [("opening", s.get("opening")), ("closing", s.get("closing"))]
        if v
    ]
    ids.extend((r["asset"], f"ref-{i:02}.png") for i, r in enumerate(s["refs"], 1))
    wording = current_asset(prompt, assets, grants, route, root)
    text = (root / wording["file"]).read_text()
    need(
        1 <= len(text) <= 1000 and "\x00" not in text,
        "Wording requires independent review",
    )
    material = [
        (current_asset(key, assets, grants, route, root), name) for key, name in ids
    ]
    outgoing = {
        k: s[k]
        for k in (
            "vendor",
            "route",
            "model",
            "version",
            "mode",
            "seconds",
            "resolution",
            "aspect",
            "audio",
            "outputs",
            "strategy",
        )
    }
    if s["model"] == ANIME:
        outgoing.update(
            {
                k: s[k]
                for k in (
                    "style",
                    "palette",
                    "light",
                    "tempo",
                    "direction",
                    "drawings",
                    "language",
                )
            }
        )
    outgoing.update(
        simulation=True,
        references=[name for _, name in material],
        preserve=[r["feature"] for r in s["refs"]],
    )
    # Feature descriptions are independently released wording too.
    for r in s["refs"]:
        feature = current_asset(r["guidance"], assets, grants, route, root)
        need(
            (root / feature["file"]).read_text() == r["feature"],
            "Unreleased reference instruction",
        )
    import tempfile
    from pathlib import Path

    with tempfile.TemporaryDirectory(dir=dest.parent) as td:
        stage = Path(td) / "package"
        stage.mkdir()
        for a, name in material:
            with Image.open(root / a["file"]) as im:
                need(
                    s["strategy"] != "boundary"
                    or Fraction(im.width, im.height)
                    == Fraction(s["aspect"].replace(":", "/")),
                    "Boundary aspect differs from approved setting",
                )
                rgb = im.convert("RGB")
                rgb.info.clear()
                rgb.save(stage / name, "PNG")
        (stage / "prompt.txt").write_text(text)
        dump(stage / "settings.json", outgoing)
        stage.rename(dest)
    return package_id(dest)


def package_id(folder):
    return identity({p.name: filehash(p) for p in sorted(folder.iterdir())})


def exact_total(lines):
    return (
        None
        if any(n is None for n in lines)
        else decimalstr(sum(map(amount, lines), Decimal(0)))
    )


def union_frames(intervals):
    total = 0
    end = None
    for a, b in sorted(intervals):
        need(0 <= a <= b, "Invalid source range")
        total += max(0, b - max(a, end if end is not None else a))
        end = max(end or 0, b)
    return total


def economics(available, reserve, unit, tries, retained):
    unit = amount(unit)
    free = max(Decimal(0), amount(available) - amount(reserve))
    need(unit > 0 and tries >= 1, "Need a positive attempt price and count")
    attempts = int(free // unit)
    shots = attempts // tries
    return dict(
        free=decimalstr(free),
        attempts=attempts,
        shots=shots,
        seconds=shots * retained,
        perShot=decimalstr(unit * tries),
        perSecond=decimalstr(unit * tries / retained) if retained else None,
    )


def forecast(seconds, shares, avg, price, attempts):
    need(
        set(shares) == {"motion", "reuse", "hold", "titles", "local", "unplanned"}
        and sum(map(amount, shares.values())) == 1
        and avg > 0
        and attempts in (1, 2, 3, 4),
        "Invalid production assumptions",
    )
    from decimal import ROUND_CEILING

    jobs = int(
        (amount(seconds) * amount(shares["motion"]) / avg).to_integral_value(
            rounding=ROUND_CEILING
        )
    )
    return dict(
        seconds=seconds,
        shares=shares,
        jobs=jobs,
        attempts=jobs * attempts,
        exposure=None if price is None else decimalstr(amount(price) * jobs * attempts),
    )


def sheet_settings(model, resolution="2K", refs=(), attributes=None):
    need(model in STILLS, "Unknown sheet model")
    s = settings(model=model)
    s.update(
        mode="sheet",
        resolution=resolution,
        seconds=None,
        strategy="references" if refs else "text",
        opening=None,
        closing=None,
        refs=list(refs),
    )
    keys = {
        "age",
        "build",
        "face",
        "eyes",
        "skin",
        "hair",
        "clothing",
        "armour",
        "handedness",
        "propPlacement",
        "relativeScale",
    }
    if attributes:
        need(
            model == STILLS[0] and not (set(attributes) - keys),
            "Unsupported Cast attributes",
        )
    s["attributes"] = (
        {k: (attributes or {}).get(k) for k in sorted(keys)}
        if model == STILLS[0]
        else {}
    )
    return validate(s)
