"""Replay the hosted fallback against a packaged JAR and a fresh invented ferry edition."""

import json
import runpy
import tempfile
from contextlib import closing
from pathlib import Path

scripts = Path(__file__).resolve().parent
Client = runpy.run_path(str(scripts / "mcp-client.py"))["Client"]
prepare = runpy.run_path(str(scripts / "assistant-demo.py"))["prepare"]
offer = {
    "protocolVersion": "2025-11-25",
    "clientInfo": {"name": "synthetic-host", "version": "1"},
    "capabilities": {"roots": {"listChanged": True}},
}


def exchange(c, *, first=False):
    c.counter = 0  # Hosted exchanges reuse numeric request IDs.
    probe = c.request("server/discover", {"_meta": {
        "io.modelcontextprotocol/protocolVersion": "2026-07-28",
        "io.modelcontextprotocol/clientCapabilities": {},
        "io.modelcontextprotocol/clientInfo": offer["clientInfo"],
    }})
    assert probe["error"]["code"] == (-32600 if first else -32601)
    init = c.request("initialize", offer | {"_meta": {"progressToken": c.p.pid if first else 1}})
    assert init["result"]["protocolVersion"] == offer["protocolVersion"]
    assert c.request("initialize", offer)["error"]["code"] == -32600
    c.denied("status")
    c.send({"jsonrpc": "2.0", "method": "notifications/initialized"})


def author(c, ticket):
    for i in range(20):
        exchange(c, first=i == 0)
        status = c.call("status")
        assert status["audience"] == "author"

    exchange(c)
    result = c.call("search", query="I saw the keeper cross", mode="literal", limit=2)
    ref = result["matches"]["rows"][0]["reference"]
    exchange(c)
    assert "I saw the keeper cross" in c.call("passage", reference=ref)["text"]

    exchange(c)
    review = c.call("review", review=status["reviews"][ticket["source"]])
    draft = review["scope"]["firstDraftPassage"]
    exchange(c)
    passage = c.call("passage", reference=draft)
    assert (passage["source"], passage["paragraph"], passage["text"]) == (
        ticket["source"], ticket["paragraph"], "The ferry ticket bears the code " + ticket["value"] + "."
    )

    exchange(c)
    mention = c.call("graph", operation="lookup", text="guard")["rows"][0]
    exchange(c)
    c.denied("graph", operation="relations", mention=mention["mention"])
    assert c.call("passage", reference=mention["citation"])["text"]
    assert c.call("narrative", placement=status["placements"]["crossing"], view="audience")["projection"]["rows"]

    search = {"query": "the", "mode": "literal", "limit": 1}
    cursor = c.call("search", **search)["matches"]["next"]
    directory = c.request("tools/list")["result"]["nextCursor"]
    for change in (
        {"protocolVersion": "2025-06-18"}, {"clientInfo": {"name": "other", "version": "1"}},
        {"capabilities": {}}, {"capabilities": {"roots": {"listChanged": "true"}}},
        {"_meta": {"scope": "other"}}
    ):
        assert c.request("initialize", offer | change)["error"]["code"] == -32600
    assert c.call("search", **search, cursor=cursor)["matches"]["rows"]
    assert c.request("tools/list", {"cursor": directory})["result"]["tools"]
    exchange(c)
    c.denied("search", **search, cursor=cursor)
    assert c.request("tools/list", {"cursor": directory})["error"]["code"] == -32600
    return ref, draft


def run(base):
    def client(role, hosted=True):
        binding = json.loads((base / (role + "-binding.json")).read_text())
        profile = Path(binding["profile"])
        if role == "author":
            # Only this disposable profile uses small pages to exercise tools/list cursors.
            config = json.loads(profile.read_text())
            config.setdefault("limits", {})["page"] = 3
            profile = profile.with_name("paged-author.json")
            profile.write_text(json.dumps(config))
        argv = [binding["java"], "-Djava.io.tmpdir=" + str(base / "runtime-tmp")]
        if hosted:
            argv.append("-Dtomoe.hosted.singleOperator=true")
        argv += ["-jar", binding["jar"], "mcp", "serve", "--config", str(profile)]
        return closing(Client(profile, argv=argv, env={}))

    ticket = json.loads((base / "answer-key.json").read_text())["ticket"]
    with client("author") as c:
        refs = author(c, ticket)
    with client("author") as c:
        exchange(c, first=True)
        for ref in refs:
            c.denied("passage", reference=ref)
        assert c.call("search", query="cloak", limit=1)["matches"]["rows"]
    with client("director") as c:
        for i in range(20):
            exchange(c, first=i == 0)
            assert set(c.call("status")["tools"]) == {"status", "narrative"}
            assert c.call("narrative")["approved"] == ["Keep the face obscured."]
            c.denied("passage", reference=refs[0])
            c.denied("narrative", view="author")
    with client("director", hosted=False) as c:
        exchange(c, first=True)
        assert c.request("initialize", offer)["error"]["code"] == -32600
        assert c.call("status")["audience"] == "director"


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as temp:
        run(prepare(Path(temp)))
    print("Hosted lifecycle regressions passed.")
