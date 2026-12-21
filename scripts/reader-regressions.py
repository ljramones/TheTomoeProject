"""Invented-only packaged acceptance, including cuts inside a shared source paragraph."""

import copy
import json
import os
from pathlib import Path
import runpy
import shlex
import sqlite3
import subprocess
import shutil
import sys
import tempfile
from contextlib import closing
from unittest.mock import patch

scripts = Path(__file__).resolve().parent
sys.path.insert(0, str(scripts / "reader"))
import edition  # noqa: E402
import route  # noqa: E402
from reference import alignment, compare_words, decode, presentation, read_reference  # noqa: E402
from selection import (  # noqa: E402
    archive,
    filehash,
    include_confirmed_punctuation,
    locate,
    signature,
    tokens,
    preview,
)

host = runpy.run_path(str(scripts / "mcp-hosted-regressions.py"))
Client, exchange = host["Client"], host["exchange"]
OUTSIDE = (
    "OUTERLEFT",
    "SHAREDLEFT",
    "SHAREDRIGHT",
    "OUTERRIGHT",
    "NOTESONLY",
    "OTHERDRAFT",
)


def spec(text, date):
    w = tokens(text)
    return dict(
        date=date,
        count=len(w),
        full=signature(w),
        first=signature(w[:32]),
        last=signature(w[-32:]),
    )


def selection(root):
    assert tokens("Ａ__ﬀ e\u0301 ß…") == ["a", "ff", "é", "ss"]

    def body(stem):
        return " ".join(stem + str(i) for i in range(85))

    one = ["Copper Day Café — silver bell. " + body("reed"), "The silver bell stopped"]
    two = [
        "Copper Day returns — exactly.",
        "The silver bell remembered " + body("rope") + " at the quay",
    ]
    specs = [spec(" ".join(x), "Copper Day") for x in (one, two)]
    db = root / "fixture.sqlite"
    con = sqlite3.connect(db)
    con.executescript("""create table archive(universe); insert into archive values ('Invented');
    create table current_file(alias,occurrence,revision,location,access,status,branch,role,payload);
    create table paragraph(payload,n,raw);""")

    def insert(i, text, branch="manuscript", role="primary"):
        loc = json.dumps(
            dict(items=[dict(title="Section " + str(i), key=i)], candidates=[i])
        )
        con.execute(
            "insert into current_file values(?,?,?,?,?,?,?,?,?)",
            (
                "X",
                "original-occ-" + str(i),
                "private-revision-" + str(i),
                loc,
                "readable",
                "extracted",
                branch,
                role,
                i,
            ),
        )
        con.execute("insert into paragraph values(?,?,?)", (i, 1, text))

    for i, t in enumerate(
        [
            "OUTERLEFT " + one[0],
            one[1] + " SHAREDLEFT SHAREDRIGHT " + two[0],
            two[1] + " OUTERRIGHT",
        ],
        1,
    ):
        insert(i, t)
    insert(5, one[0] + " NOTESONLY " + one[1], "research")
    insert(6, " ".join(two) + " OTHERDRAFT", "manuscript", "notes")
    con.commit()

    def fetch():
        return archive(db, filehash(db), "Invented")

    rows = fetch()
    match = locate(rows, specs)
    assert (
        match["counts"] == [1, 1]
        and match["gapTokens"] == 2
        and match["interveningParagraphs"] == 0
    )
    data = edition.release(dict(edition="AABBCCDDEEFF", result=match))
    assert data["chapters"] == [one, two]
    assert (
        match["selections"][0]["parts"][-1]["occurrence"]
        == match["selections"][1]["parts"][0]["occurrence"]
    )
    con.execute("update paragraph set raw='NEWEXCLUDED' where payload=5")
    con.commit()
    assert (
        edition.release(dict(edition=data["edition"], result=locate(fetch(), specs)))
        == data
    )
    con.close()
    dup = copy.deepcopy(rows)
    dup["Y"] = copy.deepcopy(dup["X"])
    assert not locate(dup, specs)["selections"]
    assert not locate(rows, specs[::-1])["selections"]
    changed = copy.deepcopy(rows)
    changed["X"][-1]["text"] = changed["X"][-1]["text"].replace(
        "rope41", "altered word"
    )
    drift = locate(changed, specs)
    assert drift["counts"] == [1, 0] and drift["selections"][1]["match"] == "candidate"
    changed["X"][-1]["barrier"] = True
    assert not locate(changed, specs)["selections"]
    preview(root, match, specs, data["edition"], True)
    clean((root / "preview.html").read_text())
    return data


