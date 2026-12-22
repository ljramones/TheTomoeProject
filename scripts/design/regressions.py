"""Disposable edition, transaction, authorization and placement checks."""

import copy
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from . import book
from .handoff import validate_manifest, readiness


class DesignBook(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="design with spaces ")
        self.addCleanup(self.tmp.cleanup)
        self.folder = book.prepare(Path(self.tmp.name), "invented")
        self.meta, self.chapters = book.authorized_now(self.folder)

    def edit(self, action, **kw):
        book.change(
            self.folder,
            dict(
                sequence=len(book.read(self.folder / "history.json")),
                action=action,
                **kw,
            ),
        )

    def test_boundaries_and_duplicate_wording(self):
        v = book.view(self.folder)
        self.assertEqual([6, 6], [r["paragraphs"] for r in v["coverage"]])
        rows = [
            r
            for r in v["evidence"]
            if r["span"]["chapter"] == 2 and r["span"]["paragraph"] in (1, 2)
        ]
        self.assertEqual(len(rows), 2)
        self.assertEqual(rows[0]["wording"], rows[1]["wording"])
        self.assertNotEqual(rows[0]["id"], rows[1]["id"])
        for r in v["evidence"]:
            s = r["span"]
            self.assertEqual(
                r["wording"],
                self.chapters[s["chapter"] - 1][s["paragraph"] - 1][
                    s["start"] : s["end"]
                ],
            )
        for c, p in [(3, 1), (1, 5), (2, 5)]:
            with self.assertRaises(ValueError):
                book.anchor(self.chapters, self.meta["parts"], c, p, 0, 1)

    def test_manual_attribution_and_condition(self):
        req = dict(
            subject="gear", chapter=1, paragraph=2, start=0, end=7, wording="A coppe"
        )
        with self.assertRaises(ValueError):
            self.edit("add", **dict(req, wording="A copp."))
        self.edit("add", **req)
        with self.assertRaises(ValueError):
            self.edit("add", **req)
        anchor = book.view(self.folder)["evidence"][-1]["id"]
        for kind in (
            "testimony",
            "conflicting",
            "figurative",
            "unknown",
            "explicit negative",
        ):
            self.edit(
                "review",
                key=anchor,
                association="unresolved",
                interpretation=kind,
                observer="guide",
                feature="coat",
                applicability="arrival only",
            )
            row = book.view(self.folder)["evidence"][-1]
            self.assertEqual(
                (kind, "unresolved", "A coppe"),
                (row["interpretation"], row["association"], row["wording"]),
            )

    def test_unrelated_identity_and_separate_release(self):
        from .projection import restricted

        b = lambda: book.view(self.folder)["manifest"]["designs"]
        initial = b()
        with self.assertRaises(ValueError):
            restricted(self.folder)
        self.edit("approve", key="scale", reason="Invented measurement accepted")
        with self.assertRaises(ValueError):
            restricted(self.folder)
        self.edit("release", key="scale")
        released = restricted(self.folder)
        self.edit("revise", key="carry", value="right")
        self.assertEqual(released, restricted(self.folder))
        self.edit("revise", key="surface", value="wet")
        changes = [
            d["id"]
            for left, d in zip(initial, b())
            if left["revision"] != d["revision"]
        ]
        self.assertEqual(
            changes,
            ["shale-terrace/carry", "shale-terrace/surface", "shale-terrace/opening"],
        )
        self.edit("undo")
        self.assertEqual("dry", book.view(self.folder)["options"]["surface"])
        self.edit("revise", key="scale", value="high")
        with self.assertRaises(ValueError):
            restricted(self.folder)
        self.edit("restore")
        self.assertEqual(initial, b())
        self.edit("approve", key="scale", reason="Invented control")
        self.edit("release", key="scale")
        self.edit("withdraw", key="scale")
        with self.assertRaises(ValueError):
            restricted(self.folder)

    def test_concurrent_edit_and_changed_authority(self):
        self.edit("defer", key="spacing")
        with self.assertRaises(ValueError):
            book.change(self.folder, dict(sequence=1, action="restore"))
        data, stamp = book.authorized("invented")
        altered = copy.deepcopy(data)
        altered["chapters"][0][0] += "."
        for pair in [(altered, stamp), (data, "withdrawn")]:
            with patch.object(book, "authorized", return_value=pair):
                with self.assertRaises(ValueError):
                    book.view(self.folder)
                with self.assertRaises(ValueError):
                    self.edit("restore")

    def test_manifest_and_readiness(self):
        manifest = book.view(self.folder)["manifest"]
        validate_manifest(manifest)
        for k, v in [
            ("id", "other/scale"),
            ("dependencies", ["other/scale"]),
            ("aspect", ""),
            ("external", True),
            ("placements", []),
        ]:
            bad = copy.deepcopy(manifest)
            bad["designs"][0][k] = v
            with self.assertRaises(ValueError):
                validate_manifest(bad)
        base = dict(
            present=True,
            approved=True,
            current=True,
            visible=True,
            rights=True,
            cleared=True,
        )
        for updates, status in [
            ({"present": False}, "missing design"),
            ({"approved": False}, "provisional"),
            ({"current": False}, "stale"),
            ({"visible": False}, "restricted"),
            ({"rights": None}, "unresolved rights"),
            ({"rights": False}, "blocked"),
            ({"cleared": False}, "existing approved asset"),
            ({}, "cleared for this specific use"),
        ]:
            self.assertEqual(status, readiness(**dict(base, **updates))[0])

    def test_local_book_boundaries(self):
        import threading
        from urllib.error import HTTPError
        from urllib.request import build_opener, ProxyHandler, Request
        from .server import server

        s, url = server(self.folder)
        thread = threading.Thread(target=s.serve_forever, daemon=True)
        thread.start()
        client = build_opener(ProxyHandler({}))
        origin = url.split("/", 3)[:3]
        origin = "/".join(origin)
        try:
            with client.open(url + "state") as response:
                v = json.load(response)
                self.assertEqual("no-store", response.headers["Cache-Control"])
            with client.open(url + "paragraph?c=1&p=5") as r:
                self.assertEqual("", json.load(r))

            def post(host):
                req = Request(
                    url + "decision",
                    data=json.dumps(
                        dict(action="defer", key="scale", sequence=v["sequence"])
                    ).encode(),
                    headers={"Content-Type": "application/json", "Origin": host},
                )
                with client.open(req) as r:
                    return json.load(r)

            def rejected(call, code):
                with self.assertRaises(HTTPError) as error:
                    call()
                self.assertEqual(error.exception.code, code)
                error.exception.close()

            rejected(lambda: post("null"), 403)
            self.assertTrue(post(origin)["saved"])
            for path, code in [
                ("paragraph?c=3&p=1", 409),
                ("../history.json", 404),
                ("book.json", 404),
            ]:
                rejected(lambda: client.open(url + path), code)
            with patch.object(book, "authorized", side_effect=ValueError("Withdrawn")):
                rejected(lambda: client.open(url + "state"), 409)
                rejected(lambda: client.open(url + "authority"), 409)
        finally:
            s.shutdown()
            s.server_close()
            thread.join()

    def test_long_unicode_parts(self):
        text = ("River 🦉 " * 100) + "tail."
        data = dict(edition="TEST", chapters=[[text, ""]])
        cfg = dict(subjects=[dict(id="water", terms=["River", "tail"])])
        parts, evidence = book.lookup(data, cfg)
        self.assertGreater(len(parts), 2)
        self.assertEqual(text, "".join(text[a:b] for _, p, _, a, b in parts if p == 1))
        self.assertTrue(
            any(text[r["span"]["start"] : r["span"]["end"]] == "tail" for r in evidence)
        )
