"""Build an isolated production-room rehearsal from an actual local storyboard edition."""

import json
import os
import shutil
import subprocess
import tempfile
import time
from fractions import Fraction
from pathlib import Path
from PIL import Image, ImageDraw
from decimal import Decimal
from .model import (
    amount,
    decimalstr,
    dump,
    economics,
    filehash,
    forecast,
    identity,
    need,
    read,
    settings,
)
from .art import fixture, build_packages, checked_package
from .footage import rail, clip, ff, ingest, conform
from .adapter import OfflineCLI, KlingRequest
from .journal import Journal
from .rates import (
    art_cases,
    fictional_rates,
    portable,
    compare,
    cash,
    import_quote,
    comparisons_from_journal,
)

ROOT = Path(__file__).resolve().parents[2]
STORE = ROOT / "workfiles/production-015"
ASSETS = ROOT / "src/main/resources/tomoe/production"
SCOPE = dict(
    simulation=True,
    account="fixture-owner",
    workspace="fixture-private",
    period="rehearsal-one",
    unit="plan-credit",
)


def hardlink(p, q):
    if not q.exists():
        os.link(p, q)


def board_root(root):
    b = (root / read(root / "source.json")["relative"]).resolve(strict=True)
    need(
        b.is_relative_to((ROOT / "workfiles/storyboards").resolve()),
        "Select a local invented board",
    )
    return b