def clean(output):
    assert all(
        x not in output for x in (*OUTSIDE, "private-revision-", "original-occ-")
    )


def packaged(root, data):
    dataset = root / "edition.json"
    path = root / "lease.json"
    edition.save(dataset, data)
    java = os.environ.get("JAVA_HOME")
    java = str(Path(java) / "bin/java") if java else "java"
    jar = Path(
        os.environ.get("TOMOE_JAR", scripts.parent / "target/tomoe.jar")
    ).resolve()
    cfg = dict(pins=edition.pins([dataset]), supervisor=os.getpid(), generation="trial")

    def client():
        return closing(
            Client(
                path,
                argv=[java, "-jar", str(jar), "reader", "serve", "--lease", str(path)],
            )
        )

    def advertised(c):
        return {t["name"] for t in c.request("tools/list")["result"]["tools"]}

    edition.save(path, cfg)
    with client() as c:
        exchange(c, first=True)
        assert advertised(c) == {"tomoe_status", "tomoe_search", "tomoe_passage"}
        c.denied("context", query="silver")
        old = c.call("status")["chapters"][0]["closing"]["reference"]
    tokenizer = os.environ.get("TOMOE_TEST_TOKENIZER")
    if tokenizer:
        cfg["tokenizer"] = tokenizer
        cfg["pins"].update(edition.pins([Path(tokenizer)]))
    edition.save(path, cfg)
    with client() as c:
        for i in range(20):
            exchange(c, first=i == 0)
            pair = c.call("status")["chapters"]
            assert len(pair) == 2
        names = advertised(c)
        assert ("tomoe_context" in names) == bool(tokenizer)
        for op in ("graph", "narrative", "review", "visual", "screenplay", "anything"):
            c.denied(op)
        c.denied("passage", reference=old)
        c.denied("passage", reference="foreign")
        c.denied("search", query="anything", chapter="foreign")
        c.denied("search", query="bell", cursor="expired")
        for i, row in enumerate(pair):
            for edge, index in (("opening", 0), ("closing", -1)):
                exchange(c)
                v = c.call("passage", reference=row[edge]["reference"])
                assert v["source"] == row["source"]
                original = data["chapters"][i][index]
                assert (
                    original.startswith(v["text"])
                    if edge == "opening"
                    else original.endswith(v["text"])
                )
            ref = row["opening"]["reference"]
            joined = [""] * len(data["chapters"][i])
            while ref:
                v = c.call("passage", reference=ref)
                assert v["source"] == row["source"]
                joined[v["paragraph"] - 1] += v["text"]
                ref = v["next"]
            assert joined == data["chapters"][i]
        search = dict(query="silver bell", limit=1)
        r = c.call("search", **search)
        ref = r["matches"][0]["reference"]
        exchange(c)
        assert "silver bell" in c.call("passage", reference=ref)["text"]
        next_page = c.call("search", **search, offset=r["nextOffset"])
        assert next_page["matches"][0]["reference"] != ref
        assert c.call("search", query="absentcanary")["matches"] == []
        hits = c.call("search", query="bell", chapter=pair[1]["source"])["matches"]
        assert hits and all(x["source"] == pair[1]["source"] for x in hits)
        if tokenizer:
            packet = c.call("context", query="silver bell", tokens=2000)
            assert 0 < packet["tokens"] <= 2000 and all(
                p["source"] in packet["packet"] for p in pair
            )
            assert (
                "BurrToken/" in packet["vocabulary"] and packet["omissions"] is not None
            )
            assert c.call("context", query="silver bell", tokens=1)["tokens"] == 0
            c.denied("context", query="silver", tokens=2001)
        clean(b" ".join(c.wire).decode())
        edition.save(dataset, dict(data, edition="112233445566"))
        c.denied("passage", reference=ref)
        edition.save(dataset, data)
        path.unlink()
        c.denied("status")
    edition.save(path, cfg)
    with client() as c:
        exchange(c, first=True)
        c.denied("passage", reference=ref)


