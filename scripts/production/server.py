"""Loopback-only operator desk. The server exposes the viewer and specific simulation operations."""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import mimetypes
import re
import secrets
import subprocess
from threading import RLock
from urllib.parse import unquote, urlsplit
from .model import need
from .operations import record, undo, custom_package, manual_exchange


def serve(root, port=0, open_browser=False):
    base = (root / "desk").resolve()
    token = secrets.token_urlsafe(32)
    lock = RLock()

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def host(self):
            return "127.0.0.1:" + str(self.server.server_port)

        def json(self, obj, status=200):
            data = json.dumps(obj, ensure_ascii=True).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            if self.headers.get("Host") != self.host():
                self.send_error(403)
                return
            path = unquote(urlsplit(self.path).path)
            if path == "/session":
                self.json(dict(token=token, simulation=True))
                return
            f = (base / path.lstrip("/")).resolve()
            if f == base:
                f = base / "index.html"
            if not f.is_relative_to(base) or not f.is_file():
                self.send_error(404)
                return
            length = f.stat().st_size
            lo = 0
            hi = length - 1
            code = 200
            header = self.headers.get("Range")
            if header:
                m = re.fullmatch(r"bytes=(\d+)-(\d*)", header)
                if not m:
                    self.send_error(416)
                    return
                lo = int(m[1])
                hi = min(int(m[2]), hi) if m[2] else hi
                if lo > hi:
                    self.send_error(416)
                    return
                code = 206
            self.send_response(code)
            self.send_header(
                "Content-Type",
                mimetypes.guess_type(f.name)[0] or "application/octet-stream",
            )
            self.send_header(
                "Content-Security-Policy",
                "default-src 'self'; img-src 'self' data:; media-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'",
            )
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Cache-Control", "no-cache")
            self.send_header("Accept-Ranges", "bytes")
            if code == 206:
                self.send_header("Content-Range", f"bytes {lo}-{hi}/{length}")
            self.send_header("Content-Length", str(hi - lo + 1))
            self.end_headers()
            try:
                with f.open("rb") as src:
                    src.seek(lo)
                    left = hi - lo + 1
                    while left:
                        b = src.read(min(left, 65536))
                        if not b:
                            break
                        self.wfile.write(b)
                        left -= len(b)
            except (BrokenPipeError, ConnectionResetError):
                pass

        def do_POST(self):
            if (
                self.headers.get("Host") != self.host()
                or self.headers.get("Origin") != "http://" + self.host()
                or self.headers.get("X-Desk-Token") != token
                or self.path != "/operation"
            ):
                self.send_error(403)
                return
            try:
                n = int(self.headers.get("Content-Length", "0"))
                need(0 < n <= 32768, "Invalid operation size")
                op = json.loads(self.rfile.read(n))
                with lock:
                    if op["action"] == "decision":
                        result = record(root, op)
                    elif op["action"] == "undo":
                        result = undo(root, op["field"])
                    elif op["action"] == "package":
                        result = custom_package(
                            root, op["template"], op["text"], op["release"] is True
                        )
                    elif op["action"] == "quote":
                        result = manual_exchange(root, op["request"], op["observation"])
                    else:
                        raise ValueError("Unknown local operation")
                    self.json(dict(ok=True, result=result))
            except (ValueError, KeyError, TypeError, OSError):
                self.json(
                    dict(
                        ok=False,
                        message="Operation refused. Check revision, scope and simulation permissions.",
                    ),
                    400,
                )

    http = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    url = f"http://127.0.0.1:{http.server_port}/"
    print(url, flush=True)
    if open_browser:
        subprocess.run(["open", url], check=True)
    try:
        http.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        http.server_close()
