"""Offline component and actual executable-boundary tests using invented identifiers."""

import concurrent.futures
import subprocess
import tempfile
import unittest
from pathlib import Path
from PIL import Image
from decimal import Decimal
from .model import (
    ANIME,
    PUBLIC_STYLES,
    STILLS,
    amount,
    dump,
    economics,
    exact_total,
    filehash,
    finalization,
    forecast,
    identity,
    mappings,
    read,
    settings,
    sheet_settings,
    union_frames,
    validate,
    workspace,
)
from .rates import (
    art_cases,
    cash,
    compare,
    comparisons_from_journal,
    fictional_rates,
    import_quote,
    portable,
    rate,
)
from .journal import Journal
from .workspace import SCOPE
from .adapter import OfflineCLI, KlingRequest
from .art import fixture, build_packages, checked_package
from .footage import ingest


class Controls(unittest.TestCase):
    def test_reference_strategies_and_limits(self):
        for s in (
            dict(refs=[{"asset": "a", "feature": "hue"}]),
            dict(opening=None),
            dict(
                strategy="references",
                opening=None,
                closing=None,
                refs=[{"asset": str(i), "feature": "hue"} for i in range(11)],
            ),
        ):
            with self.assertRaises(ValueError):
                validate(dict(settings(), **s))
        for opts in (
            dict(resolution="720p"),
            dict(styleSource="personal"),
            dict(styleVersion="old"),
            dict(palette="mystery", protectPalette=True),
            dict(outputs=5),
            dict(seconds=46),
            dict(fixedRanges=True, tempo="rapid"),
            dict(tempo="one_take"),
        ):
            with self.assertRaises(ValueError):
                validate(dict(settings(), **opts))
        validate(dict(settings(), strategy="text", opening=None, closing=None))

    def test_sheet_and_finalization(self):
        for m in STILLS:
            for r in ("1K", "2K", "4K"):
                self.assertEqual(sheet_settings(m, r)["resolution"], r)
        with self.assertRaises(ValueError):
            sheet_settings(
                STILLS[0], "2K", [dict(asset=str(i), feature="grain") for i in range(6)]
            )
        self.assertIsNone(sheet_settings(STILLS[0])["attributes"]["face"])
        self.assertIsNone(finalization("sim-draft", {})["credits_exact"])
        with self.assertRaises(ValueError):
            finalization("sim-draft", {"prompt": "change"})

    def test_private_mapping_and_gap(self):
        obj = dict(
            version="invented-v",
            rows=[
                dict(local="S01", provider="paper-study"),
                dict(local="S02", provider=None),
            ],
        )
        self.assertEqual(
            mappings(obj, dict(version="invented-v", builtins=["paper-study"])),
            {"S01": "paper-study", "S02": None},
        )
        with self.assertRaises(ValueError):
            mappings(obj, PUBLIC_STYLES)

    def test_workspace_selection(self):
        a = dict(id="personal", owner="fixture", private=True, eligible=True)
        self.assertEqual(workspace("fixture", [a]), "personal")
        with self.assertRaises(ValueError):
            workspace("fixture", [a, dict(a, id="another")])
        with self.assertRaises(ValueError):
            workspace("other", [a])

    def test_cost_arithmetic(self):
        rates = fictional_rates()
        active = art_cases(rates)
        self.assertEqual(active["active"]["commission"], "5.25")
        self.assertEqual(active["paid"]["commission"], "25.25")
        self.assertEqual(art_cases(rates, 3)["paid"]["commission"], "65.25")
        self.assertIsNone(active["expired"]["commission"])
        for rs, v in [("1K", "3"), ("2K", "5.25"), ("4K", "8.25")]:
            self.assertEqual(
                exact_total(
                    [
                        rate(rates, "plugin", m, rs, None, "paid", style="film")
                        for m in STILLS
                    ]
                ),
                v,
            )
        for s in (5, 7):
            self.assertIsNone(rate(rates, "plugin", ANIME, "1080p", s, "paid"))
        self.assertIsNone(rate(rates, "cli", ANIME, "1080p", 8, "paid"))
        cap = economics("1200", "240", "20", 3, 6)
        self.assertEqual(
            (
                cap["free"],
                cap["attempts"],
                cap["shots"],
                cap["seconds"],
                cap["perSecond"],
            ),
            ("960", 48, 16, 96, "10"),
        )
        self.assertEqual(economics("1200", "240", "20", 3, 4)["perSecond"], "15")
        self.assertIsNone(economics("1", "0", "5", 1, 0)["perSecond"])
        self.assertEqual(union_frames([(0, 144), (0, 144), (0, 96)]), 144)
        with self.assertRaises(ValueError):
            amount(1.75)

    def test_forecast_cash_and_quote_comparison(self):
        shares = dict(
            motion=".4",
            reuse=".2",
            hold=".1",
            titles=".05",
            local=".1",
            unplanned=".15",
        )
        self.assertEqual(forecast(90, shares, 6, "20", 4)["exposure"], "480")
        self.assertIsNone(forecast(60, shares, 6, None, 1)["exposure"])
        self.assertIsNone(cash([("USD", "11")], "4")["convertedCAD"])
        self.assertEqual(
            cash(
                [("USD", "10"), ("CAD", "2")], "7", dict(date="fixture", USD_CAD="1.2")
            )["convertedCAD"],
            "14.0",
        )
        q = dict(
            route="cli",
            controls="test",
            unit="credit",
            billing="paid",
            vendor="fixture",
            observed=2,
            expires=10,
            price="4",
        )
        self.assertEqual(
            compare([q, dict(q, route="web", price="5")], 3)["least"], ["cli"]
        )
        self.assertIsNone(compare([q, dict(q, unit="USD")], 3)["least"])
        self.assertIsNone(compare([q], 10)["least"])