def hosted_trace(root):
    synthetic = root / "synthetic"
    synthetic.mkdir()
    trace = root / "trace"
    trace.mkdir(mode=0o700)
    dataset = synthetic / "edition.json"
    edition.save(dataset, edition.invented())
    lease = synthetic / "lease.json"
    grant = dict(pins=edition.pins([dataset]), supervisor=os.getpid())
    edition.save(lease, grant)
    jar = Path(os.environ.get("TOMOE_JAR", scripts.parent / "target/tomoe.jar")).resolve()
    cmd = ["java", "-Dtomoe.reader.syntheticTrace=" + str(trace), "-jar", str(jar),
           "reader", "serve", "--lease", str(lease)]
    with closing(Client(lease, argv=cmd)) as c:
        exchange(c, first=True)
        assert len(c.request("tools/list")["result"]["tools"]) == 3
        for _ in range(20):
            exchange(c)
            assert len(c.call("status")["chapters"]) == 2
        offer = host["offer"]
        changed = offer | {"_meta": {"privateTraceCanary": "never record this value"}}
        assert c.request("initialize", changed)["error"]["code"] == -32600
        ref = c.call("search", query="copper clock")["matches"][0]["reference"]
        exchange(c)
        assert "copper clock" in c.call("passage", reference=ref)["text"]
        # Failure of the same RPC code at a different validation branch.
        edition.save(lease, grant | {"generation": "revoked"})
        assert c.request("initialize", offer)["error"]["code"] == -32600
    log, = trace.glob("child-*.log")
    assert log.stat().st_mode & 0o777 == 0o600
    rows = log.read_text().splitlines()
    grammar = runpy.run_path(str(scripts / "reader-hosted-trial.py"))["safe_line"]
    assert all(grammar.fullmatch(row) for row in rows)
    assert not grammar.fullmatch(rows[0] + " privateTraceCanary")
    for reason in ("INITIALIZE_ACCEPTED", "COMPATIBLE_REINITIALIZE", "INITIALIZE_AWAITING_NOTIFICATION",
                   "INITIALIZED_NOTIFICATION_MISSING", "INCOMPATIBLE_INITIALIZE changed-_meta",
                   "READER_SCOPE_CHECK_FAILED", "TOOL_COMPLETED", "STREAM_ENDED"):
        assert any(reason in row for row in rows), reason
    assert all(secret not in log.read_text() for secret in
               (ref, "privateTraceCanary", "never record", "copper clock", str(root)))
    # An enabled trace on any other lease location is refused.
    wrong = root / "other"
    wrong.mkdir()
    edition.save(wrong / "edition.json", edition.invented())
    edition.save(wrong / "lease.json", dict(pins=edition.pins([wrong / "edition.json"]), supervisor=os.getpid()))
    stopped = subprocess.run(cmd[:-1] + [str(wrong / "lease.json")], input=b"", capture_output=True)
    assert stopped.returncode == 2 and not stopped.stdout and len(list(trace.iterdir())) == 1


def refused(action):
    try:
        action()
    except (ValueError, FileNotFoundError):
        return
    raise AssertionError("Unverified operation succeeded")


def hosted_boundary_answers(data):
    lines = []
    for ordinal, index in ((1, -1), (2, 0)):
        chapter = data["chapters"][ordinal - 1]
        paragraph = len(chapter) if ordinal == 1 else 1
        lines.extend([f"{data['edition']}-{ordinal}", str(paragraph), chapter[index]])
    return lines + ["verified hosted synthetic"]