def make_takes(root, board, railmap):
    e = railmap["cuts"]["A"]
    rate = Fraction(*e["rate"])
    hero = next(s for s in e["shots"] if s["key"] == "cross-03")
    count = int(rate * 8)
    keep = int(rate * 6)
    left = int(rate / 2)
    need(
        count <= hero["end"] - hero["start"] and count > left + keep,
        "Eight-second study does not fit",
    )
    source = (board / read(board / "private/source.json")["relative"]).resolve(
        strict=True
    )
    frames = root / "proxy-frames"
    frames.mkdir()
    start = hero["source"]
    subprocess.run(
        [
            "java",
            "-Djava.awt.headless=true",
            "-Xmx800m",
            "-cp",
            str(ROOT / "target/tomoe.jar"),
            "tomoe.direction.ProductionProxy",
            str(source),
            str(frames),
            str(start),
            str(count),
        ],
        check=True,
    )
    faults = read(frames / "model-checks.json")
    media = root / "desk/media"
    spool = root / "cli-double"
    (spool / "delivery").mkdir(parents=True)
    known = {}
    expected = dict(frames=count, size=[1920, 1080], rate=e["rate"])
    dump(root / "media-contract.json", expected)
    for take in ("usable", "exposure", "timing"):
        dest = spool / "delivery" / (take + ".mp4")
        ff(
            "-framerate",
            str(rate),
            "-i",
            frames / take / "%05d.png",
            "-vf",
            "scale=1920:1080",
            "-an",
            "-c:v",
            "libx264",
            "-threads",
            "3",
            "-preset",
            "fast",
            "-crf",
            "17",
            "-pix_fmt",
            "yuv420p",
            "-map_metadata",
            "-1",
            dest,
        )
        h = filehash(dest)
        known[h] = dict(
            take=take,
            probes=[f for f in faults if f["take"] == take],
            framesInspected=count,
            scope="Known locally rendered geometry only",
        )
        hardlink(dest, media / (take + ".mp4"))
    dump(root / "known-takes.json", known)
    dump(
        spool / "simulation.json",
        dict(simulation=True, balance="1200", price="20", next="usable"),
    )
    refs = next(
        s["referenceRoles"]
        for s in read(board / "private/015-planning.json")["shots"]
        if s["shot"] == "cross-03"
    )
    fixture(root, frames, refs, count)
    plans = build_packages(root)
    retained = [hero["start"] + left, hero["start"] + left + keep]
    for k, ed in railmap["cuts"].items():
        sh = next(s for s in ed["shots"] if s["key"] == "cross-03")
        need(
            sh["asset"] == hero["asset"] and sh["refs"] == hero["refs"],
            "Independent use assessment needed",
        )
        hardlink(board / "player/media" / (k + ".mp4"), media / (k + ".mp4"))
        hardlink(board / "player/media" / (k + ".vtt"), media / (k + ".vtt"))
        a, b = ed["departure"]
        clip(media / (k + ".mp4"), a, b - a, rate, media / ("departure-" + k + ".mp4"))
    import wave
    import numpy as np
    from animatic.timeline import sample_at

    levels = {}
    for k, ed in railmap["cuts"].items():
        a, b = ed["departure"]
        with wave.open(str(board / "private" / ("audio-" + k) / "mix.wav")) as wav:
            wav.setpos(sample_at(a, rate))
            samples = (
                np.frombuffer(
                    wav.readframes(sample_at(b, rate) - sample_at(a, rate)), dtype="<i2"
                ).astype(float)
                / 32768
            )
        levels[k] = float(np.sqrt(np.mean(samples**2)))
    target = min(levels.values())
    for k, loudness in levels.items():
        src = media / ("departure-" + k + ".mp4")
        tmp = media / ("matched-" + k + ".mp4")
        ff(
            "-i",
            src,
            "-map",
            "0:v:0",
            "-map",
            "0:a:0",
            "-c:v",
            "copy",
            "-af",
            f"volume={target / loudness:.12f}",
            "-c:a",
            "aac",
            "-ar",
            "48000",
            "-ac",
            "2",
            "-map_metadata",
            "-1",
            tmp,
        )
        tmp.replace(src)
    railmap["comparison"]["rmsGains"] = {k: target / v for k, v in levels.items()}
    a, b = railmap["cuts"]["B-short"]["departure"]
    longEnd = railmap["cuts"]["B"]["departure"][1]
    ff(
        "-i",
        media / "departure-B-short.mp4",
        "-i",
        media / "departure-B.mp4",
        "-filter_complex",
        f"[0:v]tpad=stop_mode=clone:stop_duration={float((longEnd - b) / rate)}[v]",
        "-map",
        "[v]",
        "-map",
        "1:a:0",
        "-c:v",
        "libx264",
        "-pix_fmt",
        "yuv420p",
        "-c:a",
        "copy",
        "-map_metadata",
        "-1",
        media / "departure-hold.mp4",
    )
    railmap["comparison"]["hold"] = dict(
        scope="Simulated local hold study only",
        heldFrames=longEnd - b,
        rights="No provider permission",
        picture="Ferry and hand freeze; original long sound continues",
    )
    dump(root / "edit.json", railmap)
    study_start, study_end = railmap["checks"]["studyRange"]
    crossing = e["episode"]["crossing"]
    audio_trim = f"atrim=start_sample={sample_at(crossing + study_start, rate)}:end_sample={sample_at(crossing + study_end, rate)},asetpts=PTS-STARTPTS"
    for look in ("painted", "dark"):
        ff(
            "-i",
            board / "player/media" / (look + ".mp4"),
            "-i",
            media / "A.mp4",
            "-map",
            "0:v:0",
            "-map",
            "1:a:0",
            "-c:v",
            "copy",
            "-af",
            audio_trim,
            "-c:a",
            "aac",
            "-ar",
            "48000",
            "-ac",
            "2",
            "-map_metadata",
            "-1",
            media / (look + ".mp4"),
        )
    for f in ("opening", "closing", "cast", "location", "prop"):
        hardlink(root / "art" / (f + ".png"), media / (f + ".png"))
    clip(media / "A.mp4", hero["start"], count, rate, media / "board.mp4")
    source_index = e["clue"] - hero["start"]
    # Three comparisons share the same camera time; use the actual fault instant for the discontinuity.
    sheet = Image.new("RGB", (1200, 520), "#152621")
    draw = ImageDraw.Draw(sheet)
    for col, take in enumerate(("usable", "exposure", "timing")):
        f = source_index if take != "timing" else count // 2
        for row, p in enumerate(
            (
                board / "private/reel-A" / f"{hero['start'] + f:05}.png",
                frames / take / f"{f:05}.png",
            )
        ):
            with Image.open(p) as im:
                sheet.paste(
                    im.convert("RGB").resize((390, 219)), (col * 400 + 5, row * 259 + 6)
                )
            draw.text(
                (col * 400 + 7, row * 259 + 232),
                f"{'Board' if row == 0 else 'Simulated ' + take}   /   edit {hero['start'] + f}",
                fill="white",
            )
    sheet.save(media / "takes.png")
    return dict(
        shot=hero["id"],
        revision=identity([hero, refs, plans["kling"]["fingerprint"]]),
        source=start,
        requested=count,
        desired=keep,
        retained=retained,
        handles=[left, count - left - keep],
        fps=e["rate"],
        clueLocal=source_index,
        appearance=refs,
    )


