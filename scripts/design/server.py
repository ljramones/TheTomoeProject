"""Local, capability-scoped author book. Only named resources can cross the loopback boundary."""

import json
import secrets
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs
from . import book

STATIC = book.ROOT / "src/main/resources/tomoe"
FILES = {
    name: STATIC / "design" / name
    for name in ("index.html", "book.css", "book.js", "studies.js")
}
FILES["raster.js"] = STATIC / "direction/raster.js"
MIME = {".js": "text/javascript", ".html": "text/html", ".css": "text/css"}


def server(folder):
    token = secrets.token_urlsafe(32)

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, body, kind, status=200):
            self.send_response(status)
            for key, value in {
                "Content-Type": kind + "; charset=utf-8",
                "Content-Length": str(len(body)),
                "Cache-Control": "no-store",
                "Referrer-Policy": "no-referrer",
                "X-Content-Type-Options": "nosniff",
                "Content-Security-Policy": "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; "
                "frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
            }.items():
                self.send_header(key, value)
            self.end_headers()
            self.wfile.write(body)

        def dispatch(self, writing):
            try:
                u = urlsplit(self.path)
                host = "127.0.0.1:" + str(self.server.server_port)
                origin = "http://" + host
                if self.headers.get("Host") != host or not u.path.startswith(
                    "/" + token + "/"
                ):
                    self.reply(b"Unavailable", "text/plain", 404)
                    return
                key = u.path[len(token) + 2 :] or "index.html"
                if writing:
                    if (
                        key != "decision"
                        or self.headers.get("Origin") != origin
                        or self.headers.get("Content-Type") != "application/json"
                    ):
                        self.reply(b"Unavailable", "text/plain", 403)
                        return
                    length = int(self.headers.get("Content-Length", 0))
                    book.need(0 < length <= 16000, "Invalid request size")
                    book.change(folder, json.loads(self.rfile.read(length)))
                    value = {"saved": True}
                elif key in FILES:
                    f = FILES[key]
                    self.reply(f.read_bytes(), MIME[f.suffix])
                    return
                elif key == "mode":
                    value = folder.parent.name
                elif key == "state":
                    value = book.view(folder)
                elif key == "authority":
                    book.authorized_now(folder)
                    value = True
                elif key == "paragraph":
                    _, chapters = book.authorized_now(folder)
                    q = parse_qs(u.query)
                    c, p = int(q["c"][0]), int(q["p"][0])
                    book.need(
                        1 <= c <= len(chapters) and 1 <= p <= len(chapters[c - 1]),
                        "Unknown paragraph",
                    )
                    value = chapters[c - 1][p - 1]
                else:
                    self.reply(b"Unavailable", "text/plain", 404)
                    return
                self.reply(json.dumps(value).encode(), "application/json")
            except (ValueError, KeyError, OSError, TypeError, RuntimeError, IndexError):
                self.reply(b"Edition or request unavailable", "text/plain", 409)

        def do_GET(self):
            self.dispatch(False)

        def do_POST(self):
            self.dispatch(True)

    s = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    return s, f"http://127.0.0.1:{s.server_port}/{token}/"


def run(folder, launch):
    book.authorized_now(folder)
    http, url = server(folder)
    with http:
        if launch:
            webbrowser.open(url)
        else:
            print(url, flush=True)
        try:
            http.serve_forever()
        except KeyboardInterrupt:
            pass
