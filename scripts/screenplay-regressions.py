"""Offline packaged regression using disposable invented material. Never selects a user's project."""

from pathlib import Path
import copy
import hashlib
import runpy
import sqlite3
import subprocess
import sys
import tempfile

from screenplay.clock import interval, scene_intervals, total
from screenplay.model import parse, schedule, digest
from screenplay.views import clockline

HERE = Path(__file__).resolve().parent
h = runpy.run_path(str(HERE / "screenplay-demo.py"))
read, save, build = h["read"], h["save"], h["build"]


def clocks():
    action = dict(text="Hold", cue="action")
    speech = dict(text="Stay here now", cue="NIA")
    held = interval(action, dict(seconds=5), 60)
    talk = interval(speech, {}, 60)
    assert held == [5, 5] and talk == [3, 3]
    assert interval(speech, dict(seconds=5), 60) == held
    assert interval(speech, dict(seconds=5, pause=2), 60) == [7, 7]
    assert interval(
        action, dict(override=7, reason="Hold until the cup stops"), 60
    ) == [7, 7]
    assert interval(action, dict(measured=6, reading="table reading"), 60) == [6, 6]
    for timing in [dict(override=1), dict(seconds=[3, 1]), dict(measured=4)]:
        try:
            interval(action, timing, 60)
        except ValueError:
            pass
        else:
            raise AssertionError("Unjustified or invalid timing")
    overlapping = [
        dict(id="hold", cue="action", text="He waits."),
        dict(id="bell", cue="sound", text="A bell rings."),
    ]
    timing = {"hold": {"seconds": 5}, "bell": {"seconds": 3, "over": "hold"}}
    assert scene_intervals(overlapping, timing, 60)[1] == [[5, 5]]
    del timing["bell"]["over"]
    assert scene_intervals(overlapping, timing, 60)[1] == [[5, 5], [3, 3]]
    rows = [dict(kind="scripted", id="one", intervals=[held, talk])]
    assert "exact fit" in clockline(total(rows, 8))
    assert "00:01 overrun" in clockline(total(rows, 7))
    rows[0]["intervals"].extend([[1, 3], None])
    c = total(rows, 20)
    assert (
        c["balance"] == [9, 11]
        and c["unknown"] == ["one"]
        and "provisional" in clockline(c)
    )


def bundle(p):
    return {f.name: f.read_bytes() for f in p.iterdir() if f.is_file()}