def synthetic_receipts(work):
    verify = runpy.run_path(str(scripts / "reader-verify-synthetic.py"))["verify_active"]
    supported = work / "reader-010d"
    diagnostic = work / "reader-010db-trial"
    # Only the control-plane probe and operator TTY are simulated. Exercise the
    # actual edition comparison, confirmation, lease recheck and receipt writer.
    datasets = []
    for root in (supported, diagnostic):
        (root / "route").mkdir(parents=True)
        root.chmod(0o700)
        (root / "synthetic").mkdir()
        edition.save(root / "route/binding.json", {"fixture": root.name})
        data = edition.invented()
        datasets.append(data)
        edition.save(root / "synthetic/edition.json", data)

    def lease(root):
        data = root / "synthetic/edition.json"
        path = root / "synthetic/lease.json"
        edition.save(path, dict(generation="one", pins=edition.pins([data, root / "route/binding.json"])))
        return path

    refused(lambda: verify(work))
    active = lease(diagnostic)
    other = lease(supported)
    refused(lambda: verify(work))
    other.unlink()
    with patch.object(route, "ready") as ready, patch.object(sys.stdin, "isatty", return_value=True):
        with patch("builtins.input", side_effect=hosted_boundary_answers(datasets[0])):
            refused(lambda: verify(work))
        with patch("builtins.input", side_effect=hosted_boundary_answers(datasets[1])[:-1] + ["cancel"]):
            refused(lambda: verify(work))
        answers = iter(hosted_boundary_answers(datasets[1]))

        def restart_at_confirmation(prompt):
            if "Type " in prompt:
                edition.save(active, dict(generation="two"))
            return next(answers)

        with patch("builtins.input", side_effect=restart_at_confirmation):
            refused(lambda: verify(work))
        assert not (diagnostic / "route/trial.json").exists()
        lease(diagnostic)
        with patch("builtins.input", side_effect=hosted_boundary_answers(datasets[1])):
            verify(work)
        ready.assert_called_with(diagnostic)
        proof = edition.load(diagnostic / "route/trial.json")
        assert proof == route.trial_stamp(diagnostic) and proof != route.trial_stamp(supported)
        assert not (supported / "route/trial.json").exists()
        active.unlink()
        lease(supported)
        with patch("builtins.input", side_effect=hosted_boundary_answers(datasets[1])):
            refused(lambda: verify(work))
        assert not (supported / "route/trial.json").exists()
        with patch("builtins.input", side_effect=hosted_boundary_answers(datasets[0])):
            verify(work)
        ready.assert_called_with(supported)
        assert edition.load(supported / "route/trial.json") == route.trial_stamp(supported)


def permissions(root, data):
    # Operator state transitions use only this temporary invented fixture.
    folder = root / "real"
    folder.mkdir()
    r = root / "route"
    r.mkdir()
    edition.save(r / "installed.json", {})
    p = dict(
        edition=data["edition"],
        tools=edition.TOOLS,
        fields=edition.FIELDS,
        pins={},
        inputs={},
        result=dict(
            status="selection required",
            selections=[
                dict(parts=[dict(text=t) for t in chapter])
                for chapter in data["chapters"]
            ],
        ),
    )
    edition.bind_preview(root, p)
    p = edition.load(root / "proposal.json")

    with patch.object(edition, "confirm", lambda *_: None):
        refused(lambda: edition.decision(root, "approve"))
        assert not (folder / "edition.json").exists()
        edition.decision(root, "select")
        edition.decision(root, "approve")
        assert (
            edition.checked_real(root) == p
            and edition.load(folder / "edition.json") == data
        )
        with patch.object(route, "binding", return_value=({"pins": {}}, {})):
            refused(lambda: route.grant(root, "real"))
        edition.save(r / "installed.json", {"replacement": True})
        refused(lambda: edition.checked_real(root))
        edition.save(r / "installed.json", {})
        edition.save(root / "proposal.json", dict(p, fields=["changed"]))
        refused(lambda: edition.checked_real(root))
        route.stop(root, True)
        assert not (folder / "approval.json").exists()


