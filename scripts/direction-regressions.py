"""Packaged direction qualification with disposable, invented source and reference material."""

import base64
import hashlib
import json
from pathlib import Path
import runpy
import tempfile
import zipfile
from direction.catalogue import import_catalogue

demo = runpy.run_path(str(Path(__file__).with_name("direction-demo.py")))
read, save, java = demo["read"], demo["save"], demo["java"]


def denied(fn):
    try:
        fn()
    except (ValueError, OSError):
        return
    raise AssertionError("Stale direction operation succeeded")


def fingerprints(path):
    return {
        p.name: hashlib.sha256(p.read_bytes()).hexdigest()
        for p in path.iterdir()
        if p.is_file()
    }


def catalog(root):
    img = base64.b64decode(
        "UklGRjgAAABXRUJQVlA4ICwAAACQAQCdASoCAAIAAgA0JaACdLoAA5gA/u8pR8TxdvIb/6MP/xpH/GkfDmAAAA=="
    )
    styles = [
        dict(
            id=f"S{i:02}",
            name="Invented study " + str(i),
            sourcePrompt="paper-cloud-canary",
            sourceGuidance="Keep for the private table",
            suggestedTags=["paper"],
            proposedRole="study",
            directionNote="Do not attach",
            reference=f"refs/{i}.webp" if i <= 2 else None,
        )
        for i in range(1, 34)
    ]
    data = dict(
        schema="tomoe.style-input.v1",
        release="private-reference-only",
        approvedForProvider=False,
        styles=styles,
    )
    z = root / "invented.zip"
    with zipfile.ZipFile(z, "w") as f:
        f.writestr("styles.json", json.dumps(data))
        f.writestr("source-notes.txt", "private-notes-canary")
        for i in (1, 2):
            f.writestr(f"refs/{i}.webp", img)
    assert not import_catalogue(z, root)["approvedForProvider"]
    assert import_catalogue(root / "private-catalogue", root) == data
    with zipfile.ZipFile(z, "a") as f:
        f.writestr("../outside", "invented")
    denied(lambda: import_catalogue(z, root))
    assert not (root.parent / "outside").exists()


def run(root):
    demo["bind"](root)
    catalog(root)
    java("build", root, root / "frames")
    java("release", root, root / "one")
    graph = read(root / "frames/sequence.json")
    assert [len(graph["cuts"][k]["frames"]) for k in ("A", "B")] == [672, 768]
    for k, c in graph["cuts"].items():
        assert len(c["shots"]) == 5 and all(
            a["end"] == b["start"] for a, b in zip(c["shots"], c["shots"][1:])
        )
        assert c["frames"][c["clue"]]["observations"]["Safe"] == [5, 0, 5, 0, 0]
        assert c["frames"][c["clue"]]["observations"]["Sightline post"][2] == 0
        assert c["coverage"]["frames"] == c["shots"][-1]["end"]
        assert (
            c["styleMetrics"]["Painted Film"]["pixels"]
            == c["styleMetrics"]["Dark Seinen"]["pixels"]
        )
        assert not any(f["mode"] == "Safe" for f in c["findings"])
    assert set(fingerprints(root / "one")) == {"index.html", "shot.json", "clue.png"}
    allowed = (root / "one/shot.json").read_text() + (
        root / "one/index.html"
    ).read_text()
    assert all(
        x not in allowed
        for x in [
            "paper-cloud-canary",
            "private-notes-canary",
            "Vale",
            "Oren",
            "cobalt-sparrow",
            "grant.json",
            "workfiles",
            "pS2",
            "loan",
        ]
    )
    binding = read(root / "binding.json")
    choice = dict(
        edition=binding["edition"],
        cut="A",
        shot="03",
        mark="Far mark",
        treatment="Dark Seinen",
        reason="Study the accidental reveal",
    )
    java("revise", root, root / "selected", choice)
    chosen = read(root / "selected/014-handoff.json")["cuts"]["A"][2]
    assert (
        chosen["middleMark"] == "Far mark"
        and chosen["status"] == "selected"
        and chosen["findings"]
    )
    denied(
        lambda: java(
            "revise", root, root / "expired-choice", dict(choice, edition="stale")
        )
    )
    src = root / binding["screenplay"]
    book = src / "visual/book.json"
    original = read(book)
    save(book, dict(original, unusedAuthorNote="unrelated-canary"))
    java("release", root, root / "two")
    assert fingerprints(root / "one") == fingerprints(root / "two")
    java("build", root, root / "again")
    assert fingerprints(root / "frames") == fingerprints(root / "again")

    def refuse(change, restore):
        change()
        denied(lambda: java("release", root, root / "blocked"))
        assert not (root / "blocked").exists()
        restore()

    def altered(path, update):
        previous = path.read_bytes()
        value = read(path)
        update(value)
        refuse(lambda: save(path, value), lambda: path.write_bytes(previous))

    altered(src / "approvals.json", lambda d: d["A"]["blocks"].pop("red"))
    altered(
        src / "visual/history.json", lambda d: d["releases"]["midnight"].pop("swatch")
    )
    altered(
        root / "shot-approval.json",
        lambda d: d.update(studioNonce="different synthetic instance"),
    )
    altered(root / "shot-approval.json", lambda d: d.update(shot="B-03"))
    altered(root / "season.json", lambda d: d.update(fovScale=1.12))
    grant = root / binding["studioGrant"]
    altered(grant, lambda d: d.update(profile="director"))
    draft = src / "draft.screenplay"
    old = draft.read_bytes()
    refuse(
        lambda: draft.write_bytes(old.replace(b"A fold of red", b"A fold of blue")),
        lambda: draft.write_bytes(old),
    )
    grant.unlink()
    denied(lambda: java("release", root, root / "revoked"))
    assert not (root / "revoked").exists()


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        run(Path(tmp))
    print("Direction regressions passed.")