def exercise(root, hero, railmap):
    j = Journal(root / "journal.sqlite")
    scope = SCOPE
    clock = int(time.time())
    for key, kind, fields in [
        (
            "balance",
            "snapshot",
            dict(
                amount="1200",
                asOf=clock,
                validUntil=clock + 86400,
                confidence="invented",
            ),
        ),
        ("allowance", "plan-allowance", dict(amount="1000", source="fictional plan")),
        ("protect", "allocation", dict(amount="240")),
        ("labour", "operator-time", dict(minutes=12, rate=None)),
        ("wait", "provider-wait", dict(minutes=4)),
        (
            "fee",
            "subscription-cash",
            dict(amount="19", currency="USD", source="fictional fee"),
        ),
    ]:
        j.append(
            key,
            kind,
            dict(scope, unit="USD") if kind == "subscription-cash" else scope,
            observed=clock,
            confidence="fixture",
            **{k: v for k, v in fields.items() if k != "confidence"},
        )
    spool = root / "cli-double"
    cli = OfflineCLI(spool)
    cli.inspect()
    cli.balance()
    expected = read(root / "media-contract.json")
    known = read(root / "known-takes.json")
    receipts = []
    for i, name in enumerate(("exposure", "timing", "usable"), 1):
        channel = "website" if i == 1 else "cli"
        pkg, folder = checked_package(root, "manual" if i == 1 else "kling")
        job = f"attempt-{i}"
        plan = dict(
            route=channel,
            model=pkg["settings"]["model"],
            package=pkg["fingerprint"],
            shot=hero["shot"],
            revision=hero["revision"],
            settings=identity(pkg["settings"]),
            seconds=8,
            scene="crossing",
            episode=1,
            project="ferry-rehearsal",
        )
        qid = "quote-" + job
        aid = "auth-" + job
        config = read(spool / "simulation.json")
        config["next"] = name
        dump(spool / "simulation.json", config)
        req = KlingRequest.load(folder) if channel == "cli" else None
        price = cli.cost(req) if req else amount("20")
        j.quote(qid, scope, plan, price, clock, clock + 60)
        j.authorize(aid, scope, qid, job, "20", "60", clock + 50, True, True)
        j.reserve(scope, job, aid, plan, clock)
        if req:
            ref = cli.create(
                req,
                aid,
                j,
                scope,
                job,
                clock,
                plan,
                lambda: checked_package(root, "kling")[0]["fingerprint"],
            )
            res = cli.poll(ref)
            path = root / (job + ".mp4")
            cli.receive(res, path)
        else:
            j.intent(scope, job, clock, plan)
            ref = "sim-manual-take-one"
            path = spool / "delivery" / (name + ".mp4")
        receipt = dict(
            simulation=True,
            sha256=filehash(path),
            revision=hero["revision"],
            job=job,
            providerJob=ref,
        )
        r = ingest(root, path, receipt, hero["revision"], expected, known)
        need(r["status"] == "pending", "Fixture import failed")
        decision = "reject" if r["modelEvidence"]["probes"] else "usable"
        j.receipt(scope, job, ref, price, "simulated posted debit")
        j.receipt(scope, job, ref, price, "simulated posted debit")
        j.append(
            "review-" + job,
            "take",
            scope,
            job=job,
            frames=expected["frames"],
            decision=decision,
            digest=r["digest"],
            review="Simulated every-frame operator decision, not a human screening",
            revision=hero["revision"],
        )
        receipts.append(dict(**r, decision=decision, channel=channel, job=job))
    usable = receipts[-1]
    need(usable["decision"] == "usable", "Missing approved fixture")
    for k in railmap["cuts"]:
        j.append(
            "use-" + k,
            "use",
            scope,
            job="attempt-3",
            cut=k,
            permission="simulated use in this edit only",
            shotRevision=next(
                s["revision"]
                for s in railmap["cuts"][k]["shots"]
                if s["key"] == "cross-03"
            ),
            asset=usable["digest"],
            start=hero["handles"][0],
            end=hero["handles"][0] + hero["desired"],
            revision=hero["revision"],
        )
    j.export(root / "desk/journal.csv")
    j.close()
    dump(root / "receipts.json", receipts)
    return usable