def references(root, data):
    cases = [
        ("a&#xA0;b", "a\u00a0b"),
        ("&#x4b;ite", "Kite"),
        ("&#75;ite&nbsp;紙", "Kite\u00a0紙"),
        ("e&#x301;", "e\u0301"),
        ("風&#x3068;紙", "風と紙"),
        ("&amp;#75;ite", "&#75;ite"),
        (r"\&nbsp;", r"\&nbsp;"),
        (r"\\&nbsp;", "\\\\\u00a0"),
        ("`&nbsp;`", "`&nbsp;`"),
        ("    &#65;", "    &#65;"),
        ("~~~\n&#65;\n~~~", "~~~\n&#65;\n~~~"),
    ]
    for source, expected in cases:
        assert decode(source)[0] == expected
    for literal in (
        "&#x;",
        "&#12",
        "&#xZ;",
        "&#0;",
        "&#xD800;",
        "&#x110000;",
        "&unknown;",
        "&notit;",
    ):
        assert decode(literal) == (literal, [], [])
    mixed, edits, held = decode("`&amp;`\n\nA&#32;kite")
    assert mixed == "`&amp;`\n\nA kite" and len(edits) == len(held) == 1
    assert tokens(decode("e&#x301;")[0]) == tokens("é")
    assert decode("&#x65E5;本語")[0] == "日本語"
    assert compare_words(tokens("six red kites"), tokens("six tan kites"))[
        "differences"
    ]

    for source, visible in [
        (r"*Kites!* and \*stars\*", "Kites! and *stars*"),
        (r"&#42;literal&#42; and \&amp;", "*literal* and &amp;"),
        ("`*code*`", "`*code*`"),
        ("two * three * four", "two * three * four"),
        ("**strong**", "**strong**"),
    ]:
        assert presentation(source, decode(source)[1])[0] == visible

    # The same original paragraph supplies both edges. Only matching punctuation
    # all the way to a paragraph edge may extend the new edition's word cuts.
    def edges(raw, visible, match="verified"):
        start = raw.index("Kite")
        part = dict(order=1, paragraph=1, start=start, stop=start + 4, text="Kite")
        sel = dict(match=match, parts=[part])
        include_confirmed_punctuation(
            [dict(order=1, paragraph=1, text=raw)], sel, visible
        )
        return part["text"]

    assert edges("“Kite.”", "“Kite.”") == "“Kite.”"
    assert edges("Kite!", "Kite?") == "Kite"
    assert edges("Kite.", "Kite...") == "Kite"
    assert edges("Adjacent Kite. Outside", "Kite.") == "Kite"
    assert edges("“Kite.”", "“Kite.”", "candidate") == "Kite"
    blank = "One\n\n\n\nTwo"
    ref_path = root / "invented-blank.md"
    ref_path.write_text(blank)
    ref = read_reference(ref_path, spec(blank, "One"))
    assert alignment(ref, [dict(text=s) for s in ("One", "", "Two")])[
        "paragraphAlignment"
    ]

    work = root / "comparison"
    work.mkdir()
    restore = work / "restore.sqlite"
    shutil.copyfile(root / "fixture.sqlite", restore)
    paths = [work / "one.md", work / "two.md"]
    chapters = ["\n\n".join(chapter) for chapter in data["chapters"]]
    paths[0].write_bytes(chapters[0].replace("Copper", "&#67;opper").encode())
    paths[1].write_bytes(chapters[1].replace(" rope41", "&#xA0;&#x72;ope41").encode())

    def manifest():
        specs = [spec(p.read_text(), "Copper Day") for p in paths]
        edition.save(
            work / "input.json",
            dict(snapshot=filehash(restore), universe="Invented", chapters=specs),
        )
        return specs

    manifest()

    with (
        patch.object(edition, "tools_and_pins", return_value=(edition.TOOLS, {}, None)),
        patch.object(edition, "confirm", lambda *_: None),
    ):
        edition.prepare(work, paths)
        prop = edition.proposal(work)
        assert prop["result"]["status"] == "verified"
        assert edition.release(prop)["chapters"] == data["chapters"]
        a, b = prop["result"]["selections"]
        assert a["comparison"]["original"]["firstAnchorEqual"] is False
        assert (
            b["comparison"]["decoded"]["firstAnchorEqual"]
            and b["comparison"]["decoded"]["lastAnchorEqual"]
        )
        assert (
            b["comparison"]["original"]["count"] == b["comparison"]["archiveCount"] + 2
        )
        assert (
            b["comparison"]["decoded"]["equal"]
            and b["comparison"]["decoded"]["fullSignatureEqual"]
        )
        assert b["comparison"]["paragraphAlignment"] and b["anchorCounts"] == [1, 1]
        source = paths[1].read_bytes()
        parts = b["parts"]
        paths[1].write_bytes(source.replace(b" rope43 rope44", b""))
        omitted = read_reference(paths[1], manifest()[1])
        check = alignment(omitted, parts)["decoded"]
        assert (
            not check["equal"]
            and check["firstAnchorEqual"]
            and check["lastAnchorEqual"]
        )
        assert [(op, m - k) for op, _, _, k, m in check["differences"]] == [
            ("insert", 2)
        ]
        rows = archive(restore, filehash(restore), "Invented")
        corrected = [a["comparison"]["decodedSpec"], b["comparison"]["decodedSpec"]]
        assert not locate({**rows, "duplicate": rows["X"]}, corrected)["selections"]

        paths[1].write_bytes(source.replace(b"exactly.", b"exactly!"))
        manifest()
        edition.prepare(work, paths)
        prop = edition.proposal(work)
        c = prop["result"]["selections"][1]["comparison"]
        assert c["decoded"]["equal"] and c["paragraphAlignment"]
        assert any(x["kind"] == "punctuation or markup" for x in c["characterChanges"])
        assert prop["result"]["status"] == "selection required"
        refused(lambda: edition.decision(work, "approve"))
        edition.decision(work, "select")
        old = edition.load(work / "real/selection.json")
        (work / "route").mkdir()
        edition.save(work / "route/installed.json", {})
        edition.decision(work, "approve")
        assert edition.checked_real(work) == prop
        paths[1].write_bytes(source)
        refused(lambda: edition.checked_real(work))  # punctuation-only byte change
        paths[1].write_bytes(source.replace(b"exactly.", b"exactly!"))
        edition.prepare(work, paths)
        assert not (work / "real/approval.json").exists()
        edition.save(work / "real/selection.json", old)
        refused(lambda: edition.decision(work, "approve"))
        refused(lambda: edition.checked_real(work))
        paths[1].write_bytes(source.replace(b"ope41", b"iver"))
        refused(lambda: edition.prepare(work, paths))  # legacy full signature
        manifest()
        edition.prepare(work, paths)
        c = edition.proposal(work)["result"]["selections"][1]["comparison"]["decoded"]
        assert c["count"] == len(tokens(chapters[1])) and not c["equal"]
        assert c["firstAnchorEqual"] and c["lastAnchorEqual"]
        paths[1].write_bytes(source.replace(b"\n\n", b" "))
        manifest()
        edition.prepare(work, paths)
        prop = edition.proposal(work)
        assert not prop["result"]["selections"][1]["comparison"]["paragraphAlignment"]
        assert prop["result"]["status"] == "selection required"
        edition.decision(work, "select")
        edition.decision(work, "approve")
        with sqlite3.connect(restore) as db:
            db.execute(
                "update current_file set revision='invented-new-revision' where payload=1"
            )
        refused(lambda: edition.checked_real(work))


