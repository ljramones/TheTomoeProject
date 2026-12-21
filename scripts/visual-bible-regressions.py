"""Exercise the packaged, offline visual workflow using only invented disposable data."""

import html
import json
from pathlib import Path
import runpy
import sqlite3
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
demo = runpy.run_path(str(HERE / "visual-bible-demo.py"))
session = runpy.run_path(str(HERE / "mcp-client.py"))["session"]
save, digest = demo["save"], demo["digest"]


def read(p):
    return json.loads(p.read_text())


def bundle(path):
    return {p.name: p.read_bytes() for p in path.iterdir()}


def check(parent):
    base = demo["build"](parent / "Étude for ferry")

    def call(op, *args, ok=True):
        p = subprocess.run(
            [
                "java",
                "-jar",
                str(demo["JAR"]),
                "visual",
                op,
                str(base),
                *map(str, args),
            ],
            cwd=parent,
            capture_output=True,
            text=True,
            timeout=40,
        )
        assert p.returncode == (0 if ok else 2), (op, p.stderr)
        return p.stdout.strip()

    def new(design, approve=False):
        path = base / "proposal.json"
        save(path, design)
        ref = call("propose", path)
        if approve:
            call("approve", ref)
        return ref

    def render(name, scene="midnight", policy="illustrated"):
        call("director", scene, policy, name)
        return read(base / name / "scene.json")

    def design(id):
        return read(base / "decisions" / (id + ".json"))

    def appearances(card):
        return {d["appearance"] for d in card["designs"]}

    rich = bundle(base / "director")
    minimal = bundle(base / "minimal")
    author = bundle(base / "author")
    family = design("family")["evidence"][0]
    assert family == json.loads(call("cite", family["ref"]))
    with session(base / "scope.json") as client:
        inventory = client.request("tools/list")["result"]["tools"]
        assert {t["name"] for t in inventory} == {
            "tomoe_status",
            "tomoe_search",
            "tomoe_graph",
            "tomoe_passage",
        }
        matches = client.call("search", query=family["quote"], mode="literal")[
            "matches"
        ]["rows"]
        handle = matches[0]["reference"]
        assert family["quote"] in client.call("passage", reference=handle)["text"]
    with session(base / "scope.json") as client:
        client.denied("passage", reference=handle)
    assert handle not in (base / "history.json").read_text()
    assert (
        html.escape(family["quote"], quote=False)
        in (base / "author/notes.html").read_text()
    )
    assert (
        '"occurrence": "' + family["occurrence"] + '"'
        in (base / "author/manifest.json").read_text()
    )
    with session(base / "director-scope.json") as c:
        assert {t["name"] for t in c.request("tools/list")["result"]["tools"]} == {
            "tomoe_status",
            "tomoe_narrative",
        }
        assert (
            c.call("narrative")["approved"]
            == [minimal["scene.txt"].decode().strip()]
            == ["Keep the face obscured."]
        )
        c.denied("review", review="Witness")
    assert set(minimal) == {"index.html", "scene.txt", "scene.json", "book.css"}
    expected = {"Hooded silhouette", "Oxide red wool", "Ferry deck and landing"}
    rich_card = json.loads(rich["scene.json"])
    assert appearances(rich_card) == expected
    for d in rich_card["designs"]:
        for k in ("appearance", "designRevision"):
            assert all(d[k].encode() in rich[f] for f in ("index.html", "scene.txt"))
        if "image" in d:
            assert d["image"] in rich
    safe_bytes = b"".join(rich.values()) + " ".join(rich).encode()
    for hidden in (
        "Vale",
        "Nia",
        "cobalt-sparrow",
        "private-face-study",
        "PRIVATE-PORTRAIT-NOTE",
        family["ref"],
        family["occurrence"],
        str(base),
        "notes.html",
        "manifest.json",
        "ScreenA",
        "pS6",
    ):
        assert hidden.encode() not in safe_bytes
    assert not any(n.endswith(".png") for n in rich)
    art = base / "artwork/private-face-study.png"
    orig_art = art.read_bytes()
    assert b"PRIVATE-PORTRAIT-NOTE" in orig_art
    face = render("confirmed", "reveal")["designs"][0]["image"]
    clean = (base / "confirmed" / face).read_bytes()
    assert (
        clean.startswith(b"\x89PNG")
        and b"PRIVATE-PORTRAIT-NOTE" not in clean
        and clean != orig_art
    )
    call("director", "alternate", "illustrated", "cut", ok=False)
    assert not (base / "cut").exists()
    call("director", "midnight", "illustrated", "director", ok=False)
    book = read(base / "book.json")
    midnight = book["scenes"][0]
    midnight["uses"].append("face")
    save(base / "book.json", book)
    call("release", "face@1", "midnight", ok=False)
    art.write_bytes(orig_art + b"changed")
    assert "face@1" in json.loads(call("validate"))["review"]
    assert not render("changed-portrait", "reveal")["designs"]
    render("unchanged")
    assert bundle(base / "unchanged") == rich
    art.write_bytes(orig_art)
    for vis in ("visible", "reflected"):
        r = new(dict(design("clasp"), visibility=vis))
        assert "identifying mark" in json.loads(call("impact", r))["warning"]
        call("approve", r, ok=False)
    assert not json.loads(call("impact", "clasp@1"))["warning"]
    for file in ("../image.png", "file.svg", "https://invalid.test/art.png"):
        d = design("face")
        d["asset"]["file"] = file
        save(base / "bad.json", d)
        call("propose", base / "bad.json", ok=False)
    d = design("face")
    d["asset"]["uses"] = ["colour-study"]
    ref = new(d, True)
    call("release", ref, "reveal", ok=False)
    assert not render("colour-study", "reveal")["designs"]
    call("approve", "face@1")
    call("release", "face@1", "reveal")
    call("propose", base / "colour-change.json")
    impact = json.loads(call("impact", "swatch@2"))
    assert (
        impact["before"]["hex"] != impact["after"]["hex"]
        and len(impact["scenes"]) >= 3
        and impact["sheets"] == ["The red cloak"]
    )
    render("proposal-only")
    assert bundle(base / "proposal-only") == rich
    call("approve", "swatch@2")
    assert len(render("approval-only")["designs"]) == 2
    call("release", "swatch@2", "midnight")
    assert "Madder red wool" in appearances(render("warmer"))
    call("withdraw", "swatch", "midnight")
    assert len(render("withdrawn")["designs"]) == 2
    call("approve", "swatch@1")
    call("release", "swatch@1", "midnight")
    render("rollback")
    assert bundle(base / "rollback") == rich
    blue = dict(design("swatch"), hex="#203F97", value="Blue wool")
    call("approve", new(blue), ok=False)
    call("approve", new(dict(blue, adaptation=True)), ok=False)
    new(
        dict(
            blue,
            adaptation=True,
            reason="The blue dye is a deliberate departure for this adaptation.",
        ),
        True,
    )
    call("approve", "swatch@1")
    call("release", "swatch@1", "midnight")
    midnight["uses"].append("competitor")
    save(base / "book.json", book)
    new(dict(design("swatch"), id="competitor", value="Rust red wool"), True)
    assert "Oxide red wool" not in appearances(render("conflict"))
    call("author", "compare")
    assert "Equally applicable" in (base / "compare/index.html").read_text()
    assert "Age unreadable under the hood" in (base / "compare/index.html").read_text()
    assert "Older appearance on return" not in (base / "compare/index.html").read_text()
    assert (
        "Older appearance on return" in (base / "compare/scene-later.html").read_text()
    )
    # Safe screen wording gets an independent scope even for a question or transient state.
    for id, feature, value in (
        ("wet-hem", "question", "Should the lower hem touch the water?"),
        ("folds", "state", "Keep the cloth folded over the rail."),
    ):
        new(
            dict(
                id=id,
                universe=book["universe"],
                sheet="cloak",
                feature=feature,
                layer="permission",
                value=value,
                rationale="Invented director wording checked for the crossing.",
            ),
            True,
        )
        midnight["uses"].append(id)
    save(base / "book.json", book)
    call("release", "wet-hem@1", "midnight")
    call("release", "folds@1", "midnight")
    card = render("safe-questions")
    assert card["questions"][0]["question"] == "Should the lower hem touch the water?"
    state = next(v for v in card["designs"] if "state" in v)
    assert state["state"] == "Keep the cloth folded over the rail."
    for item in (card["questions"][0], state):
        for file in ("scene.txt", "index.html"):
            assert (
                item["designRevision"] in (base / "safe-questions" / file).read_text()
            )
    call("withdraw", "folds", "midnight")
    call("withdraw", "wet-hem", "midnight")
    midnight["uses"].remove("competitor")
    save(base / "book.json", book)
    call("replay", base / "author/manifest.json", "reproduced")
    assert bundle(base / "reproduced") == author
    d = dict(design("swatch"), universe="another")
    save(base / "bad.json", d)
    call("propose", base / "bad.json", ok=False)
    call("revoke", "family")
    assert "Oxide red wool" not in appearances(render("dependency-removed"))
    call("approve", "family@1")
    db = base / "snapshot.sqlite"
    source_bytes = db.read_bytes()
    scope = read(base / "scope.json")

    def pin():
        scope["sha256"] = digest(db)
        save(base / "scope.json", scope)

    def restore():
        db.write_bytes(source_bytes)
        pin()

    # A planning document changes; an added research label makes the competing proposal explicit.
    with sqlite3.connect(db) as con:
        occurrence, payload = con.execute(
            "select occurrence,payload from current_file where title='B3'"
        ).fetchone()
        con.execute("insert into label values(?,'research')", (occurrence,))
        con.execute(
            "update paragraph set raw='The cloak should be blue.',folded='the cloak should be blue.' where payload=?",
            (payload,),
        )
    call("validate", ok=False)
    pin()
    hit = json.loads(call("find", "should be blue"))[0]
    assert {"research", "planning"} <= set(hit["labels"]) and hit[
        "quote"
    ] == "The cloak should be blue."
    render("hidden-change")
    render("hidden-minimal", policy="minimal")
    assert (
        bundle(base / "hidden-change") == rich
        and bundle(base / "hidden-minimal") == minimal
    )
    restore()
    with sqlite3.connect(db) as con:
        con.execute(
            "update paragraph set raw=? where payload=(select payload from current_file where title='B3') and n=1",
            (family["quote"],),
        )
        con.execute(
            "update paragraph set raw='The colour was not recorded.' where payload=(select payload from current_file where occurrence=?) and n=1",
            (family["occurrence"],),
        )
    pin()
    issues = json.loads(call("validate"))
    assert {"family@1", "swatch@1"} <= set(issues["review"]) and "swatch" in issues[
        "releasesNeedingReview"
    ]["midnight"]
    assert json.loads(call("cite", family["ref"]))["quote"] != family["quote"]
    assert appearances(render("source-changed")) == expected - {"Oxide red wool"}
    with sqlite3.connect(db) as con:
        con.execute(
            "update occurrence set present=0 where id=?", (family["occurrence"],)
        )
    pin()
    call("cite", family["ref"], ok=False)
    assert "swatch@1" in json.loads(call("validate"))["review"]
    restore()
    target = design("silhouette")["identityDecision"]
    with sqlite3.connect(db) as con:
        con.execute(
            "insert into graph_decision(action,a,b,ref,detail,arm) select 'undo',a,b,ref,?,arm from graph_decision where id=?",
            (json.dumps({"target": target}), target),
        )
    pin()
    assert "silhouette@1" in json.loads(call("validate"))["review"]
    assert appearances(render("identity-reversed")) == expected - {"Hooded silhouette"}
    restore()
    with sqlite3.connect(db) as con:
        con.execute("""update narrative_change set body=json_set(body,'$.status','proposed') where
            body->>'$.type'='intent' and body->>'$.beat'='S2' and exists
            (select 1 from json_each(body,'$.signals') s where s.value->>'$.view'='director')""")
    pin()
    assert not render("permission-reversed")["designs"]
    assert not read(base / "permission-reversed/scene.json")["framing"]
    assert bundle(base / "author") == author and bundle(base / "director") == rich
    restore()
    assert not any(
        Path(str(db) + suffix).exists() for suffix in ("-wal", "-shm", "-journal")
    )


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        check(Path(tmp).resolve())
    print("Visual book packaged checks passed.")
