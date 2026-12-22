"""Independent, invented profile and portrait boundary checks."""

import copy
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from . import store, portraits
from .chronology import resolve
from design import book


class ProfileTests(unittest.TestCase):
    def setUp(self):
        self.t = tempfile.TemporaryDirectory(prefix="character profile ")
        self.addCleanup(self.t.cleanup)
        self.f = Path(self.t.name) / "invented"
        store.initialize(self.f)
        self.act("ingest", source="quays")

    def state(self):
        return store.open_state(self.f)[0]["entries"][-1]["state"]

    def act(self, action, preview=False, file=None, **fields):
        h = store.open_state(self.f)[0]
        req = dict(
            person="mira",
            selector={},
            reason="Invented test decision",
            sequence=len(h["entries"]),
            action=action,
        )
        return store.change(self.f, dict(req, **fields), preview=preview, art_file=file)

    def claim(self, feature, source="quays"):
        return next(
            c
            for c in self.state()["claims"].values()
            if c["feature"] == feature and c["source"] == source
        )

    def view(self, moment=None, **extra):
        return store.profile(
            self.f,
            dict(
                {"person": "mira", "selector": {"moment": moment} if moment else {}},
                **extra,
            ),
        )

    def test_independent_extraction_labels(self):
        # Independently authored labels and intentionally absent interpretations.
        expected = {
            ("mira", "eyes", "dark", "positive"),
            ("mira", "hair", "braided", "positive"),
            ("mira", "mark", "scar across her cheek", "positive"),
            ("mira", "freckles", "freckles", "negative"),
            ("mira", "resemblance", "her mother's eyes", "positive"),
            ("kit", "wardrobe", "green scarf", "positive"),
            ("mira", "apparent age", "forty", "positive"),
            ("mira", "eyes", "grey", "positive"),
        }
        self.act("ingest", source="market-days")
        claims = self.state()["claims"].values()
        result = {
            (c["subject"], c["feature"], c["value"], c["polarity"])
            for c in claims
            if c["subject"]
        }
        abstentions = [c for c in claims if not c["subject"]]
        self.assertEqual(result, expected)
        self.assertEqual(len(abstentions), 1)
        self.assertNotIn(("mira", "eyes", "silver", "positive"), result)
        self.assertNotIn(("mira", "hair", "silver", "positive"), result)
        self.assertEqual(self.claim("eyes")["perspective"], "testimony")
        self.assertEqual(self.claim("eyes", "market-days")["context"], "memory")
        for row in self.view(layer="evidence")["rows"]:
            x = row["citation"]
            self.assertEqual(x["paragraphText"][x["start"] : x["end"]], x["wording"])

    def test_age_targets_and_independent_family(self):
        s = self.state()
        self.assertEqual(s["people"]["mira"]["targets"], ["infant", 5, 10, 13, 16, 20])
        self.assertIsNone(resolve(s, "mira", stage="infant")["chronological"])
        for n, phys in [
            (5, 5),
            (10, 10),
            (13, 13),
            (16, 16),
            (18, 18),
            (19, 19),
            (20, 20),
            (21, 20),
            (37, 20),
            (40, 20),
        ]:
            pt = resolve(s, "mira", age=n)
            self.assertEqual(
                (pt["chronological"], pt["physical"]), ([n, n], [phys, phys])
            )
        self.assertFalse(resolve(s, "mira", age=18)["principal"])
        self.assertEqual(resolve(s, "mira", age=[19, 21])["physical"], [19, 20])
        self.act("event", event="old-memory", label="Earlier day", order=0)
        self.act("age anchor", moment="old-memory", age=[10, 10])
        self.act(
            "event",
            event="late-telling",
            label="Late recollection",
            sameMoment="old-memory",
        )
        self.assertEqual(
            resolve(self.state(), "mira", moment="late-telling")["target"], 10
        )
        self.act("age anchor", person="ren", moment="lamp", age=[20, 22])
        self.act("age anchor", person="ves", moment="lamp", age=[19, 21])
        self.act("age anchor", person="ren", moment="harbour", age=[38, 39])
        self.act("age anchor", person="ves", moment="harbour", age=[46, 46])
        self.act("age anchor", person="ren", moment="harbour", age=[42, 42])
        family = self.view("harbour")["family"]
        self.assertEqual([f["point"]["physical"] for f in family], [[42, 42], [46, 46]])
        self.assertEqual(self.view("harbour")["point"]["physical"], [20, 20])

    def test_missing_birthday_and_unknown_event_order(self):
        self.act("birth anchor", person="ren", birth="2000")
        s = self.state()
        self.assertEqual(resolve(s, "ren", at="2020-03-01")["chronological"], [19, 20])
        self.act("event", event="unplaced", label="Unanchored time")
        rows = self.view("unplaced")["rows"]
        self.assertTrue(all(r["timing"] == "uncertain" for r in rows))

    def test_flashback_correction_ingestion_and_disguise(self):
        eyes = self.claim("eyes")
        self.act("reject", id=eyes["id"])
        self.act("author fact", feature="eyes", value="amber", persistence="enduring")
        self.act("mark reviewed")
        self.act("ingest", source="market-days")
        self.act("ingest", source="quays")
        v = self.view("recollection")
        self.assertNotIn("mark", [r["detail"]["feature"] for r in v["rows"]])
        self.assertNotIn(eyes["id"], v["new"])
        witness = next(
            r
            for r in self.view("lamp", layer="evidence")["rows"]
            if r["id"] == eyes["id"]
        )
        self.assertEqual(witness["detail"]["review"], "rejected")
        self.assertIn("dark", witness["citation"]["wording"])
        self.assertTrue(witness["alternatives"])
        self.assertEqual(self.view("market")["point"]["chronological"], [27, 27])
        self.assertEqual(self.view("market")["point"]["physical"], [20, 20])
        self.assertIn(
            "apparent age",
            [r["detail"]["feature"] for r in self.view("market")["rows"]],
        )
        duplicate = self.claim("wardrobe", "market-days")
        self.assertEqual(duplicate["review"], "duplicate")
        self.assertNotIn(duplicate["id"], self.state()["new"])

    def test_reassign_preview_undo_and_direct_edit(self):
        eyes = self.claim("eyes")
        q = dict(id=eyes["id"], person="kit")
        delta = self.act("reassign", preview=True, **q)
        self.assertEqual(delta["people"], ["kit", "mira"])
        self.act("reassign", **q)
        self.assertEqual(self.claim("eyes")["subject"], "kit")
        self.act("undo")
        self.assertEqual(self.claim("eyes")["subject"], "mira")
        rows = self.view("lamp")["rows"]
        lines = [r["text"] for r in rows]
        lines[0] = "Keep this interpretation open."
        self.act("edit paragraph", selector={"moment": "lamp"}, text="\n".join(lines))
        note = self.state()["notes"][-1]
        self.assertEqual(note["claim"], rows[0]["id"])
        self.assertEqual(note["text"], lines[0])
        self.act("promote", person="kit")
        self.assertTrue(self.state()["people"]["kit"]["recurring"])

    def test_stage_specific_staleness(self):
        scar = self.claim("mark")
        self.act("accept", id=scar["id"])
        for moment in ["lamp", "bridge", "harbour"]:
            self.act(
                "attempt", selector={"moment": moment}, brief="Invented local planning"
            )
        self.act("brief", selector={"moment": "bridge"}, text="Earlier composition")
        delta = self.act(
            "correct", id=scar["id"], fields={"moment": "crossing"}, preview=True
        )
        self.assertIn("attempt-2", delta["portraits"])
        self.assertNotIn("attempt-1", delta["portraits"])
        self.act("correct", id=scar["id"], fields={"moment": "crossing"})
        self.assertIn(
            scar["id"], [r["id"] for r in self.view("bridge", layer="evidence")["rows"]]
        )
        self.assertNotIn(
            scar["id"], [r["id"] for r in self.view("bridge", layer="approved")["rows"]]
        )
        self.assertFalse(self.view("bridge")["brief"]["current"])
        self.assertTrue(self.view("lamp")["art"][0]["current"])
        self.act(
            "author fact",
            feature="wardrobe",
            value="green coat",
            moment="lamp",
            persistence="scene",
        )
        self.assertNotIn(
            "wardrobe",
            [
                r["detail"]["feature"]
                for r in self.view("market", layer="approved")["rows"]
            ],
        )

    def test_pose_record_and_feedback_rehearsal(self):
        self.act("attempt", selector={"age": 20}, brief="Master direction")
        q = dict(
            selector={"age": 20},
            parent="attempt-1",
            brief="Three-quarter view",
            feedback="Keep her eyes and expression. Make the jaw narrower. Take the armour off.",
        )
        delta = self.act("attempt", preview=True, **q)["revision"]
        self.assertEqual(delta["direction"]["locks"], ["eyes", "expression"])
        self.assertEqual(len(delta["direction"]["changes"]), 2)
        self.assertTrue(delta["conflicts"])
        self.act("attempt", **q)
        child = self.act(
            "attempt", preview=True, parent="attempt-2", selector={"age": 20}
        )["revision"]
        self.assertEqual(child["direction"]["locks"], ["eyes", "expression"])
        self.assertEqual(child["brief"].count("Preserve:"), 1)
        self.act("reject art", revision="attempt-2")
        self.act("attempt", parent="attempt-1", selector={"age": 20})
        self.act("rehearse acceptance", revision="attempt-3")
        self.assertEqual(self.state()["art"]["attempt-2"]["status"], "rejected")
        for revision in self.state()["art"]:
            with self.assertRaises(ValueError):
                self.act("approve art", revision=revision)
        self.act("technical study", selector={"age": 20})
        with self.assertRaises(ValueError):
            self.act("approve art", revision="attempt-4")
        self.assertIsNone(self.view(selector={"age": 20})["portrait"])

    def test_separate_disclosure_projection(self):
        shared = lambda n: store.profile(
            self.f,
            dict(person="mira", selector={"age": 20}, telling=n, audience="restricted"),
        )
        before = shared(5)
        self.act(
            "author fact",
            feature="origin",
            value="unreleased invented origin",
            persistence="enduring",
        )
        self.assertEqual(before, shared(5))
        self.act(
            "screen proposal",
            feature="framing",
            value="local composition",
            persistence="enduring",
        )
        key = next(
            k for k, v in self.state()["claims"].items() if v["feature"] == "framing"
        )
        self.act("accept", id=key)
        self.act("release terms", id=key, terms=["front view"], telling=3)
        self.assertEqual(before, shared(2))
        self.assertEqual(
            shared(3), dict(description="front view", transmission="blocked")
        )
        self.act("correct", id=key, fields=dict(value="different composition"))
        self.assertEqual(before, shared(3))
        with patch.object(store, "inputs", side_effect=ValueError("withdrawn")):
            with self.assertRaises(ValueError):
                shared(5)

    def test_proxy_reidentification_and_intake(self):
        # Single-pixel PNG used purely to exercise original-byte and classification boundaries.
        from PIL import Image

        inbox = self.f.parent / "inbox"
        inbox.mkdir()
        im = Image.new("RGB", (2, 2), "navy")
        im.save(inbox / "construction.png")
        self.act("register proxy", file="construction.png")
        im.save(inbox / "renamed.png", compress_level=0)
        from hashlib import sha256

        key = sha256((inbox / "renamed.png").read_bytes()).hexdigest()
        book.save(
            inbox / "art-register.json",
            {
                key: dict(
                    kind="original artwork",
                    nonProxyAttested=True,
                    localRights=True,
                    role="identity",
                    provenance="Invented negative control",
                )
            },
        )
        with self.assertRaises(ValueError):
            self.act("import", file="renamed.png", selector={"age": 20})
        with self.assertRaises(ValueError):
            self.act("import", file="../other.png", selector={"age": 20})

    def test_calendar_projection_and_partial_order(self):
        self.act("event", event="registry", label="Registry", date="2000-06-02")
        self.act("age anchor", person="ren", moment="registry", age=[23, 23])
        self.assertEqual(
            resolve(self.state(), "ren", at="2010-06-02")["chronological"], [33, 33]
        )
        self.act("event", event="afterwards", label="Later", after=["registry"])
        self.act(
            "author fact",
            feature="mark",
            value="oval",
            moment="afterwards",
            persistence="from event",
        )
        self.assertNotIn(
            "oval", [r["detail"]["value"] for r in self.view("registry")["rows"]]
        )
        with self.assertRaises(ValueError):
            self.act("event", event="registry", label="Cycle", after=["afterwards"])

    def test_art_decision_contract_without_original_media(self):
        # Exercise just the post-intake decision model in memory. No original, gallery or real approval is created.
        s = self.state()
        k = portraits.revision(
            s,
            dict(person="mira", selector={"age": 20}),
            "artwork",
            dict(
                asset="unit-contract",
                assetRole="identity",
                provenance={"provenance": "test contract"},
            ),
        )
        req = dict(action="approve art", revision=k, reason="Unit contract")
        portraits.review_art(s, req)
        self.assertTrue(portraits.eligible(s, s["art"][k], resolve(s, "mira", age=40)))
        self.assertFalse(portraits.eligible(s, s["art"][k], resolve(s, "mira", age=18)))
        self.assertFalse(portraits.approved(s, s["art"][k], "identity reference"))
        with self.assertRaises(ValueError):
            portraits.revision(
                s,
                dict(
                    person="mira",
                    selector={"age": 20},
                    references=[dict(role="identity", revision=k)],
                ),
                "metadata rehearsal",
            )
        self.assertFalse(s["art"][k]["external"] or s["art"][k]["spend"])
        s["art"][k]["assetRole"] = "style"
        with self.assertRaises(ValueError):
            portraits.review_art(s, req)
        self.assertFalse(portraits.eligible(s, s["art"][k], resolve(s, "mira", age=20)))

    def test_motion_review_compares_only_the_bound_appearance(self):
        from motion import appearance

        root = self.f.parent / "motion"
        case = dict(case="invented-cut", cut="A", shot="A-03")
        self.act("attempt", selector={"moment": "lamp"})
        self.act("rehearse acceptance", revision="attempt-1")
        appearance.record(root, case, None, self.f, ["attempt-1"], "consistent")
        original = (root / "appearance-reviews.json").read_bytes()
        self.assertIsNone(appearance.status(root, case, "different media"))
        self.act(
            "author fact",
            person="kit",
            feature="wardrobe",
            value="red coat",
            moment="lamp",
        )
        self.assertIn("consistent", appearance.status(root, case, None))
        self.act("attempt", parent="attempt-1", selector={"moment": "lamp"})
        self.assertIn("consistent", appearance.status(root, case, None))
        self.act("rehearse acceptance", revision="attempt-2")
        self.assertIn("stale", appearance.status(root, case, None))
        self.assertEqual((root / "appearance-reviews.json").read_bytes(), original)
        appearance.record(root, case, None, self.f, ["attempt-2"], "needs revision")
        self.assertIn("needs revision", appearance.status(root, case, None))
        self.assertEqual(len(appearance.history(root)), 2)
        self.act("author fact", feature="expression", value="watchful", moment="lamp")
        self.assertIn("stale", appearance.status(root, case, None))
        for row in self.state()["art"].values():
            self.assertFalse(row["spend"] or row["external"])
        private = self.f.parent / "private"
        private.mkdir()
        with self.assertRaises(ValueError):
            appearance.record(root, case, None, private, ["attempt-2"], "consistent")

    def test_motion_review_rejects_superseded_depiction(self):
        from motion import appearance

        s = self.state()
        args = dict(person="mira", selector={"moment": "lamp"})
        asset = dict(
            asset="mock-asset",
            assetRole="identity",
            provenance={"provenance": "test contract"},
        )
        a = portraits.revision(s, args, "artwork", asset)
        b = portraits.revision(
            s, dict(args, parent=a), "artwork", dict(asset, asset="second-mock")
        )
        review = dict(action="approve art", revision=a, reason="Invented depiction contract")
        with self.assertRaises(ValueError):
            appearance.dependency(s, a, "A/A-03")
        portraits.review_art(s, review)
        pin = appearance.dependency(s, a, "A/A-03")
        portraits.review_art(s, dict(review, revision=b))
        with self.assertRaises(ValueError):
            appearance.dependency(s, a, "A/A-03")
        self.assertNotEqual(pin, appearance.dependency(s, b, "A/A-03"))
        self.assertIn(a, s["art"])

    def test_new_volume_replaces_neither_decisions_nor_anchors(self):
        old = self.claim("eyes")
        self.act("accept", id=old["id"])
        cfg = copy.deepcopy(book.read(store.FIXTURE))
        cfg["volumes"].append(
            dict(id="appendix", paragraphs=["Mira had amber eyes."], moments=["market"])
        )
        f = self.f.parent / "atlas.json"
        book.save(f, cfg)
        with patch.object(store, "FIXTURE", f):
            self.act("ingest", source="appendix")
            self.assertEqual(self.claim("eyes")["review"], "accepted")
            prior = cfg["volumes"][0]["moments"][0]
            cfg["volumes"][0]["moments"][0] = "market"
            book.save(f, cfg)
            with self.assertRaises(ValueError):
                self.view()
            cfg["volumes"][0]["moments"][0] = prior
            cfg["volumes"][0]["paragraphs"][0] += " Changed."
            book.save(f, cfg)
            with self.assertRaises(ValueError):
                self.view()

    def test_exact_highlight_and_graph_card(self):
        self.act(
            "link identity",
            card=dict(
                entity="e-invented", names=["Finch", "Mira"], identityDecisions=[]
            ),
        )
        self.assertEqual(self.state()["people"]["mira"]["identity"], "e-invented")
        req = dict(
            source="quays",
            chapter=1,
            paragraph=1,
            start=0,
            end=4,
            wording="Mira",
            feature="mention",
            value="named",
            persistence="scene",
            moment="lamp",
        )
        self.act("highlight", **req)
        with self.assertRaises(ValueError):
            self.act("highlight", **dict(req, wording="Miro"))
        row = next(
            r for r in self.view("lamp")["rows"] if r["detail"]["feature"] == "mention"
        )
        self.assertEqual(row["citation"]["wording"], "Mira")
        self.act("manuscript note", id=row["id"])
        self.assertEqual(self.state()["notes"][-1]["claim"], row["id"])

    def test_immutable_roles_and_owner(self):
        inbox = self.f.parent / "inbox"
        inbox.mkdir()
        portraits.classify(
            inbox, "bytes-a", "pixels-a", "style", "invented/mira", False
        )
        with self.assertRaises(ValueError):
            portraits.classify(
                inbox, "new-format", "pixels-a", "identity", "invented/mira", True
            )
        portraits.classify(
            inbox, "bytes-b", "pixels-b", "identity", "invented/mira", False
        )
        with self.assertRaises(ValueError):
            portraits.classify(
                inbox, "bytes-b", "pixels-b", "identity", "invented/kit", True
            )
        portraits.classify(inbox, "bytes-b", "pixels-b", "technical", None, False)
        with self.assertRaises(ValueError):
            portraits.classify(
                inbox, "new-format", "pixels-b", "identity", "invented/mira", True
            )

    def test_later_scar_is_separate_from_physical_baseline(self):
        self.act("attempt", selector={"age": 20})
        self.act(
            "author fact",
            feature="mark",
            value="new wrist scar",
            persistence="from event",
            moment="harbour",
        )
        self.assertTrue(self.view(selector={"age": 20})["art"][0]["current"])
        self.assertNotIn(
            "new wrist scar",
            [r["detail"]["value"] for r in self.view(selector={"age": 20})["rows"]],
        )
        self.assertIn(
            "new wrist scar",
            [r["detail"]["value"] for r in self.view("harbour")["rows"]],
        )
        self.assertEqual(self.view("harbour")["point"]["target"], 20)

    def test_holdout_abstention_and_coverage(self):
        from .extract import extract

        # Independently labeled positive, negative, ambiguous and unsupported language.
        ch = [
            [
                "Mira had amber eyes.",
                "Kit wore a blue scarf.",
                "Mira had no freckles.",
                "Finch had grey eyes.",
                "Mira’s plait brushed her collar.",
            ]
        ]
        gold = {
            ("mira", "eyes", "amber"),
            ("kit", "wardrobe", "blue scarf"),
            ("mira", "freckles", "freckles"),
            ("mira", "hair length", "collar length"),
        }
        rows, _ = extract("held-out", ch, self.state()["people"], {})
        found = {
            (r["subject"], r["feature"], r["value"])
            for r in rows.values()
            if r["subject"]
        }
        self.assertEqual(
            (len(found & gold), len(found - gold), len(gold - found)), (3, 0, 1)
        )
        self.assertEqual(sum(r["subject"] is None for r in rows.values()), 1)

    def test_disclosure_is_specific_to_telling_and_recipient(self):
        self.act(
            "screen proposal",
            feature="framing",
            value="neutral",
            persistence="enduring",
        )
        k = next(
            k for k, v in self.state()["claims"].items() if v["feature"] == "framing"
        )
        self.act("accept", id=k)
        self.act(
            "release terms",
            id=k,
            terms=["front view"],
            telling=4,
            recipient="director",
            tellingId="later-cut",
        )
        for audience, cut, at, expected in [
            ("director", "later-cut", 4, "front view"),
            ("director", "early-cut", 7, ""),
            ("reader", "later-cut", 7, ""),
            ("director", "later-cut", 3, ""),
        ]:
            v = store.profile(
                self.f,
                dict(
                    person="mira",
                    selector={"age": 20},
                    audience=audience,
                    tellingId=cut,
                    telling=at,
                ),
            )
            self.assertEqual(v, dict(description=expected, transmission="blocked"))

    def test_production_design_binding(self):
        from design.handoff import validate_manifest

        manifest = book.read(book.FIXTURE / "manifest.json")
        validate_manifest(manifest)
        item = manifest["designs"][0]
        s = self.state()
        s["designs"] = {item["id"]: item}
        link = dict(
            design=item["id"],
            revision=item["revision"],
            placements=item["placements"][:1],
        )
        req = dict(person="mira", selector={"age": 12}, productionRecord=link)
        k = portraits.revision(s, req, "metadata rehearsal")
        self.assertTrue(portraits.current(s, s["art"][k]))
        s["designs"][item["id"]] = dict(item, revision="later")
        self.assertFalse(portraits.current(s, s["art"][k]))
        with self.assertRaises(ValueError):
            portraits.revision(s, req, "metadata rehearsal")

    def test_source_withdrawal_at_loopback_boundary(self):
        from .web import server
        from threading import Thread
        from urllib.request import build_opener, ProxyHandler, Request
        from urllib.error import HTTPError

        http, url = server(self.f)
        thread = Thread(target=http.serve_forever, daemon=True)
        thread.start()
        op = build_opener(ProxyHandler({}))
        try:
            req = Request(
                url + "profile",
                data=b"{}",
                headers={
                    "Content-Type": "application/json",
                    "Origin": url.rsplit("/", 2)[0],
                },
            )
            with op.open(req) as r:
                self.assertEqual(json.load(r)["person"], "mira")
            req.add_header("Origin", "null")
            with self.assertRaises(HTTPError) as err:
                op.open(req)
            err.exception.close()
            with patch.object(store, "inputs", side_effect=ValueError("withdrawn")):
                with self.assertRaises(HTTPError) as err:
                    op.open(url + "authority")
                self.assertNotIn(b"Mira", err.exception.read())
                err.exception.close()
        finally:
            http.shutdown()
            http.server_close()
            thread.join()

    def test_unregistered_aging_rate_and_shared_identity_reversal(self):
        self.act("register", person="guest", name="New visitor")
        self.assertIsNone(resolve(self.state(), "guest", age=25)["physical"])
        self.act("aging rule", person="guest", value="ordinary")
        self.assertEqual(resolve(self.state(), "guest", age=25)["physical"], [25, 25])
        self.act("aliases", person="kit", values=["Kit", "Finch", "Mira"])
        self.act("ingest", source="quays")
        self.assertIn("kit", self.claim("eyes")["suggestedSubjects"])
        self.act("aliases", person="kit", values=["Kit", "Finch"])
        self.act("ingest", source="quays")
        self.assertEqual(self.claim("eyes")["subject"], "mira")