def scoped_install(root, data):
    # Build the actual binding against a disposable invented archive. Exercise the
    # YAML upstream locally without calling the credential helper or tunnel daemon.
    work = root / "reader-010d"
    work.mkdir(mode=0o700)
    restore = work / "restore.sqlite"
    shutil.copyfile(root / "fixture.sqlite", restore)
    specs = [spec(" ".join(chapter), "Copper Day") for chapter in data["chapters"]]
    edition.save(
        work / "input.json",
        dict(snapshot=filehash(restore), universe="Invented", chapters=specs),
    )
    originals = [work / "first.md", work / "second.md"]
    for path, chapter in zip(originals, data["chapters"]):
        path.write_text("\n\n".join(chapter))
    edition.prepare(work, originals)
    prop = edition.proposal(work)
    clean((work / "preview.html").read_text())
    assert prop["result"]["status"] == "verified"
    assert not (work / "real/edition.json").exists()
    with (
        patch.object(route, "confirm", lambda *_: None),
        patch(
            "builtins.input",
            side_effect=["tunnel_" + "a" * 32, "org-invented", "ws-invented"],
        ),
    ):
        route.bind(work)
    trial, _ = route.grant(work, "synthetic")
    assert str(work / "real/edition.json") not in trial["pins"]
    with patch.object(edition, "confirm", lambda *_: None):
        edition.decision(work, "approve")
    refused(lambda: route.grant(work, "real"))
    synthetic_lease = work / "synthetic/lease.json"
    edition.save(synthetic_lease, trial)
    answers = hosted_boundary_answers(edition.load(work / "synthetic/edition.json"))
    with (patch.object(route, "ready"), patch.object(sys.stdin, "isatty", return_value=True),
          patch("builtins.input", side_effect=answers)):
        runpy.run_path(str(scripts / "reader-verify-synthetic.py"))["verify_active"](root)
    synthetic_lease.unlink()
    # Exercise the real grant's receipt comparison with disposable editions.
    receipt = work / "route/trial.json"
    supported_stamp = edition.load(receipt)
    for field in ("binding", "synthetic"):
        edition.save(receipt, supported_stamp | {field: edition.digest(edition.invented())})
        refused(lambda: route.grant(work, "real"))
    edition.save(receipt, supported_stamp)
    grant, monitored = route.grant(work, "real")
    assert all(
        str(p) in monitored and str(p) not in grant["pins"]
        for p in [restore, *originals]
    )
    assert str(work / "proposal.json") not in grant["pins"]
    lease = work / "real/lease.json"
    edition.save(lease, grant)
    profile = work / "route/profiles/reader-real.yaml"
    command = next(
        line.split("command: ", 1)[1]
        for line in profile.read_text().splitlines()
        if "command: " in line
    )
    with closing(Client(lease, argv=shlex.split(json.loads(command)))) as c:
        exchange(c, first=True)
        status = c.call("status")
        assert (
            c.call("passage", reference=status["chapters"][0]["closing"]["reference"])[
                "text"
            ]
            == data["chapters"][0][-1]
        )
        sealed_profile = profile.read_bytes()
        profile.write_bytes(sealed_profile + b"\n# changed\n")
        c.denied("status")
        profile.write_bytes(sealed_profile)
        assert len(c.call("status")["chapters"]) == 2
        route.stop(work)
        c.denied("status")
    assert not lease.exists()
    assert (work / "real/approval.json").is_file() and receipt.is_file()
    route.stop(work, True)
    assert not receipt.exists() and not (work / "real/approval.json").exists()
    refused(lambda: route.grant(work, "real"))


