"""Run only on independently generated invented fixtures."""

import os
from unittest.mock import patch
from pathlib import Path
import runpy
import sqlite3
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import shlex

here = Path(__file__).resolve().parent
demo = runpy.run_path(str(here / "assistant-demo.py"))
tests = runpy.run_path(str(here / "assistant-check.py"))
read, save, digest = demo["read"], demo["save"], demo["digest"]
bare = runpy.run_path(str(here / "mcp-client.py"))["session"]


def refused(base):
    res = subprocess.run(
        tests["arguments"](base, "author"), input=b"", capture_output=True
    )
    assert res.returncode and not res.stdout and b"refused" in res.stderr


def one_scene(base, java, jar, passage, foreign):
    # Create an independent, disposable one-item projection from an explicitly resolved source.
    # Import only its selected wording and an invented label, no original graph or project catalog.
    pkg = base / "Scene.scriv"
    item = pkg / "Files/Data/scene"
    item.mkdir(parents=True)
    xml = ET.fromstring(
        '<ScrivenerProject Version="2.0"><Binder><BinderItem UUID="draft" Type="DraftFolder"><Title>Draft</Title><Children><BinderItem UUID="scene" Type="Text"><Title>Selected scene</Title></BinderItem></Children></BinderItem></Binder></ScrivenerProject>'
    )
    ET.ElementTree(xml).write(pkg / "Scene.scrivx", encoding="utf-8")
    (item / "content.txt").write_text(passage)
    db = base / "scene.sqlite"
    for args in (
        ["init", db, "--universe", "Invented selection"],
        ["add", db, "Scene", pkg],
    ):
        subprocess.run(
            [java, "-jar", jar, "archive", *args], check=True, stdout=subprocess.DEVNULL
        )
    with sqlite3.connect(db.as_uri() + "?mode=ro", uri=True) as conn:
        uid = conn.execute("select uuid from archive").fetchone()[0]
    cfg = base / "scene.json"
    save(
        cfg,
        dict(
            archive=db.name,
            sha256=digest(db),
            universe=uid,
            projects={"Scene": "Scene"},
            audience="author",
            capabilities=["status", "search", "passage"],
        ),
    )
    with bare(cfg) as c:
        s = c.call("status")
        assert s["eligibleRevisions"] == 1 and s["projects"] == ["Scene"]
        assert set(s["tools"]) == {"status", "search", "passage"}
        for word in ("Reed", "spiral brooch", "red cloak"):
            assert c.call("search", mode="literal", query=word)["matches"]["total"] == 0
        c.denied("graph", operation="lookup", text="Reed")
        c.denied("passage", reference=foreign)
        found = c.call("search", mode="literal", query="Nia told the guard")["matches"]
        assert found["total"] == 1
        p = c.call("passage", reference=found["rows"][0]["reference"], neighbors=2)
        assert p["text"] == passage and p["first"] == p["last"] == 1


with tempfile.TemporaryDirectory(prefix="Tomoe assistant spaces ") as tmp:
    parent = Path(tmp).resolve()
    first = demo["prepare"](parent)
    second = demo["prepare"](parent)
    tests["check"](first)
    a, b = (read(x / "answer-key.json") for x in (first, second))
    assert all(
        a[k]["value"] != b[k]["value"] and a[k]["source"] != b[k]["source"] for k in a
    )
    for base in (first, second):
        # The documented stdio command vector and the quoted --mcp-command recipe agree.
        for role in ("author", "director"):
            assert shlex.split((base / (role + "-upstream.txt")).read_text()) == tests[
                "arguments"
            ](base, role)
    # Interchanging the two published tunnel recipes cannot select the other audience.
    recipe = second / "director-upstream.txt"
    original = recipe.read_bytes()
    recipe.write_bytes((second / "author-upstream.txt").read_bytes())
    try:
        demo["checked_arguments"](second, "director")
    except ValueError:
        pass
    else:
        raise AssertionError("Swapped tunnel registration accepted")
    recipe.write_bytes(original)
    with tests["session"](first, "author") as c:
        ref, unused = tests["detail"](c.call, c.call("status"), "ticket", a["ticket"])
        match = c.call("search", mode="literal", query="I saw the keeper cross")[
            "matches"
        ]["rows"][0]
        testimony = c.call("passage", reference=match["reference"])["text"]
    with tests["session"](second, "author") as c:
        c.denied("passage", reference=ref)
        tests["detail"](c.call, c.call("status"), "ticket", b["ticket"])
    binding = read(first / "author-binding.json")
    previous = Path.cwd()
    try:
        with (
            patch.dict(os.environ, {"CONTROL_PLANE_API_KEY": "dummy-runtime-secret"}),
            patch("os.execve") as execute,
        ):
            sealed = first / "author-binding.json"
            demo["serve"](sealed, digest(sealed))
            program, argv, env = execute.call_args.args
            assert (
                program == binding["java"]
                and env == {}
                and "dummy-runtime-secret" not in str(argv)
            )
    finally:
        os.chdir(previous)
    profile = Path(binding["profile"])
    cfg = read(profile)
    for invalid in (None, "mismatch.json"):
        alt = cfg.copy()
        if invalid:
            save(
                profile.parent / invalid,
                dict(jar="wrong.jar", definition="wrong.vocab"),
            )
            alt["tokenizer"] = invalid
        else:
            alt.pop("tokenizer", None)
        test = profile.parent / "tokenizer-test.json"
        save(test, alt)
        with bare(test) as c:
            assert "context" not in c.call("status")["tools"]
            c.denied("context", query="guard", tokens=2000)
            s = c.call("search", query="guard")["matches"]
            assert c.call("passage", reference=s["rows"][0]["reference"])["text"]
    static = (first / "one-scene-packet.md").read_bytes()
    assert (
        static == (profile.parent / "Witness/single/F.md").read_bytes()
        and b"D001" in static
    )
    assert all(
        w not in static
        for w in (b"R016", b"Reed", b"spiral brooch", b"Keep the face obscured")
    )
    one_scene(parent, binding["java"], binding["jar"], testimony, match["reference"])
    # A changed snapshot in an open process and swapped launch inputs fail separately from restart.
    db = profile.parent / "snapshot.sqlite"
    with tests["session"](first, "author") as c:
        old = c.call("search", query="cloak")["matches"]["rows"][0]["reference"]
        with db.open("ab") as f:
            f.write(b"changed invented snapshot")
        c.denied("passage", reference=old)
    refused(first)
    second_profile = Path(read(second / "author-binding.json")["profile"])
    second_profile.write_bytes(second_profile.with_name("director.json").read_bytes())
    refused(second)
print(
    "Rebuild, changed snapshot, scope, packet, tokenizer, and launch-binding checks passed."
)