def summary(root):
    j = Journal(root / "journal.sqlite")
    v = j.view(SCOPE)
    ed = read(root / "edit.json")
    hero = read(root / "hero.json")
    out = dict(
        simulation=True,
        hero=hero,
        cuts={},
        comparison=ed["comparison"],
        planningSetups=ed["planningSetups"],
        uniqueContent=len(ed["groups"]),
        checks=ed["checks"],
        plans=read(root / "packages.json"),
        assets=read(root / "assets.json"),
        receipts=read(root / "receipts.json"),
        conform=read(root / "conform.json"),
        metrics=j.metrics(SCOPE, 24),
        account={
            k: decimalstr(val) if isinstance(val, Decimal) else val
            for k, val in v.items()
            if k not in ("held", "unresolved")
        },
        cases=art_cases(fictional_rates()),
        three=art_cases(fictional_rates(), 3),
        capacity=economics("1200", "240", "20", 3, 6),
        journal=[dict(id=i, kind=k, **b) for _, i, k, b in j.rows()],
        decisions={},
    )
    balances = [
        (b["unit"], b["amount"])
        for _, _, k, b in j.rows()
        if k in ("expense", "subscription-cash")
        or (k == "outside" and b.get("source") == "prepaid-api")
    ]
    valuation = next((b for _, _, k, b in reversed(j.rows()) if k == "valuation"), {})
    out["cash"] = cash(balances, valuation.get("allocatedFee"), valuation.get("fx"))
    out["cash"]["subscription"] = cash(
        [
            (b["currency"], b["amount"])
            for _, _, k, b in j.rows()
            if k == "subscription-cash"
        ]
    )["cash"]
    out["pending"] = dict(
        held={key: decimalstr(n) for key, n in v["held"].items()},
        unresolved=v["unresolved"],
    )
    out["operatorMinutes"] = sum(
        float(b["minutes"]) for _, _, k, b in j.rows() if k == "operator-time"
    )
    out["waitMinutes"] = sum(
        float(b["minutes"]) for _, _, k, b in j.rows() if k == "provider-wait"
    )
    out["reviewsNeeded"] = [
        b["affected"] for _, _, k, b in j.rows() if k == "dependency-review"
    ]
    out["categories"] = {
        "new generation": "Three charged rehearsal attempts for one six-second recognition selection.",
        "intentional hold": "Optional still extension; changes visible action.",
        "local rendering/composite": "Remainder of the recognition shot, departure and other directed shots.",
        "blocked": "Provisional scenes require design and destination approval.",
        "existing usable take": "The accepted interval may be reused across all three modelled cuts.",
    }
    for name, entry in out["plans"].items():
        folder = root / entry["path"]
        entry["outgoing"] = read(folder / "settings.json")
        entry["wording"] = (folder / "prompt.txt").read_text()
        entry["hashes"] = {p.name: filehash(p) for p in folder.iterdir()}
        try:
            checked_package(root, name)
            entry["eligible"] = True
        except (ValueError, KeyError, OSError):
            entry["eligible"] = False
    for _, _, kind, b in j.rows():
        if kind == "decision":
            out["decisions"][b["field"]] = b["choice"]
    out["hist"] = (
        read(root / "operator.json") if (root / "operator.json").exists() else None
    )
    if out["hist"]:
        out["historicalCases"] = art_cases(out["hist"]["rates"])
        out["three"] = art_cases(out["hist"]["rates"], 3)
    out["forecasts"] = [
        forecast(
            s,
            dict(
                motion="0.4",
                reuse="0.2",
                hold="0.1",
                titles="0.05",
                local="0.1",
                unplanned="0.15",
            ),
            6,
            "20",
            t,
        )
        for s in (60, 90, 1440)
        for t in (1, 2, 4)
    ]
    for k, e in ed["cuts"].items():
        out["cuts"][k] = dict(
            **e,
            sharedCost=out["metrics"]["net"],
            incremental="0",
            unpriced=sum(s["classification"] == "blocked" for s in e["shots"]),
        )
    for receipt in out["receipts"]:
        packet = "manual" if receipt["channel"] == "website" else "kling"
        receipt["requiresReview"] = not out["plans"][packet]["eligible"]
    out["exchange"] = read(root / "exchange.json")
    out["comparators"] = read(root / "comparators.json")
    out["importedComparisons"] = comparisons_from_journal(j, int(time.time()))
    out["union"] = dict(
        placements=sum(len(e["shots"]) for e in ed["cuts"].values()),
        newAttempts=3,
        uniqueRetained=out["metrics"]["uniqueSeconds"],
        historicalCharge=out["metrics"]["net"],
        additionalToSwitch="0",
        fullEstimate=None,
    )
    j.export(root / "desk/journal.csv")
    j.close()
    # Keep private provenance, historical observations and simulations local to the desk.
    (root / "desk/data.js").write_text(
        "window.production="
        + json.dumps(out, ensure_ascii=True, allow_nan=False, separators=(",", ":"))
        + ";\n"
    )
    return out