def native_profile(root, data):
    if sys.platform != "darwin" or not shutil.which("tunnel-client"):
        return
    scoped_install(root, data)
    runpy.run_path(str(scripts / "reader-loopback-test.py"), run_name="__main__")
    # Offline profile parser and native build. Neither command starts a tunnel or opens a keychain.
    route_dir = root / "native"
    route_dir.mkdir()
    cfg = dict(
        pins=edition.pins([Path(__file__)]),
        constants=dict.fromkeys(
            "LOGIN ACCOUNT SCRATCH CLIENT PROFILES PID HEALTH".split(), "/unused"
        ),
    )
    edition.save(route_dir / "binding.json", cfg)
    route.build_helper(route_dir)
    subprocess.run(
        ["/usr/bin/codesign", "--verify", route_dir / "credential"], check=True
    )
    source = route_dir / "test.yaml"
    source.write_text(
        route.profile(
            "tunnel_" + "a" * 32,
            "org-invented",
            ["/usr/bin/env", "-i", "/usr/bin/false"],
        )
    )
    subprocess.run(
        [
            shutil.which("tunnel-client"),
            "profiles",
            "add",
            "invented",
            "--from-file",
            source,
            "--profile-dir",
            route_dir / "local-profiles",
        ],
        env=edition.environment() | {"HOME": str(route_dir)},
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp).resolve()
        data = selection(root)
        references(root, data)
        packaged(root, data)
        with tempfile.TemporaryDirectory(dir=root) as diagnostic:
            hosted_trace(Path(diagnostic))
        synthetic_receipts(root / "receipt-fixtures")
        permissions(root, data)
        native_profile(root, data)
    print("Two-chapter reader regressions passed.")
