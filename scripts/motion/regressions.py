"""Noncreative unit and operator-boundary regressions. No encoder, renderer, reader or service."""

import copy
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from production.model import identity, filehash
from . import operator
from .spec import (
    LEAD,
    STOP,
    COUNT,
    substitute,
    exposure,
    fold,
    trajectory,
    technical,
    resolve,
)
from .rehearsal import exercise


class Rules(unittest.TestCase):
    def test_fault_matrix(self):
        cases = exercise()
        self.assertGreaterEqual(len(cases), 25)
        self.assertTrue(all(c["matched"] for c in cases))

    def test_half_open_and_handles(self):
        original = list(range(LEAD, STOP))
        edited = substitute(original, [-1] * COUNT)
        self.assertEqual(edited[707 - LEAD : 709 - LEAD], [707, -1])
        self.assertEqual(edited[779 - LEAD : 781 - LEAD], [-1, 780])
        self.assertEqual(original, list(range(LEAD, STOP)))
        for n in (71, 73):
            with self.assertRaises(ValueError):
                substitute(original, [0] * n)

    def test_missing_and_positive_observations(self):
        self.assertEqual(exposure([0] * 72, "new", "old")["outcome"], "unknown")
        obs = [None] * 72
        obs[71] = 1
        self.assertEqual(exposure(obs, "r", "r")["value"], [[71, 72]])
        self.assertEqual(fold([None] * COUNT)["outcome"], "unknown")
        self.assertEqual(trajectory([], [], [])["outcome"], "unknown")

    def test_nominal_boundary_spec(self):
        cases = [("A", 15), ("B", 15), ("B-short", 15)]
        shots = {}
        plans = []
        for cut, n in cases:
            batch = []
            for i in range(n):
                s = dict(
                    id=f"{cut}-{i:02}",
                    start=i * 100 + 2000,
                    end=i * 100 + 2100,
                    source=0,
                    blocks=["b"],
                    revision="revision",
                    key="other",
                )
                if i == 3:
                    s.update(start=696, end=960, source=216, key="cross-03")
                batch.append(s)
            shots[cut] = dict(
                shots=batch,
                fps=[24, 1],
                ranges={"crossing": 480},
                firstReadable=239,
                clue=288,
            )
        for i in range(15):
            a = shots["A"]["shots"][i]
            plans.append(
                dict(
                    shot=a["key"],
                    dependencies=["b"],
                    frames=a["end"] - a["start"],
                    uses=[[cut, shots[cut]["shots"][i]["id"]] for cut, _ in cases],
                )
            )
        for i in (0, 1):
            moved = plans[i]["uses"].pop()
            plans.append(dict(plans[i], uses=[moved]))
        m = dict(editions=shots)
        p = dict(schema="animatic/planning-015.v1", uniqueSetups=17, shots=plans)
        prod = dict(cuts=copy.deepcopy(shots))
        self.assertEqual(resolve(m, p, prod, "r", "r")[1], 480)
        with self.assertRaises(ValueError):
            resolve(m, p, prod, "old", "r")
        for key, bad in [("id", "wrong"), ("start", 710), ("source", 215)]:
            changed = copy.deepcopy(m)
            changed["editions"]["A"]["shots"][3][key] = bad
            with self.assertRaises(ValueError):
                resolve(changed, p, prod, "r", "r")
        shifted = copy.deepcopy(prod)
        shifted["cuts"]["A"]["shots"][3]["revision"] = "old"
        with self.assertRaises(ValueError):
            resolve(m, p, shifted, "r", "r")
        duplicate = copy.deepcopy(p)
        duplicate["shots"][0]["uses"].append(duplicate["shots"][0]["uses"][0])
        with self.assertRaises(ValueError):
            resolve(m, duplicate, prod, "r", "r")

    def test_presentation_flags(self):
        v = dict(
            codec_type="video",
            codec_name="h264",
            time_base="1/1200",
            avg_frame_rate="24/1",
            duration_ts=3600,
            width=640,
            height=360,
        )
        pts = [i * 50 for i in range(72)]
        for change in [
            dict(tags=dict(rotate="90")),
            dict(sample_aspect_ratio="4:3"),
            dict(duration_ts=3599),
        ]:
            self.assertEqual(technical([dict(v, **change)], pts)["outcome"], "fail")
        self.assertEqual(technical([v], pts)["outcome"], "pass")


class Receipt(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="motion test with spaces ")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / "desk").mkdir()
        self.fixture = self.root / "test-buffer"
        self.fixture.write_bytes(b"noncreative test bytes")
        self.case = {"case": "edition"}
        mocked = patch.object(operator, "checked", return_value=self.case)
        mocked.start()
        self.addCleanup(mocked.stop)

    def test_malformed_and_wrong_revision_are_immutable(self):
        for binding in ("wrong", "edition"):
            r = operator.intake(self.root, self.fixture, binding)
            self.assertEqual(r["status"], "quarantine")
            self.assertEqual(r, operator.intake(self.root, self.fixture, binding))
            self.assertEqual(
                self.fixture.read_bytes(),
                (self.root / "intake" / r["digest"] / "original.mp4").read_bytes(),
            )
        self.assertEqual(len(list((self.root / "intake").iterdir())), 1)
        self.assertFalse((self.root / "selected.json").exists())

    def test_duplicate_return_and_changed_candidate(self):
        # Test the receipt transaction with byte buffers, without creating or accepting an artistic image.
        proof = dict(
            outcome="pass", reason="Test contract", value=dict(dimensions=[16, 9])
        )
        with (
            patch.object(
                operator, "inspect", return_value=([], list(range(COUNT)), proof)
            ),
            patch.object(
                operator,
                "frames",
                side_effect=lambda *a: enumerate([b"unit buffer"] * COUNT),
            ),
            patch.object(
                operator, "save_frame", side_effect=lambda p, b, *args: p.write_bytes(b)
            ),
            patch.object(operator, "publish"),
        ):
            r = operator.intake(self.root, self.fixture, "edition")
            self.assertEqual(r["status"], "pending")
            self.assertEqual(r, operator.intake(self.root, self.fixture, "edition"))
            self.assertEqual(
                len(list((self.root / "intake" / r["digest"]).glob("receipt-*"))), 1
            )
            self.fixture.write_bytes(b"distinct unit buffer")
            other = operator.intake(self.root, self.fixture, "edition")
            self.assertNotEqual(r["digest"], other["digest"])
            self.assertNotEqual(
                identity([r["case"], r["digest"]]),
                identity([other["case"], other["digest"]]),
            )
            (self.root / "desk" / r["directory"] / "37.png").write_bytes(b"changed")
            with self.assertRaises(ValueError):
                operator.use_candidate(self.root, self.case, r)

    def test_stale_caption_pin(self):
        from .case import verify

        f = self.root / "captions.vtt"
        f.write_text("WEBVTT")
        pins = {str(f): filehash(f)}
        verify(pins)
        f.write_text("WEBVTT\nchanged")
        with self.assertRaises(ValueError):
            verify(pins)
