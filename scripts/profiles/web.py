"""An owner-only localhost editor; the restricted projection is a separate text-only export."""

import hashlib
import json
import secrets
import webbrowser
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from . import store
from design.book import need, ROOT

ASSETS = ROOT / "src/main/resources/tomoe/profiles"


def image(folder, revision):
    hist, *_ = store.open_state(folder)
    row = hist["entries"][-1]["state"]["art"][revision]
    need(
        row["kind"] == "artwork" and row["asset"] and row.get("available") is True,
        "No original artwork",
    )
    raw = (folder / "originals" / row["asset"]).read_bytes()
    need(hashlib.sha256(raw).hexdigest() == row["asset"], "Artwork integrity changed")
    return raw, row["provenance"]["mime"]


def server(folder):
    token = secrets.token_urlsafe(32)

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, body, mime, status=200):
            self.send_response(status)
            for k, v in {
                "Content-Type": mime,
                "Content-Length": str(len(body)),
                "Cache-Control": "no-store",
                "X-Content-Type-Options": "nosniff",
                "Referrer-Policy": "no-referrer",
                "Content-Security-Policy": "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
            }.items():
                self.send_header(k, v)
            self.end_headers()
            self.wfile.write(body)

        def dispatch(self, post):
            try:
                host = "127.0.0.1:" + str(self.server.server_port)
                if self.headers.get("Host") != host or not self.path.startswith(
                    "/" + token + "/"
                ):
                    self.reply(b"Unavailable", "text/plain", 404)
                    return
                key = self.path[len(token) + 2 :]
                if post:
                    need(
                        self.headers.get("Origin") == "http://" + host
                        and self.headers.get("Content-Type") == "application/json",
                        "Local editor required",
                    )
                    size = int(self.headers.get("Content-Length", 0))
                    need(0 < size <= 32000, "Invalid size")
                    req = json.loads(self.rfile.read(size))
                    need(isinstance(req, dict), "Invalid request")
                    if key == "profile":
                        value = store.profile(folder, req)
                    elif key == "compare":
                        value = store.compare(folder, req, req["other"])
                    elif key in ("preview", "apply"):
                        value = store.change(
                            folder,
                            req,
                            preview=key == "preview",
                            art_file=req.get("filename"),
                        )
                    elif key == "paragraph":
                        h, cfg, src, chs = store.open_state(folder)
                        need(
                            req["source"] in h["entries"][-1]["state"]["sources"],
                            "Outside current scope",
                        )
                        chapters, *_ = store.source_data(cfg, src, chs, req["source"])
                        c, p = req["chapter"], req["paragraph"]
                        need(
                            1 <= c <= len(chapters) and 1 <= p <= len(chapters[c - 1]),
                            "Invalid paragraph",
                        )
                        value = chapters[c - 1][p - 1]
                    else:
                        raise ValueError()
                elif key in ("", "profiles.js", "profiles.css"):
                    f = ASSETS / (key or "index.html")
                    self.reply(
                        f.read_bytes(),
                        {
                            ".js": "text/javascript",
                            ".html": "text/html",
                            ".css": "text/css",
                        }[f.suffix],
                    )
                    return
                elif key == "mode":
                    value = folder.name
                elif key == "authority":
                    store.open_state(folder)
                    value = True
                elif key.startswith("art/"):
                    self.reply(*image(folder, key[4:]))
                    return
                else:
                    raise ValueError()
                self.reply(json.dumps(value).encode(), "application/json")
            except (
                ValueError,
                TypeError,
                KeyError,
                OSError,
                IndexError,
                StopIteration,
                RuntimeError,
            ):
                self.reply(
                    b"Scope or decision unavailable. Check the selection, revision and required fields.",
                    "text/plain",
                    409,
                )

        def do_GET(self):
            self.dispatch(False)

        def do_POST(self):
            self.dispatch(True)

    http = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    return http, f"http://127.0.0.1:{http.server_port}/{token}/"


def serve(folder, launch):
    store.open_state(folder)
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
