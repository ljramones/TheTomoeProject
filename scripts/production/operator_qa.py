"""Exercise a disposable rehearsal through its HTTP, manual and portable-exchange entry points."""

import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time
from urllib.error import HTTPError
from urllib.request import build_opener, ProxyHandler, Request

from .model import identity, need, read, settings
from .rates import portable
from .workspace import ROOT, STORE, SCOPE, summary
from .operations import (
    manual_exchange,
    manual_media,
    manual_settlement,
    manual_intent,
    change_swatch,
    account_event,
)


def qualify(source):
    with tempfile.TemporaryDirectory(
        prefix="operator qualification ", dir=STORE
    ) as temp:
        root = Path(temp)
        shutil.copytree(
            source,
            root,
            dirs_exist_ok=True,
            ignore=shutil.ignore_patterns(
                "operator.json",
                "private-mapping.json",
                "qa *",
                "proxy-frames",
                "cli-double",
                "imports",
                "attempt-*.mp4",
            ),
        )
        summary(root)
        proc = subprocess.Popen(
            [
                sys.executable,
                "-B",
                str(ROOT / "scripts/production-demo.py"),
                "serve",
                "--workspace",
                str(root),
            ],
            stdout=subprocess.PIPE,
            text=True,
        )
        client = build_opener(ProxyHandler({}))
        try:
            origin = proc.stdout.readline().strip().rstrip("/")
            need(origin.startswith("http://127.0.0.1:"), "Local desk did not start")

            def get(path, **headers):
                return client.open(Request(origin + path, headers=headers), timeout=10)

            session = json.load(get("/session"))

            def post(body, host):
                with client.open(
                    Request(
                        origin + "/operation",
                        data=json.dumps(body).encode(),
                        headers={
                            "Content-Type": "application/json",
                            "X-Desk-Token": session["token"],
                            "Origin": host,
                        },
                    ),
                    timeout=10,
                ) as r:
                    return json.load(r)["result"]

            def refused(operation, status):
                try:
                    operation()
                except HTTPError as e:
                    need(e.code == status, "Unexpected refusal")
                    e.close()
                    return
                raise ValueError("Unsafe request accepted")

            refused(lambda: get("/../journal.sqlite"), 404)
            refused(
                lambda: post(dict(action="decision", field="cut", choice="A"), "null"),
                403,
            )
            with get("/media/B-short.mp4", Range="bytes=0-31") as r:
                need(r.status == 206 and len(r.read()) == 32, "Media range failed")
            decision = dict(action="decision", field="cut", choice="B-short")
            need(post(decision, origin)["cut"] == "B-short", "Save failed")
            need(
                post(dict(action="undo", field="cut"), origin)["cut"] == "A",
                "Undo failed",
            )
            package = dict(
                action="package",
                template="manual",
                text="Track the ferry from shore. End on the still hood.",
                release=False,
            )
            refused(lambda: post(package, origin), 400)
            saved = post(dict(package, release=True), origin)
            need(
                (root / saved / "prompt.txt").read_text() == package["text"],
                "Edited package lost wording",
            )
            example = read(root / "handoff-examples/quote.json")
            first = post(dict(action="quote", **example), origin)
            need(
                first == post(dict(action="quote", **example), origin),
                "Portable import duplicated",
            )
        finally:
            proc.terminate()
            proc.wait(timeout=10)
            proc.stdout.close()
        job = "operator-review-1"
        manual_intent(root, job, "18", "18", "78")
        receipt = read(root / "handoff-examples/receipt.json")
        manual_settlement(root, receipt)
        manual_settlement(root, receipt)
        media = read(root / "handoff-examples/media.json")
        movie = root / "desk/media/usable.mp4"
        need(
            manual_media(root, movie, media)["status"] == "pending",
            "Website return failed",
        )
        need(
            manual_media(root, movie, dict(media, revision="old"))["status"]
            == "quarantine",
            "Stale return accepted",
        )
        for route, unit in (
            ("plugin", "plan-credit"),
            ("direct-kling", "kling-unit"),
            ("prepaid-api", "USD"),
        ):
            packet = portable("local-study", settings(route))
            now = int(time.time())
            obs = dict(
                simulation=True,
                request=identity(packet),
                owner=SCOPE["account"],
                workspace=SCOPE["workspace"],
                unit=unit,
                route=route,
                mode="paid",
                amount="1.25",
                observed=now,
                expires=now + 30,
            )
            qid = manual_exchange(root, packet, obs)
            label = "example-" + route
            external = dict(
                receipt,
                route=route,
                unit=unit,
                job=label,
                providerJob=label,
                quoteId=qid,
                requestLabel=packet["label"],
                observed=now,
                debit="1.25",
            )
            manual_settlement(root, external)
            manual_settlement(root, external)
            need(
                manual_media(
                    root, movie, dict(media, route=route, job=label, providerJob=label)
                )["status"]
                == "pending",
                "External observation import failed",
            )
        account_event(
            root,
            dict(
                simulation=True,
                id="disposable-valuation",
                kind="valuation",
                observed=int(time.time()),
                evidence="Local test",
                fx=dict(date="2026-01-01", USD_CAD="1.30"),
                allocatedFee=dict(currency="USD", amount="2"),
            ),
            "account-event",
        )
        valuation = summary(root)["cash"]
        need(
            valuation["convertedCAD"] == "26.3250"
            and valuation["cash"]["USD"] == "20.25"
            and valuation["subscription"]["USD"] == "19",
            "Cash costs or allocation double counted",
        )
        change_swatch(root)
        result = summary(root)
        need(
            not result["plans"]["manual"]["eligible"]
            and all(t["requiresReview"] for t in result["receipts"])
            and result["account"]["gross"] == "78",
            "Dependency review changed costs or remained releasable",
        )
        print(
            "Disposable localhost, website receipt, all comparison channels, duplicate imports, private wording, stale returns and revocation passed."
        )
