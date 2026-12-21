"""Exercise the installed tunnel client without a hosted account, saved profile or reader grant."""
import json
import os
from pathlib import Path
import secrets
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

scripts = Path(__file__).resolve().parent
sys.path.insert(0, str(scripts / "reader"))
import edition
import route


def session(url):
    # Leave the user's HTTP proxy and cookie configuration out of the local test.
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    sid = None

    def request(method, params):
        nonlocal sid
        version = "2026-07-28" if method == "server/discover" else "2025-11-25"
        headers = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream",
                   "MCP-Protocol-Version": version}
        if sid:
            headers["Mcp-Session-Id"] = sid
        message = dict(jsonrpc="2.0", id=1, method=method, params=params)
        req = urllib.request.Request(url, data=json.dumps(message).encode(), headers=headers)
        try:
            reply = opener.open(req, timeout=10)
        except urllib.error.HTTPError as exc:
            reply = exc
        with reply:
            sid = reply.headers.get("Mcp-Session-Id", sid)
            raw = reply.read().decode()
            if raw.startswith(("event:", "data:")):
                raw = next(line[5:] for line in raw.splitlines() if line.startswith("data:"))
            return reply.status, json.loads(raw) if raw.strip() else {}

    return request


def replay(url):
    tx = session(url)
    client = {"name": "invented-reader-client", "version": "1"}

    def exchange():
        status, result = tx("server/discover", {"_meta": {
            "io.modelcontextprotocol/protocolVersion": "2026-07-28",
            "io.modelcontextprotocol/clientInfo": client, "io.modelcontextprotocol/clientCapabilities": {}}})
        assert status == 400 or result["error"]["code"] in (-32600, -32601, -32002)
        _, reply = tx("initialize", dict(protocolVersion="2025-11-25", capabilities={}, clientInfo=client))
        assert reply["result"]["protocolVersion"] == "2025-11-25"
        # The tunnel client must deliver notifications/initialized on its own.

    def call(name, **args):
        exchange()
        _, reply = tx("tools/call", {"name": "tomoe_" + name, "arguments": args})
        return reply["result"]["structuredContent"]

    exchange()
    tools = {row["name"] for row in tx("tools/list", {})[1]["result"]["tools"]}
    assert tools == {"tomoe_status", "tomoe_search", "tomoe_passage"} | (
        {"tomoe_context"} if os.environ.get("TOMOE_TEST_TOKENIZER") else set())
    tx = session(url)
    for _ in range(20):
        assert len(call("status")["chapters"]) == 2
    hit = call("search", query="copper clock")["matches"][0]
    part = call("passage", reference=hit["reference"])
    assert (part["source"], part["paragraph"]) == (hit["source"], hit["paragraph"])
    assert "copper clock" in part["text"]
    if "tomoe_context" in tools:
        assert call("context", query="copper clock", tokens=2000)["tokens"] > 0


def run(root, client):
    synthetic = root / "synthetic"
    synthetic.mkdir()
    dataset = synthetic / "edition.json"
    edition.save(dataset, edition.invented())
    lease = synthetic / "lease.json"
    grant = dict(supervisor=os.getpid(), pins=edition.pins([dataset]))
    if tokenizer := os.environ.get("TOMOE_TEST_TOKENIZER"):
        grant["tokenizer"] = tokenizer
    edition.save(lease, grant)
    java, jar = edition.binaries()
    cmd = ["/usr/bin/env", "-i", "PATH=/usr/bin:/bin", str(java), "-jar",
           os.environ.get("TOMOE_JAR", str(jar)), "reader", "serve", "--lease", str(lease)]
    profile = route.profile("tunnel_" + "a" * 32, "org-invented", cmd)
    profile = profile.replace('"https://api.openai.com"', '"http://127.0.0.1:1"')
    assert "https://" not in profile
    (root / "invented.yaml").write_text(profile)
    env = dict(HOME=str(root), TMPDIR=str(root), PATH="/usr/bin:/bin",
               CONTROL_PLANE_API_KEY=secrets.token_hex(20), MCP_STDIO_SEND_INITIALIZED_NOTIFICATION="true")
    address = root / "proxy.json"
    proc = subprocess.Popen([client, "dev", "proxy", "--profile-dir", root, "--profile", "invented",
                             "--listen", "127.0.0.1:0", "--url-file", address, "--duration", "120s"],
                            env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
    try:
        limit = time.monotonic() + 15
        while not address.exists() and time.monotonic() < limit and proc.poll() is None:
            time.sleep(0.05)
        info = json.loads(address.read_text())
        url = next(v for k, v in info.items() if "mcp" in k.lower() and "url" in k.lower())
        assert urllib.parse.urlsplit(url).hostname == "127.0.0.1"
        replay(url)
    finally:
        if proc.poll() is None:
            proc.send_signal(signal.SIGINT)
        try:
            proc.wait(timeout=8)
        except subprocess.TimeoutExpired:
            os.killpg(proc.pid, signal.SIGKILL)
            proc.wait()


if __name__ == "__main__" and sys.platform == "darwin" and (client := shutil.which("tunnel-client")):
    with tempfile.TemporaryDirectory() as folder:
        run(Path(folder).resolve(), client)
    print("Synthetic reader loopback replay passed.")
