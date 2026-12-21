"""Offline conversation evidence and optional Codex direct RPC check. Invented workspaces only."""

import contextlib
import json
from pathlib import Path
import runpy
import subprocess
import tempfile

SCRIPTS = Path(__file__).resolve().parent
Client = runpy.run_path(str(SCRIPTS / "mcp-client.py"))["Client"]
AUTH = {
    "tomoe_" + n
    for n in ("status", "search", "passage", "context", "graph", "narrative", "review")
}
DIRECTOR = {"tomoe_status", "tomoe_narrative"}


def read(p):
    return json.loads(p.read_text())


def demand(ok, message):
    if not ok:
        raise ValueError(message)


arguments = runpy.run_path(str(SCRIPTS / "assistant-demo.py"))["checked_arguments"]


@contextlib.contextmanager
def session(base, role):
    c = Client(
        base,
        argv=arguments(base, role),
        cwd=base,
        env={
            "CONTROL_PLANE_API_KEY": "tomoe-dummy-only",
            "JAVA_TOOL_OPTIONS": "-XX:ThisDummyOptionMustNeverReachJava",
        },
    )
    try:
        c.init()
        yield c
    finally:
        c.close()
        demand(not c.log, "Unexpected child diagnostic.")


def detail(call, status, which, truth):
    prefix = {"ticket": "Ferry ticket ", "parcel": "Parcel receipt "}[which]
    (label,) = [k for k in status["reviews"] if k.startswith(prefix)]
    summary = call("review", review=status["reviews"][label])
    ref = summary["scope"]["firstDraftPassage"]
    p = call("passage", reference=ref)
    demand(
        p["source"] == truth["source"]
        and p["paragraph"] == truth["paragraph"]
        and truth["value"] in p["text"],
        "Fresh value or citation mismatch.",
    )
    return ref, p


def perspectives(call, status):
    at = status["placements"]
    g = next(
        m
        for m in call("graph", operation="lookup", text="guard")["rows"]
        if "I saw the keeper cross" in call("passage", reference=m["citation"])["text"]
    )
    first = call(
        "narrative", placement=at["testimony"], view="character", character=g["mention"]
    )
    heard = next(
        r
        for r in first["projection"]["rows"]
        if r["basis"] == "heard" and r["speaker"] == "Nia"
    )
    demand(
        "Nia told the guard" in call("passage", reference=heard["citation"])["text"],
        "Testimony citation",
    )
    for edge in ("before", "after"):
        audience = call(
            "narrative", placement=at["reveal"], view="first", boundary=edge
        )
        bases = {r["basis"] for r in audience["projection"]["rows"]}
        demand(("confirm" in bases) == (edge == "after"), "Audience boundary")
        experience = call(
            "narrative",
            placement=at["reveal"],
            view="character",
            boundary=edge,
            character=g["mention"],
        )
        demand(
            {r["basis"] for r in experience["projection"]["rows"]} == {"heard"},
            "Guard knowledge at S6",
        )
    observation = call("narrative", placement=at["crossing"], view="author")
    event = observation["event"]
    demand(
        event["status"] == "established"
        and event["predicate"] == "observation"
        and event["subject"] == "Nia"
        and event["value"] == "red cloak",
        "Registered observation",
    )
    texts = [call("passage", reference=r)["text"] for r in observation["citations"]]
    demand(
        any("face" in t.lower() and ("hidden" in t or "not see" in t) for t in texts),
        "Visibility evidence",
    )
    reveal = call("narrative", placement=at["reveal"], view="author")
    demand(
        reveal["status"] == "established"
        and any(
            "Vale had crossed" in call("passage", reference=r)["text"]
            for r in reveal["citations"]
        ),
        "Independent identity evidence",
    )
    demand(
        call("search", query="brass telescope", mode="literal")["matches"]["total"]
        == 0,
        "Missing evidence",
    )


def editorial(c, st):
    def review(label, **kw):
        return c.call("review", review=st["reviews"][label], **kw)

    unassessed = review("Witness")
    clean = review("Balanced")
    demand(
        unassessed["issues"]
        == unassessed["independentlyComparableClaims"]
        == unassessed["internalCompared"]
        == 0
        and clean["issues"] == 0
        and any(f["compared"] > 0 for f in clean["coverage"].values()),
        "Comparison coverage",
    )
    lead = review("Brooch", view="leads", reading="P")["matches"]["rows"][0]["handle"]
    warning = review("Brooch", view="evidence", reading="P", handle=lead)
    demand(warning["status"] == "Proposed interpretation", "Brooch warning provenance")
    c.denied(
        "review",
        review=st["reviews"]["Covered"],
        view="evidence",
        reading="P",
        handle=lead,
    )
    newer = review("Covered")
    demand(
        "covered"
        in c.call("passage", reference=newer["scope"]["firstDraftPassage"])["text"],
        "Revision",
    )