class Accounting(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="ferry budget ")
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name) / "journal.sqlite"
        self.j = Journal(self.path)
        self.addCleanup(self.j.close)
        self.s = dict(SCOPE)
        self.j.append(
            "opening", "snapshot", self.s, amount="20", asOf=1, validUntil=100
        )

    def grant(
        self, job="one", price="20", route="cli", expires=40, zero=False, scope=None
    ):
        s = scope or self.s
        plan = dict(
            shot="recognition",
            seconds=8,
            revision="v1",
            package="fixture",
            route=route,
            model="kling3_0",
        )
        self.j.quote(
            "q" + job,
            s,
            plan,
            price,
            1,
            expires,
            "entitlement" if zero else "paid",
            zero,
        )
        self.j.authorize(
            "a" + job, s, "q" + job, job, price, "100", expires, True, True
        )
        return plan

    def hold(self, job="one", at=2, **kw):
        plan = self.grant(job, **kw)
        self.j.reserve(self.s, job, "a" + job, plan, at)
        return plan

    def test_simultaneous_last_credits(self):
        plans = {job: self.grant(job) for job in ("one", "two")}

        def attempt(job):
            journal = Journal(self.path)
            try:
                journal.reserve(self.s, job, "a" + job, plans[job], 2)
                return 1
            except ValueError:
                return 0
            finally:
                journal.close()

        with concurrent.futures.ThreadPoolExecutor(2) as pool:
            self.assertEqual(sum(pool.map(attempt, plans)), 1)

    def test_no_cross_channel_duplicate(self):
        self.hold(price="4")
        p = self.grant("two", "4", route="website")
        with self.assertRaises(ValueError):
            self.j.reserve(self.s, "two", "atwo", p, 2)

    def test_changed_payload_and_expiry(self):
        p = self.hold(expires=8)
        for t, changed in [(3, dict(p, package="revised")), (8, p)]:
            with self.assertRaises(ValueError):
                self.j.intent(self.s, "one", t, changed)
        self.assertIn("one", self.j.view(self.s)["held"])

    def test_stale_snapshot_and_insufficient_balance(self):
        p = self.grant(price="21", expires=200)
        for t in (2, 110):
            with self.assertRaises(ValueError):
                self.j.reserve(self.s, "one", "aone", p, t)

    def test_refund_failure_duplicate_and_restart(self):
        p = self.hold()
        self.j.intent(self.s, "one", 3, p)
        self.j.uncertain(self.s, "one", "interrupted")
        reopened = Journal(self.path)
        self.addCleanup(reopened.close)
        self.assertEqual(reopened.view(self.s)["available"], 0)
        with self.assertRaises(ValueError):
            reopened.intent(self.s, "one", 4, p)
        for _ in range(2):
            reopened.receipt(self.s, "one", "sim-ref", "20", "posted")
        reopened.append("failed", "job-status", self.s, job="one", status="failed")
        self.assertEqual(reopened.view(self.s)["refunds"], 0)
        for _ in range(2):
            reopened.refund(self.s, "one", "ack", "1.75", "refund receipt")
        self.assertEqual(reopened.view(self.s)["available"], Decimal("1.75"))
        with self.assertRaises(ValueError):
            reopened.refund(self.s, "one", "more", "19", "extra")

    def test_snapshots_external_use_and_rollover(self):
        self.j.append("external", "outside", self.s, amount="5")
        self.j.append(
            "reconciled", "snapshot", self.s, amount="15", asOf=2, validUntil=120
        )
        self.assertEqual(self.j.view(self.s)["available"], 15)
        self.j.append("diff", "snapshot", self.s, amount="14", asOf=3, validUntil=120)
        self.assertEqual(self.j.view(self.s)["discrepancy"], -1)
        self.j.append(
            "ack", "reconciliation", self.s, evidence="outside balance reconciled"
        )
        self.hold(price="5", at=3)
        s2 = dict(self.s, period="next")
        self.j.append("next-open", "snapshot", s2, amount="24", asOf=1, validUntil=100)
        other = self.grant("next", "5", scope=s2)
        with self.assertRaises(ValueError):
            self.j.reserve(s2, "next", "anext", other, 4)
        self.j.resolve(self.s, "one", "operator confirmed no launch")
        self.j.reserve(s2, "next", "anext", other, 4)
        self.assertEqual(self.j.view(s2)["available"], 19)

    def test_outside_debit_between_reserve_and_intent(self):
        plan = self.hold()
        self.j.append("outside", "outside", self.s, amount="1")
        with self.assertRaises(ValueError):
            self.j.intent(self.s, "one", 3, plan)

    def test_actual_overrun_reconciles_without_erasing_charge(self):
        plan = self.hold(price="3")
        self.j.intent(self.s, "one", 3, plan)
        self.j.receipt(self.s, "one", "sim-posted", "4", "observed debit")
        self.assertIn("one", self.j.view(self.s)["unresolved"])
        self.j.resolve(self.s, "one", "operator reconciled posted overrun")
        self.assertEqual(self.j.view(self.s)["gross"], 4)
        self.assertFalse(self.j.view(self.s)["unresolved"])

    def test_zero_authorization_does_not_cover_add_ons(self):
        plan = self.grant(price="0", zero=True)
        entitlement = dict(self.s, active=True, expires=50, fingerprint=identity(plan))
        for op in ("reference-purchase", "finalize-1080p", "extra-take"):
            with self.assertRaises(ValueError):
                self.j.reserve(
                    self.s,
                    "one",
                    "aone",
                    dict(plan, operation=op),
                    2,
                    True,
                    entitlement,
                )

    def test_zero_mode_counter_and_paid_fallback(self):
        p = self.grant(price="0", zero=True)
        ent = dict(
            self.s,
            fingerprint=identity(p),
            active=True,
            expires=12,
            counter="shared-motion",
            limit=1,
        )
        for bad in (None, dict(ent, active=False), dict(ent, fingerprint="different")):
            with self.assertRaises(ValueError):
                self.j.reserve(self.s, "one", "aone", p, 2, True, bad)
        self.j.reserve(self.s, "one", "aone", p, 2, True, ent)
        with self.assertRaises(ValueError):
            self.j.intent(self.s, "one", 12, p, ent)
        self.j.intent(self.s, "one", 3, p, ent)
        self.j.receipt(self.s, "one", "sim-free", "0", "posted zero")
        p2 = self.grant("two", "0", zero=True)
        with self.assertRaises(ValueError):
            self.j.reserve(self.s, "two", "atwo", p2, 4, True, ent)
        paid = self.grant("three", "5")
        with self.assertRaises(ValueError):
            self.j.reserve(self.s, "three", "athree", paid, 4, True, ent)

    def test_unenforceable_zero_or_changed_recipient(self):
        p = self.grant(price="0")
        with self.assertRaises(ValueError):
            self.j.reserve(
                self.s,
                "one",
                "aone",
                p,
                2,
                True,
                dict(self.s, fingerprint=identity(p), active=True, expires=50),
            )
        with self.assertRaises(ValueError):
            self.j.reserve(dict(self.s, workspace="wrong"), "one", "aone", p, 2)

    def test_imported_settings_comparable_only_while_equivalent_and_current(self):
        for route, cost in (("cli", "4"), ("plugin", "3"), ("website", "5")):
            request = portable("ferry", settings(route))
            observation = dict(
                simulation=True,
                request=identity(request),
                owner=self.s["account"],
                workspace=self.s["workspace"],
                route=route,
                unit=self.s["unit"],
                mode="paid",
                amount=cost,
                observed=3,
                expires=12,
            )
            import_quote(
                self.j,
                self.s,
                request,
                observation,
                self.s["account"],
                self.s["workspace"],
            )
        self.assertEqual(comparisons_from_journal(self.j, 4)[0]["least"], ["plugin"])
        self.assertIsNone(comparisons_from_journal(self.j, 12)[0]["least"])
        request = portable("ferry", dict(settings("website"), drawings=8))
        import_quote(
            self.j,
            self.s,
            request,
            dict(observation, observed=4, request=identity(request)),
            self.s["account"],
            self.s["workspace"],
        )
        self.assertIsNone(comparisons_from_journal(self.j, 5)[0]["least"])

    def test_duplicate_portable_quotes(self):
        p = portable("local shot", settings())
        o = dict(
            request=identity(p),
            owner=self.s["account"],
            workspace=self.s["workspace"],
            route="plugin",
            unit="plan-credit",
            mode="paid",
            amount="1.75",
            observed=2,
            expires=20,
            simulation=True,
        )
        for _ in range(2):
            import_quote(self.j, self.s, p, o, self.s["account"], self.s["workspace"])
        self.assertEqual(len([1 for _, _, k, b in self.j.rows() if k == "quote"]), 1)
        self.assertFalse(self.j.view(self.s)["held"])
        with self.assertRaises(ValueError):
            import_quote(
                self.j,
                self.s,
                p,
                dict(o, workspace="other"),
                self.s["account"],
                self.s["workspace"],
            )