def prepare(board, operator=None):
    STORE.mkdir(parents=True, exist_ok=True)
    root = Path(tempfile.mkdtemp(prefix="ferry production ", dir=STORE))
    (root / "desk/media").mkdir(parents=True)
    board = board.resolve(strict=True)
    need(
        board.is_relative_to((ROOT / "workfiles/storyboards").resolve()),
        "Fresh 014 export in this worktree required",
    )
    dump(
        root / "source.json",
        dict(
            relative=os.path.relpath(board, root),
            manifest=filehash(board / "private/manifest.json"),
        ),
    )
    edits = rail(board)
    dump(root / "edit.json", edits)
    hero = make_takes(root, board, edits)
    dump(root / "hero.json", hero)
    usable = exercise(root, hero, edits)
    dump(
        root / "conform.json",
        conform(
            board,
            root,
            edits["cuts"]["A"],
            root / "imports" / usable["digest"] / "original.mp4",
            hero["retained"],
            hero["handles"][0],
        ),
    )
    if operator:
        hist = read(operator)
        need(
            hist.get("schema") == "production.operator.v1" and hist["liveSpend"] == "0",
            "Invalid private planning snapshot",
        )
        dump(root / "operator.json", hist)
    packet = portable("shore-recognition", settings())
    dump(root / "exchange.json", packet)
    dump(root / "desk/request.json", packet)
    quotes = []
    j = Journal(root / "journal.sqlite")
    for route, cost in [("plugin", "19"), ("cli", "20"), ("website", "21")]:
        # Same hypothetical model/controls, separate channel observations. A different model is ineligible.
        s = settings(route, "kling3_0")
        s.update(mode="std", resolution="unspecified")
        p = portable("shore-recognition", s)
        obs = dict(
            simulation=True,
            request=identity(p),
            owner=SCOPE["account"],
            workspace=SCOPE["workspace"],
            route=route,
            unit=SCOPE["unit"],
            mode="paid",
            amount=cost,
            observed=1000,
            expires=1100,
        )
        import_quote(j, SCOPE, p, obs, SCOPE["account"], SCOPE["workspace"])
        quotes.append(
            dict(
                route=route,
                price=cost,
                observed=1000,
                expires=1100,
                controls=identity([p["model"], p["controls"]]),
                unit=SCOPE["unit"],
                vendor="Higgsfield",
                billing="paid",
            )
        )
    j.close()
    dump(
        root / "comparators.json",
        dict(
            rows=quotes,
            comparison=compare(quotes, 1020),
            live="Unverified",
            alternates=[
                "Direct Kling · separate vendor units, no quote",
                "Prepaid API · separate funding, no quote",
            ],
        ),
    )
    manual = root / "manual-website"
    manual.mkdir()
    _, packet_folder = checked_package(root, "manual")
    shutil.copytree(packet_folder, manual / "outgoing")
    (manual / "READ-ME.txt").write_text(
        "OFFLINE SIMULATION ONLY. No submission or upload is authorized.\n"
        "1. Review settings.json, prompt.txt and the two neutral boundary images in outgoing. Use this revision only.\n"
        "2. In a separately authorized pilot, verify the personal owner and effective private website workspace before displaying a price. Quoting references can transfer them.\n"
        "3. Record exact model, controls, currency or credits, billing mode, adjustment, time, expiry and quote. Stop if they differ.\n"
        "4. A separate single-use ceiling and transfer release precede any submission. A CLI or plugin authorization cannot be reused here.\n"
        "5. Match the returned local movie, job reference and actual debit to this revision; inspect every sensitive frame and both joins.\n"
    )
    dump(
        manual / "expected.json",
        dict(
            simulation=True,
            shot=hero["shot"],
            revision=hero["revision"],
            requestedFrames=hero["requested"],
            referenceRate=hero["fps"],
            retained=hero["retained"],
            sound="off",
            returnedMedia="local MP4",
        ),
    )
    examples = root / "handoff-examples"
    now = int(time.time())
    job = "operator-review-1"
    dump(
        examples / "quote.json",
        dict(
            request=packet,
            observation=dict(
                simulation=True,
                request=identity(packet),
                owner=SCOPE["account"],
                workspace=SCOPE["workspace"],
                route=packet["route"],
                unit=SCOPE["unit"],
                mode="paid",
                amount="18",
                observed=now,
                expires=now + 120,
            ),
        ),
    )
    dump(
        examples / "receipt.json",
        dict(
            simulation=True,
            account=SCOPE["account"],
            workspace=SCOPE["workspace"],
            unit=SCOPE["unit"],
            route="website",
            job=job,
            providerJob="sim-operator-review-1",
            revision=hero["revision"],
            debit="18",
            evidence="Invented posted debit",
        ),
    )
    dump(
        examples / "media.json",
        dict(
            simulation=True,
            job=job,
            providerJob="sim-operator-review-1",
            revision=hero["revision"],
            sha256=usable["digest"],
        ),
    )
    for f in ASSETS.iterdir():
        if f.is_file():
            shutil.copyfile(f, root / "desk" / f.name)
    summary(root)
    link = STORE / (".latest-" + root.name)
    link.symlink_to(root.name)
    link.replace(STORE / "current")
    return root
