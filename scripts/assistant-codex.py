"""Exercise installed Codex app-server's direct MCP methods without starting a model turn."""

import contextlib
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import tempfile


def check_client(profile, identity, exercise):
    codex = shutil.which("codex")
    if not codex:
        raise RuntimeError("Codex CLI unavailable")
    # No original auth files, shell environment, workspace, or analytics configuration.
    with tempfile.TemporaryDirectory(prefix="tomoe-codex-") as tmp:
        base = Path(tmp).resolve()
        settings = base / "codex"
        settings.mkdir()
        shutil.copyfile(profile, settings / "config.toml")
        env = {
            "CODEX_HOME": str(settings),
            "HOME": str(base),
            "PATH": "/usr/bin:/bin:/opt/homebrew/bin",
            "OTEL_SDK_DISABLED": "true",
        }
        subprocess.run(
            [codex, "mcp", "get", identity, "--json"],
            cwd=base,
            env=env,
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=15,
        )
        p = subprocess.Popen(
            [codex, "app-server", "--stdio"],
            cwd=base,
            env=env,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            text=True,
            start_new_session=True,
        )
        number = 0
        response_bytes = 0

        def rpc(method, params):
            nonlocal number, response_bytes
            number += 1
            p.stdin.write(
                json.dumps(dict(id=number, method=method, params=params)) + "\n"
            )
            p.stdin.flush()
            while line := p.stdout.readline():
                result = json.loads(line)
                if result.get("id") == number and "method" not in result:
                    if "error" in result:
                        raise RuntimeError(
                            method
                            + " failed: "
                            + str(result["error"].get("message", ""))[:240]
                        )
                    response_bytes += len(line.encode("utf-8"))
                    return result["result"]
            raise RuntimeError("Codex closed before " + method)

        def timeout(*_):
            raise TimeoutError("Local Codex RPC timed out")

        previous = signal.signal(signal.SIGALRM, timeout)
        signal.alarm(40)
        try:
            rpc(
                "initialize",
                dict(
                    clientInfo=dict(name="tomoe-check", version="1"),
                    capabilities=dict(experimentalApi=True),
                ),
            )
            p.stdin.write('{"method":"initialized"}\n')
            p.stdin.flush()
            thread = rpc(
                "thread/start",
                dict(
                    cwd=str(base),
                    ephemeral=True,
                    approvalPolicy="never",
                    sandbox="read-only",
                ),
            )["thread"]["id"]
            catalogs = rpc(
                "mcpServerStatus/list", dict(threadId=thread, serverName=identity)
            )
            catalog = next(c for c in catalogs["data"] if c["name"] == identity)

            def call(name, **args):
                res = rpc(
                    "mcpServer/tool/call",
                    dict(
                        threadId=thread,
                        server=identity,
                        tool="tomoe_" + name,
                        arguments=args,
                    ),
                )
                if res.get("isError"):
                    raise ValueError("Scoped tool unavailable")
                return res["structuredContent"]

            exercise(catalog["tools"], call)
            print(
                identity,
                response_bytes,
                "response bytes in completed Codex app-server RPCs including initialization and discovery.",
            )
        finally:
            signal.alarm(0)
            signal.signal(signal.SIGALRM, previous)
            p.stdin.close()
            try:
                p.wait(timeout=4)
            except subprocess.TimeoutExpired:
                with contextlib.suppress(ProcessLookupError):
                    os.killpg(p.pid, signal.SIGTERM)
                p.wait(timeout=8)
            p.stdout.close()