def check_project(root):
    script = root / "draft.screenplay"
    original = script.read_text()
    cfg = read(root / "plan.json")
    start = (root / "current").resolve()
    safe = bundle(root / "handoff")

    def manifest():
        return read(root / "current/manifest.json")

    def public():
        return read(root / "handoff/scene.json")

    def clean():
        return save(root / "plan.json", cfg)

    def edit(text):
        script.write_text(text)
        build(root, "A")
        return manifest()

    def required(d):
        return [
            f
            for f in d["assessment"]["cuts"]["A"]["effects"]
            if f["kind"] == "required"
        ]

    assert build(root, "A") == start.name and bundle(root / "handoff") == safe
    assert (start / "author/index.html").read_text().count(
        '<article class="scene"'
    ) == 3
    assert [manifest()["board"][k]["1"]["clock"]["known"] for k in ("A", "B")] == [
        [890, 890],
        [877, 877],
    ]
    assert [
        manifest()["board"][k]["2"]["clock"]["totals"]["scripted"] for k in ("A", "B")
    ] == [[17, 17], [34, 34]]
    assert (
        sum(
            b["text"] == "I saw the keeper cross."
            for ep in manifest()["board"]["B"].values()
            for r in ep["rows"]
            for b in r["blocks"]
        )
        == 1
    )
    assert not any(
        f["decision"] == "dS4" and f["kind"] == "required"
        for f in manifest()["assessment"]["cuts"]["B"]["effects"]
    )
    assert all(
        bad not in b" ".join([*safe.values(), str(list(safe)).encode()])
        for bad in [
            b"Vale",
            b"cobalt-sparrow",
            b"author/",
            b"pS6",
            b"o-028",
            b"firstDraft",
            str(root).encode(),
        ]
    )
    assert public()["context"]["continuity"] == ["Keep the face obscured."]
    assert {r["swatch"] for r in public()["references"] if "swatch" in r} == {"#A45248"}
    assert any(r.get("swatch") == "#88483F" for r in manifest()["original"]["designs"])

    def with_order(old, new):
        return original.replace(old, new, 1)

    d = edit(with_order(" pS1=dusk pS2=", " pS2="))
    assert (
        any(f["decision"] == "dS2" for f in required(d))
        and "The PASSENGER" in (root / "author/index.html").read_text()
    )
    d = edit(
        original.replace(" pS3=account credits=end", " credits=end", 1).replace(
            "@ A 2 pS4=dawn", "@ A 2 pS4=dawn pS3=account"
        )
    )
    assert any(f["decision"] == "dS4" for f in required(d))
    d = edit(
        with_order("@ A 2 pS4=dawn pS5=loan pS6=reveal", "@ A 2 pS4=dawn pS5=loan")
    )
    assert "Identity remains unconfirmed" in (root / "author/compare.html").read_text()
    after_loan = d["assessment"]["cuts"]["A"]["signals"]
    assert any("lent" in row["text"] for row in after_loan["audience"]["rows"])
    assert not any(row["basis"] == "confirm" for row in after_loan["first"]["rows"])
    d = edit(
        original.replace(" pS2=crossing", " pS6=reveal pS2=crossing", 1).replace(
            "@ A 2 pS4=dawn pS5=loan pS6=reveal", "@ A 2 pS4=dawn pS5=loan"
        )
    )
    assert (
        any("boundary" in f["reason"] for f in required(d))
        and public()["status"] == "withheld"
    )
    d = edit(original.replace("hood | action", "hood | VALE"))
    assert any(
        "Concealed" in w for w in d["reviews"]["hood"]["issues"]
    ) and b"VALE" not in b"".join(bundle(root / "handoff").values())
    d = edit(original.replace("say | NIA", "say | GUARD"))
    assert d["reviews"]["say"]["mode"] == "unassessed" and "Attribution" in str(
        d["reviews"]["say"]["issues"]
    )
    relabel = copy.deepcopy(cfg)
    relabel["blocks"]["say"].update(basis="observed", speaker="GUARD")
    save(root / "plan.json", relabel)
    build(root)
    assert "Attribution review" in str(manifest()["reviews"]["say"])
    clean()
    changed = original.replace("I saw the keeper cross.", "I saw a shape cross.")
    d = edit(changed)
    assert d["reviews"]["say"]["mode"] == "unassessed" and script.read_text() == changed
    build(root, restore=start.name)
    assert script.read_text() == changed and (root / "current").resolve() == start
    script.write_text("broken edit")
    try:
        build(root)
    except ValueError:
        pass
    else:
        raise AssertionError("Invalid edit accepted")
    assert (root / "current").resolve() == start and script.read_text() == "broken edit"
    inserted = original.replace(
        "@ A 1",
        "# whistle | EXT. QUAY — LATER\nwhistle | sound | A long, low note.\n\n@ A 1",
        1,
    )
    d = edit(
        inserted.replace(
            "pS3=account credits=end",
            "pS3=account extra=whistle recap=account credits=end",
            1,
        )
    )
    assert "extra" in d["board"]["A"]["1"]["clock"]["unknown"] and d["board"]["A"]["1"][
        "clock"
    ]["totals"]["scripted"] == [82, 82]
    edit(original)
    rope_edit = original.replace("Nia feels the knock", "Nia hears the knock")
    edit(rope_edit)
    assert not any("Nia hears" in b["text"] for b in public()["blocks"])
    h["review"](root, "rope", False)
    assert not any("Nia hears" in b["text"] for b in public()["blocks"])
    old_grants = read(root / "approvals.json")
    h["review"](root, "rope", True)
    assert any("Nia hears" in b["text"] for b in public()["blocks"])
    clean()
    save(root / "approvals.json", old_grants)
    edit(original)
    grant_file = root / "approvals.json"
    grants = read(grant_file)
    save(grant_file, {})
    build(root, restore=start.name)
    assert public()["status"] == "withheld" and bundle(start / "handoff") == safe
    save(grant_file, grants)
    build(root, "B")
    assert public()["status"] == "withheld"
    build(root, "A")
    visual = root / "visual"
    h["java"]("visual", "withdraw", visual, "swatch", "midnight")
    build(root)
    assert not any("swatch" in d for d in public()["references"])
    assert not any("A fold of red" in b["text"] for b in public()["blocks"])
    h["java"]("visual", "release", visual, "swatch@2", "midnight")
    db = visual / "snapshot.sqlite"
    scope = read(visual / "scope.json")

    def repin():
        scope["sha256"] = hashlib.sha256(db.read_bytes()).hexdigest()
        save(visual / "scope.json", scope)

    # Change the later private identification in the disposable source, outside the midnight release.
    pin = cfg["pins"]["S6"][0]
    with sqlite3.connect(db) as con:
        con.execute(
            "update paragraph set raw='Another passenger identified herself.' where n=1 and payload=(select payload from current_file where occurrence=?)",
            (pin["occurrence"],),
        )
    repin()
    build(root)
    assert (
        not manifest()["assessment"]["current"]["S6"]
        and bundle(root / "handoff") == safe
    )
    # Bind a test-only verbatim block to one exact occurrence; leave identical words elsewhere.
    pin = cfg["pins"]["S2"][0]
    phrase = "The face stayed hidden."
    with sqlite3.connect(db) as con:
        con.execute(
            "update paragraph set raw=?,folded=? where n=1 and payload=(select payload from current_file where title='B3')",
            (pin["quote"], pin["quote"].casefold()),
        )
    repin()
    line = next(line for line in original.splitlines() if line.startswith("hood |"))
    script.write_text(original.replace(line, "hood | action | " + phrase))
    testcfg = copy.deepcopy(cfg)
    _, scenes, cuts = parse(script.read_text())
    block = next(b for b in scenes["crossing"]["blocks"] if b["id"] == "hood")
    testcfg["blocks"]["hood"] = dict(
        mode="verbatim", beat="S2", phrase=phrase, sourceText=phrase
    )
    testcfg["reviewed"]["hood"] = digest(block)
    save(root / "plan.json", testcfg)
    board, _ = schedule(testcfg, scenes, cuts)
    rows = board["A"]["1"]["rows"]
    idx = next(i for i, r in enumerate(rows) if r["id"] == "pS2")
    save(
        grant_file,
        h["grant"](rows[idx], testcfg, read(visual / "madder/scene.json"), idx),
    )
    previous = build(root)
    assert any(b["text"] == phrase for b in public()["blocks"])
    assert manifest()["reviews"]["hood"]["mode"] == "verbatim"
    with sqlite3.connect(db) as con:
        con.execute(
            "update paragraph set raw='A different crossing.' where n=1 and payload=(select payload from current_file where occurrence=?)",
            (pin["occurrence"],),
        )
        assert (
            con.execute(
                "select count(*) from paragraph where raw=?", (pin["quote"],)
            ).fetchone()[0]
            >= 1
        )
    repin()
    build(root)
    assert (
        manifest()["reviews"]["hood"]["mode"] == "unassessed" and not public()["blocks"]
    )
    assert phrase in (root / "editions" / previous / "author/index.html").read_text()
    assert manifest()["config"]["pins"]["S2"][0]["ref"] == pin["ref"]


def mcp(parent):
    fresh = Path(
        subprocess.check_output(
            [sys.executable, "-B", HERE / "mcp-demo.py", "--parent", parent], text=True
        ).strip()
    )
    session = runpy.run_path(str(HERE / "mcp-client.py"))["session"]
    with session(fresh / "author.json") as c:
        names = {r["name"] for r in c.request("tools/list")["result"]["tools"]}
        expected = {
            "tomoe_" + s
            for s in ("status", "search", "graph", "review", "passage", "narrative")
        }
        if "tokenizer" in read(fresh / "author.json"):
            expected.add("tomoe_context")
        assert names == expected
    with session(fresh / "director.json") as c:
        assert c.call("narrative")["approved"] == ["Keep the face obscured."]
        c.denied("review", review="Witness")
    print(f"{len(names)} author tools; restricted director verified.")


if __name__ == "__main__":
    clocks()
    with tempfile.TemporaryDirectory(prefix="Ferry pages été ") as tmp:
        mcp(Path(tmp))
        check_project(h["prepare"](Path(tmp)))
    print("Screenplay regressions passed.")