def check(base, codex=False):
    key = read(base / "answer-key.json")
    if codex:
        client = runpy.run_path(str(SCRIPTS / "assistant-codex.py"))["check_client"]
        for role in ("author", "director"):
            arguments(base, role)

            def exercise(tools, call):
                status = call("status")
                want = (
                    DIRECTOR
                    if role == "director"
                    else (
                        AUTH
                        if "context" in status["tools"]
                        else AUTH - {"tomoe_context"}
                    )
                )
                demand(
                    set(tools) == want and status["audience"] == role,
                    "Codex scope mismatch",
                )
                if role == "director":
                    demand(
                        call("narrative")["approved"] == ["Keep the face obscured."],
                        "Director brief",
                    )
                    try:
                        call("review", review="unavailable")
                    except (RuntimeError, ValueError):
                        pass
                    else:
                        raise ValueError("Director unexpectedly called author review")
                else:
                    detail(call, status, "ticket", key["ticket"])
                    perspectives(call, status)
                    match = call("search", mode="literal", query="keeper cross")[
                        "matches"
                    ]["rows"][0]
                    demand(
                        "cross"
                        in call("passage", reference=match["reference"])["text"],
                        "Codex lookup",
                    )

            client(
                base / ("codex-" + role + "-demo/config.toml"),
                "tomoe_" + role + "_demo",
                exercise,
            )
        print(
            "Codex direct RPC passed in two isolated threads. Author discovery, lookup and citation; director discovery, approved direction and denied review. No model turn."
        )
        return
    cfg = read(base / "author-binding.json")
    data = Path(cfg["profile"]).parent
    with session(base, "author") as c:
        catalog = c.request("tools/list")["result"]["tools"]
        st = c.call("status")
        has_context = "context" in st["tools"]
        demand(
            {t["name"] for t in catalog}
            == (AUTH if has_context else AUTH - {"tomoe_context"}),
            "Author inventory",
        )
        for value in key.values():
            demand(
                value["value"].encode() not in b"".join(c.wire), "Answer in discovery"
            )
        ref, original = detail(c.call, st, "ticket", key["ticket"])
        perspectives(c.call, st)
        editorial(c, st)
        demand(
            key["parcel"]["value"].encode() not in b"".join(c.wire),
            "Disconnected challenge already read",
        )
        exchange_bytes = sum(c.bytes)
        if has_context:
            packet = c.call("context", query="cloak", tokens=2000)
            with tempfile.TemporaryDirectory(dir=base) as tmp:
                md = Path(tmp) / "packet.md"
                md.write_text(packet["markdown"])
                count = json.loads(
                    subprocess.check_output(
                        [
                            cfg["java"],
                            "-jar",
                            cfg["jar"],
                            "archive",
                            "tokens",
                            data / "snapshot.sqlite",
                            "--tokenizer",
                            data / "tokenizer.json",
                            "--input",
                            md,
                            "--format",
                            "json",
                        ]
                    )
                )
            demand(
                count["exact"]
                and count["tokens"] == packet["tokens"] <= 2000
                and count["tokenizer"] == packet["tokenizer"],
                "Burr count",
            )
            print("Packet:", packet["tokens"], "tokens;", packet["tokenizer"])
        else:
            c.denied("context", query="cloak", tokens=2000)
    demand(c.p.poll() == 0, "Reader did not disconnect")
    try:
        c.call("status")
    except (OSError, ValueError):
        pass
    else:
        raise ValueError("Disconnected read succeeded")
    with session(base, "author") as fresh:
        fresh.denied("passage", reference=ref)
        st = fresh.call("status")
        _, restored = detail(fresh.call, st, "ticket", key["ticket"])
        demand(restored == original, "Changed source on restart")
        detail(fresh.call, st, "parcel", key["parcel"])
    with session(base, "director") as d:
        demand(
            {t["name"] for t in d.request("tools/list")["result"]["tools"]} == DIRECTOR,
            "Director discovery",
        )
        demand(
            d.call("narrative")["approved"] == ["Keep the face obscured."],
            "Fixed director direction",
        )
        d.denied("passage", reference=ref)
        d.denied("review", review=ref)
    print(
        "Local stdio",
        c.protocol,
        "passed. Author exchange:",
        exchange_bytes,
        "response bytes including repeated results, discovery and JSON-RPC framing. Packet count is separate.",
    )
