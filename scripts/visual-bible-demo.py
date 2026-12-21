"""Build fresh local editions from the invented ferry. The explicit approvals below are fictional."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import sqlite3
import struct
import subprocess
import tempfile
import zipfile
import zlib

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / "target/tomoe.jar"


def save(p, value):
    p.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n")


def digest(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()


def stamp_image(path):
    # Original ink study of an oval face, on an opaque ground. No identity recognition is implied.
    w, h = 96, 120
    rows = bytearray()
    for y in range(h):
        rows.append(0)
        for x in range(w):
            face = ((x - 48) / 25) ** 2 + ((y - 50) / 33) ** 2 < 1
            hair = face and (y < 38 or x < 29)
            shoulders = y > 83 and abs(x - 48) < (y - 72) * 1.25
            eyes = 43 < y < 47 and (33 < x < 42 or 52 < x < 61)
            rows.extend(
                (48, 63, 59)
                if hair or eyes or shoulders
                else (192, 153, 120)
                if face
                else (225, 216, 191)
            )

    def chunk(k, d):
        return struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))

    path.write_bytes(
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
        + chunk(b"tEXt", b"Comment\x00PRIVATE-PORTRAIT-NOTE")
        + chunk(b"IDAT", zlib.compress(rows))
        + chunk(b"IEND", b"")
    )


def build(parent):
    os.umask(0o077)
    parent.mkdir(parents=True, exist_ok=True)
    base = Path(tempfile.mkdtemp(dir=parent, prefix="visual-bible-")).resolve()

    def java(*args, data=None, cwd=base):
        return subprocess.check_output(
            ["java", "-jar", str(JAR), *map(str, args)],
            cwd=cwd,
            input=json.dumps(data) if data else None,
            text=True,
        ).strip()

    def visual(op, *args):
        return java("visual", op, base, *args)

    with tempfile.TemporaryDirectory(dir=base) as tmp:
        work = Path(tmp)
        src = work / "workfiles/reports/seed.sqlite"
        src.parent.mkdir(parents=True)
        with zipfile.ZipFile(ROOT / "examples/mcp/ferry.zip") as z:
            src.write_bytes(z.read("snapshot.sqlite"))
            author = json.loads(z.read("author.json"))
        with sqlite3.connect(src.as_uri() + "?mode=ro", uri=True) as con:

            def record(id):
                return json.loads(
                    con.execute(
                        "select body from narrative_change where handle=? order by batch desc limit 1",
                        (id,),
                    ).fetchone()[0]
                )

            beats = {n: record(n) for n in ("S1", "S2", "S3", "S5", "S6")}
            cut = record("main")
            cut.update(
                id="cut-reveal",
                name="Crossing without confirmation",
                placements=[p for p in cut["placements"] if p["beat"] != "S6"],
            )
            cut.pop("characterLinks", None)
            cut.pop("boundaries", None)
            identity_decision = con.execute(
                "select max(id) from graph_decision where action='link' and (a=? or b=?)",
                (beats["S2"]["roles"]["passenger"],) * 2,
            ).fetchone()[0]
            before = con.execute(
                "select a from graph_decision where action='before' and b=? order by id limit 1",
                (beats["S2"]["event"],),
            ).fetchone()[0]
        java(
            "narrative",
            src,
            "import",
            data=dict(version=1, universe=author["universe"], records=[cut]),
            cwd=work,
        )
        db = base / "snapshot.sqlite"
        java("archive", "backup", src, db, cwd=work)
    universe = author["universe"]
    scope = dict(
        archive=db.name,
        sha256=digest(db),
        universe=universe,
        projects=author["projects"],
        audience="author",
        capabilities=["status", "graph", "search", "passage"],
    )
    save(base / "scope.json", scope)
    save(
        base / "director-scope.json",
        dict(
            scope,
            audience="director",
            capabilities=["status", "narrative"],
            telling="main",
            placement="pS2",
        ),
    )
    sheets = [
        dict(id=i, name=n, kind=k, universe=universe)
        for i, n, k in [
            ("passenger", "The ferry passenger", "character"),
            ("cloak", "The red cloak", "prop"),
            ("landing", "The ferry landing", "location"),
            ("night", "Night on the water", "direction"),
        ]
    ]

    def scene(id, name, tab, beat, uses, period="Crossing season", telling="main"):
        return dict(
            id=id,
            name=name,
            tab=tab,
            period=period,
            telling=telling,
            placement="p" + beat,
            uses=uses.split(),
            thread="mystery",
        )

    scenes = [
        scene(
            "midnight",
            "The midnight crossing",
            "Midnight",
            "S2",
            "silhouette swatch deck fog ambiguity hem loan clasp early-age late-age",
        ),
        scene(
            "dusk", "Before the crossing", "Dusk", "S1", "cut swatch family association"
        ),
        scene("testimony", "A voice on the quay", "Testimony", "S3", "account fog"),
        scene(
            "flashback", "The cloak changes hands", "Flashback", "S5", "cut swatch loan"
        ),
        scene(
            "reveal",
            "After the identification",
            "Confirmation",
            "S6",
            "face disclosure",
        ),
        scene(
            "later",
            "A later return · imagined study",
            "Later era",
            "S1",
            "early-age late-age late-coat",
            "Three centuries later",
        ),
        scene(
            "alternate",
            "A telling without the reveal",
            "Alternate cut",
            "S6",
            "face disclosure",
            telling="cut-reveal",
        ),
    ]
    save(
        base / "book.json",
        dict(
            version=1,
            universe=universe,
            title="Ferry fieldbook",
            opening="midnight",
            assetRoot="artwork",
            sheets=sheets,
            scenes=scenes,
        ),
    )
    (base / "decisions").mkdir()
    (base / "artwork").mkdir()
    portrait = base / "artwork/private-face-study.png"
    stamp_image(portrait)
    citations = {
        n: json.loads(visual("cite", v["spans"][0]["ref"])) for n, v in beats.items()
    }

    def design(
        id, sheet, feature, layer, value, rationale, source=None, approve=True, **more
    ):
        d = dict(
            id=id,
            sheet=sheet,
            feature=feature,
            layer=layer,
            value=value,
            rationale=rationale,
            universe=universe,
            **more,
        )
        if source:
            d["evidence"] = [citations[n] for n in source.split()]
        file = base / "decisions" / (id + ".json")
        save(file, d)
        rev = visual("propose", file)
        if approve:
            visual("approve", rev)
        return d

    design(
        "family",
        "cloak",
        "colour-family",
        "evidence",
        "Red",
        "The dusk passage names a colour family.",
        "S1",
    )
    sw = design(
        "swatch",
        "cloak",
        "production-colour",
        "choice",
        "Oxide red wool",
        "Keep one wool colour across dusk, the crossing and the loan. The dye and fibre are adaptation choices.",
        hex="#88483F",
        depends=["family"],
    )
    design(
        "silhouette",
        "passenger",
        "outline",
        "choice",
        "Hooded silhouette",
        "Use a long shoulder-to-hem line. Hold the face in shadow.",
        "S2",
        art="silhouette",
        event=beats["S2"]["event"],
        identity=beats["S2"]["roles"]["passenger"],
        identityDecision=identity_decision,
    )
    design(
        "deck",
        "landing",
        "geography",
        "choice",
        "Ferry deck and landing",
        "Proposed staging: enter from the landing, with the bow to screen right. The text does not specify this geography.",
        art="layout",
    )
    design(
        "fog",
        "night",
        "lighting",
        "choice",
        "Mist over dark water",
        "Separate water and sky with three bands of value. Let the fog soften the far bank.",
        "S2",
        art="light",
    )
    design(
        "cut",
        "cloak",
        "construction",
        "choice",
        "Bell-shaped travelling cloak",
        "Front and back studies propose the cut. The folds can change with the wearer.",
        art="cloak",
    )
    design(
        "association",
        "passenger",
        "association",
        "evidence",
        "The keeper hangs up the cloak",
        "An association at dusk supplies the later misdirection.",
        "S1",
    )
    design(
        "ambiguity",
        "passenger",
        "identity-reading",
        "interpretation",
        "The figure might be the keeper",
        "The red outline invites a guess. A hidden face cannot settle it.",
        "S2",
    )
    design(
        "loan",
        "cloak",
        "possession",
        "state",
        "A loan before midnight",
        "Vale may still hold the cloak if possession persists until a counter-transfer. A holder need not be the wearer.",
        "S5",
        before=before,
        after=beats["S2"]["event"],
    )
    design(
        "account",
        "passenger",
        "voice",
        "interpretation",
        "Nia speaks to the guard",
        "Her testimony establishes what he heard. Neither his sighting nor facial recognition follows.",
        "S3",
    )
    design(
        "disclosure",
        "passenger",
        "identity-reading",
        "evidence",
        "Vale identifies herself",
        "The later disclosure has its own source; it cannot be carried back to the crossing.",
        "S6",
    )
    design(
        "face",
        "passenger",
        "face-study",
        "choice",
        "Unhooded face study",
        "Original portrait approved for the confirmation only.",
        "S6",
        visibility="face",
        thread="mystery",
        asset=dict(
            file=portrait.name,
            digest=digest(portrait),
            provenance="Invented local ink study",
            creator="Ferry demonstration",
            uses=["author", "screen"],
            revision="first study",
        ),
    )
    design(
        "early-age",
        "passenger",
        "apparent-age",
        "choice",
        "Age unreadable under the hood",
        "At the crossing the hood hides the face. Leave apparent age open.",
        period="Crossing season",
    )
    design(
        "late-age",
        "passenger",
        "apparent-age",
        "choice",
        "Older appearance on return",
        "An invented recurrence three centuries later. Apparent age is an independent production decision.",
        period="Three centuries later",
    )
    design(
        "late-coat",
        "passenger",
        "costume",
        "choice",
        "Short travel coat",
        "The later-period variant replaces the long travelling silhouette.",
        period="Three centuries later",
    )
    design(
        "hem",
        "cloak",
        "condition",
        "choice",
        "How wet is the lower hem?",
        "Decide whether the passenger boarded from a dry landing or stepped through shallow water.",
        approve=False,
    )
    design(
        "clasp",
        "cloak",
        "ornament",
        "choice",
        "Covered brooch",
        "Keep the identifying clasp under the outer layer.",
        visibility="covered",
    )
    for id in ("silhouette", "swatch", "deck"):
        visual("release", id + "@1", "midnight")
    visual("release", "face@1", "reveal")
    save(
        base / "colour-change.json",
        dict(
            sw,
            value="Madder red wool",
            hex="#A45248",
            rationale="A warmer dye keeps the approved red family legible in dusk light.",
        ),
    )
    visual("author", "author")
    visual("director", "midnight", "minimal", "minimal")
    visual("director", "midnight", "illustrated", "director")
    return base


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--parent", type=Path, default=ROOT / "workfiles/reports")
    print(build(p.parse_args().parent))