class ExecutableAndMedia(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="production with spaces ")
        self.addCleanup(self.tmp.cleanup)
        self.r = Path(self.tmp.name)
        r = self.r
        (r / "frames/usable").mkdir(parents=True)
        im = Image.new("RGB", (64, 36), "#86665a")
        im.save(r / "frames/usable/00000.png")
        im.save(r / "frames/usable/00001.png")
        fixture(r, r / "frames", [], 2)
        build_packages(r)
        self.sp = r / "double"
        (self.sp / "delivery").mkdir(parents=True)
        dump(
            self.sp / "simulation.json",
            dict(simulation=True, balance="50", price="20", next="usable"),
        )
        self.movie = self.sp / "delivery/usable.mp4"
        subprocess.run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-f",
                "lavfi",
                "-i",
                "testsrc2=size=64x36:rate=24",
                "-frames:v",
                "8",
                "-an",
                "-c:v",
                "libx264",
                "-pix_fmt",
                "yuv420p",
                self.movie,
            ],
            check=True,
        )
        self.contract = dict(size=[64, 36], frames=8, rate=[24, 1])
        self.cli = OfflineCLI(self.sp)
        entry, folder = checked_package(r, "kling")
        self.req = KlingRequest.load(folder)
        self.p = dict(
            route="cli",
            model="kling3_0",
            package=entry["fingerprint"],
            shot="fixture shot",
            revision="fixture",
            seconds=8,
        )
        self.j = Journal(r / "journal.sqlite")
        self.addCleanup(self.j.close)
        self.s = SCOPE
        self.j.append(
            "opening", "snapshot", self.s, amount="50", asOf=1, validUntil=100
        )
        self.j.quote("q", self.s, self.p, "20", 1, 20)
        self.j.authorize("a", self.s, "q", "j", "20", "20", 20, True, True)
        self.j.reserve(self.s, "j", "a", self.p, 2)

    def submit(self, at=3):
        return self.cli.create(
            self.req,
            "a",
            self.j,
            self.s,
            "j",
            at,
            self.p,
            lambda: checked_package(self.r, "kling")[0]["fingerprint"],
        )

    def test_cli_contract_complete_and_import(self):
        self.assertEqual(self.cli.inspect()["id"], "kling3_0")
        self.assertEqual(self.cli.cost(self.req), 20)
        self.assertEqual(self.cli.balance()["credits_exact"], "50")
        ref = self.submit()
        res = self.cli.poll(ref)
        dest = self.r / "returned local.mp4"
        self.cli.receive(res, dest)
        self.assertEqual(
            read(self.sp / "cost-proof.json")["input"],
            read(self.sp / "jobs" / (ref + ".json"))["input"],
        )
        rc = dict(simulation=True, sha256=filehash(dest), revision="v")
        self.assertEqual(
            ingest(self.r, dest, rc, "v", self.contract, {})["status"], "pending"
        )
        self.assertEqual(
            ingest(self.r, dest, rc, "new", self.contract, {})["status"], "quarantine"
        )

    def test_cli_timeout_is_bounded(self):
        with self.assertRaises((ValueError, TimeoutError, subprocess.TimeoutExpired)):
            self.cli.call("model", "get", "kling3_0", timeout=0)

    def test_revoke_between_cost_and_create(self):
        self.cli.cost(self.req)
        g = read(self.r / "permissions.json")
        g["opening@cli"]["active"] = False
        dump(self.r / "permissions.json", g)
        with self.assertRaises(ValueError):
            self.submit()
        self.assertFalse((self.sp / "jobs").exists())

    def test_output_changed_and_interrupted_download(self):
        ref = self.submit()
        res = self.cli.poll(ref)
        dest = self.r / "take.mp4"
        with self.assertRaises(ValueError):
            self.cli.receive(dict(res, sha256="wrong"), dest)
        with self.assertRaises(ValueError):
            self.cli.receive(
                dict(res, result_file="https://example.invalid/file"), dest
            )
        self.assertFalse(dest.exists())
        (self.req.package / "prompt.txt").write_text("Different")
        with self.assertRaises(ValueError):
            self.cli.cost(self.req)

    def test_lost_ack_bounded_poll_no_retry(self):
        conf = read(self.sp / "simulation.json")
        dump(self.sp / "simulation.json", dict(conf, lostAck=True))
        with self.assertRaises(ValueError):
            self.submit()
        with self.assertRaises(ValueError):
            self.submit()
        self.assertEqual(len(list((self.sp / "jobs").iterdir())), 1)
        with self.assertRaises(TimeoutError):
            self.cli.poll("sim-job-1", 1)
        self.assertIn("j", self.j.view(self.s)["held"])

    def test_swatch_dependency_and_malformed_import(self):
        before = read(self.r / "assets.json")
        assets = read(self.r / "assets.json")
        assets["prop"]["revision"] = "changed"
        dump(self.r / "assets.json", assets)
        with self.assertRaises(ValueError):
            checked_package(self.r, "kling")
        self.assertEqual(assets["location"], before["location"])
        bad = self.r / "bad.mp4"
        bad.write_bytes(b"not a film")
        res = ingest(
            self.r,
            bad,
            dict(simulation=True, sha256=filehash(bad), revision="v"),
            "v",
            self.contract,
            {},
        )
        self.assertEqual(res["status"], "quarantine")
        self.assertEqual(
            filehash(self.r / "imports" / res["digest"] / "original.mp4"), filehash(bad)
        )
