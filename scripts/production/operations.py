"""Local operator operations. Every imported record is inert until checked against this simulation."""

import tempfile
import time
import uuid
from pathlib import Path
import re
from .model import (
    ANIME,
    PUBLIC_STYLES,
    allow,
    amount,
    decimalstr,
    dump,
    filehash,
    identity,
    mappings,
    need,
    package,
    read,
)
from .journal import Journal
from .art import checked_package
from .rates import import_quote
from .footage import ingest
from .workspace import SCOPE, summary


def private_wording(root, text, route, released=False):
    need(
        route in ("cli", "website", "plugin")
        and type(text) is str
        and 1 <= len(text) <= 1000
        and "\x00" not in text,
        "Invalid wording",
    )
    need(
        not any(
            x in text.casefold()
            for x in ("vale", "/users/", "file://", "http://", "https://")
        ),
        "Review this wording privately",
    )
    key = "word-" + identity(text)[:16]
    path = root / "art" / (key + ".txt")
    if not path.exists():
        path.write_text(text)
    assets = read(root / "assets.json")
    grants = read(root / "permissions.json")
    if path.exists():
        need(
            path.read_text() == text, "Wording bytes differ from the proposed revision"
        )
    a = dict(
        file=str(path.relative_to(root)),
        sha=filehash(path),
        revision=identity(text),
        safe=True,
        subject="New wording",
        model="text",
        dependencies={},
    )
    assets[key] = a
    dump(root / "assets.json", assets)
    if released:
        grants[key + "@" + route] = allow(a, route, "simulated-external-input")
        dump(root / "permissions.json", grants)
    return key


def custom_package(root, template, text, release, style_local=None):
    plans = read(root / "packages.json")
    spec = plans[template]["settings"]
    key = private_wording(root, text, spec["route"], release)
    catalogue = PUBLIC_STYLES
    if style_local:
        mapping = read(root / "private-mapping.json")
        catalogue = mapping["catalogue"]
        mapped = mappings(mapping["mapping"], catalogue).get(style_local)
        need(
            mapped is not None and spec["model"] == ANIME,
            "Missing built-in correspondence for this video",
        )
        spec = dict(spec, style=mapped, styleVersion=catalogue["version"])
    need(
        release,
        "Wording saved privately. Approve this version for the simulated destination.",
    )
    with tempfile.TemporaryDirectory(dir=root / "outgoing") as tmp:
        p = Path(tmp) / "shot"
        h = package(
            root,
            p,
            spec,
            read(root / "assets.json"),
            read(root / "permissions.json"),
            key,
            catalogue,
        )
        dest = root / "outgoing" / ("custom-" + h[:16])
        if not dest.exists():
            p.rename(dest)
    return str(dest.relative_to(root))


def change_swatch(root):
    assets = read(root / "assets.json")
    a = assets["prop"]
    a["revision"] = identity([a["revision"], "new proposed swatch", time.time_ns()])[
        :16
    ]
    dump(root / "assets.json", assets)
    j = Journal(root / "journal.sqlite")
    j.append(
        "review:" + a["revision"],
        "dependency-review",
        SCOPE,
        subject="prop",
        affected=["opening", "closing", "recognition"],
        retainedCosts=True,
    )
    j.close()
    summary(root)


def record(root, data):
    field = data["field"]
    choice = data["choice"]
    options = {
        "cut": ["A", "B", "B-short"],
        "take": ["usable", "exposure", "timing"],
        "route": [
            "boundaries",
            "new-angle",
            "text",
            "mystery",
            "seinen",
            "manual",
            "kling",
        ],
        "timing": ["long motion", "local short", "frame hold"],
        "look": ["Painted Film", "Dark Seinen"],
        "review": ["pending", "reject", "simulated acceptance"],
    }
    need(field in options and choice in options[field], "Unknown editorial choice")
    j = Journal(root / "journal.sqlite")
    try:
        if field == "review" and choice == "simulated acceptance":
            need(
                data.get("attested") is True and data.get("take") == "usable",
                "Every frame requires review, and known model faults must clear",
            )
            checked_package(root, "kling")
        j.append(
            "decision:" + uuid.uuid4().hex,
            "decision",
            SCOPE,
            field=field,
            choice=choice,
            observed=int(time.time()),
        )
    finally:
        j.close()
    return summary(root)["decisions"]


def undo(root, field):
    j = Journal(root / "journal.sqlite")
    try:
        changes = [
            b["choice"]
            for _, _, k, b in j.rows()
            if k == "decision" and b["field"] == field
        ]
    finally:
        j.close()
    defaults = {
        "cut": "A",
        "take": "usable",
        "route": "boundaries",
        "timing": "local short",
        "look": "Painted Film",
        "review": "pending",
    }
    need(field in defaults and changes, "No saved decision to undo")
    return record(
        root,
        dict(
            field=field,
            choice=changes[-2] if len(changes) > 1 else defaults[field],
            take="usable",
            attested=False,
        ),
    )


def manual_exchange(root, request, observation):
    need(request.get("simulation") is True, "Simulation only")
    scope = dict(SCOPE)
    # Independent vendor units and cash never enter the plan-credit account.
    if request["route"] == "direct-kling":
        scope.update(unit="kling-unit")
    if request["route"] == "prepaid-api":
        scope.update(unit="USD")
    j = Journal(root / "journal.sqlite")
    try:
        result = import_quote(
            j, scope, request, observation, scope["account"], scope["workspace"]
        )
    finally:
        j.close()
    summary(root)
    return result


def manual_media(root, path, receipt):
    hero = read(root / "hero.json")
    expected = read(root / "media-contract.json")
    j = Journal(root / "journal.sqlite")
    try:
        route = receipt.get("route", "website")
        if route in ("plugin", "direct-kling", "prepaid-api"):
            settlement = j.lookup(
                "external:" + route + ":" + receipt["providerJob"], "outside"
            )
            need(
                settlement["job"] == receipt["job"]
                and settlement["revision"] == hero["revision"],
                "Unmatched external attempt",
            )
        else:
            reservation = j.reservation(receipt["job"])
            need(
                j.scoped(reservation, SCOPE)
                and reservation["plan"]["route"] == "website",
                "Unmatched manual attempt",
            )
            settlement = j.lookup(
                "provider:" + SCOPE["account"] + ":" + receipt["providerJob"], "receipt"
            )
            need(
                settlement["job"] == receipt["job"], "Return belongs to a different job"
            )
        r = ingest(
            root,
            path,
            receipt,
            hero["revision"],
            expected,
            read(root / "known-takes.json"),
        )
        j.append(
            "media:" + identity(receipt),
            "manual-import",
            dict(SCOPE, unit=settlement["unit"]),
            digest=r["digest"],
            status=r["status"],
            revision=receipt.get("revision"),
        )
    finally:
        j.close()
    summary(root)
    return r


def manual_settlement(root, receipt):
    j = Journal(root / "journal.sqlite")
    try:
        need(
            receipt["simulation"] is True
            and receipt["account"] == SCOPE["account"]
            and receipt["workspace"] == SCOPE["workspace"],
            "Wrong workspace",
        )
        job = receipt["job"]
        if receipt["route"] in ("plugin", "direct-kling", "prepaid-api"):
            hero = read(root / "hero.json")
            q = j.lookup(receipt["quoteId"], "quote")
            route = receipt["route"]
            need(
                receipt["revision"] == hero["revision"]
                and q["plan"]["route"] == route
                and q["unit"] == receipt["unit"]
                and q["account"] == receipt["account"]
                and q["workspace"] == receipt["workspace"]
                and q["plan"]["shot"] == receipt["requestLabel"],
                "Unmatched observation",
            )
            need(
                receipt.get("observed")
                and receipt["evidence"]
                and receipt["providerJob"],
                "A posted external debit needs dated evidence",
            )
            scope = dict(SCOPE, unit=q["unit"])
            j.append(
                "external:" + route + ":" + receipt["providerJob"],
                "outside",
                scope,
                job=job,
                amount=decimalstr(amount(receipt["debit"])),
                source=route,
                observed=receipt["observed"],
                evidence=receipt["evidence"],
                shot=hero["shot"],
                revision=hero["revision"],
                quoteId=receipt["quoteId"],
            )
        else:
            r = j.reservation(job)
            need(
                r["plan"]["revision"] == receipt["revision"]
                and r["plan"]["route"] == receipt["route"]
                and receipt["unit"] == SCOPE["unit"],
                "Wrong revision or billing unit",
            )
            j.receipt(
                SCOPE,
                job,
                receipt["providerJob"],
                receipt["debit"],
                receipt["evidence"],
            )
    finally:
        j.close()
    summary(root)


def manual_intent(root, attempt, expected_quote, ceiling, period_ceiling):
    p, _ = checked_package(root, "manual")
    hero = read(root / "hero.json")
    need(
        re.fullmatch(r"operator-[a-z0-9-]{1,60}", attempt),
        "Choose a new operator attempt label",
    )
    plan = dict(
        route="website",
        model=p["settings"]["model"],
        package=p["fingerprint"],
        shot=hero["shot"],
        revision=hero["revision"],
        settings=identity(p["settings"]),
        seconds=p["settings"]["seconds"],
        scene="crossing",
        episode=1,
        project="ferry-rehearsal",
    )
    now = int(time.time())
    j = Journal(root / "journal.sqlite")
    price = amount(expected_quote)
    try:
        j.quote("quote-" + attempt, SCOPE, plan, price, now, now + 120)
        j.authorize(
            "auth-" + attempt,
            SCOPE,
            "quote-" + attempt,
            attempt,
            ceiling,
            period_ceiling,
            now + 90,
            True,
            True,
        )
        j.reserve(SCOPE, attempt, "auth-" + attempt, plan, now)
        j.intent(SCOPE, attempt, now, plan)
    finally:
        j.close()
    summary(root)


def account_event(root, obj, action):
    need(
        obj.get("simulation") is True
        and obj.get("evidence")
        and obj.get("observed") is not None,
        "Dated simulation evidence required",
    )
    scope = dict(
        SCOPE,
        period=obj.get("period", SCOPE["period"]),
        unit=obj.get("unit", SCOPE["unit"]),
    )
    need(
        scope["unit"] in ("plan-credit", "kling-unit", "USD", "CAD"), "Unsupported unit"
    )
    j = Journal(root / "journal.sqlite")
    try:
        if action == "reconcile":
            j.resolve(scope, obj["job"], obj["evidence"])
        elif obj["kind"] == "valuation":
            from datetime import date

            fx = None
            if obj.get("fx"):
                value = obj["fx"]
                date.fromisoformat(value["date"])
                need(
                    amount(value["USD_CAD"]) > 0,
                    "A positive dated exchange rate is required",
                )
                fx = dict(
                    date=value["date"], USD_CAD=decimalstr(amount(value["USD_CAD"]))
                )
            allocation = obj.get("allocatedFee")
            if allocation:
                need(
                    allocation["currency"] in ("USD", "CAD"),
                    "Unknown allocation currency",
                )
                allocation = dict(
                    currency=allocation["currency"],
                    amount=decimalstr(amount(allocation["amount"])),
                )
            j.append(
                "operator:" + obj["id"],
                "valuation",
                scope,
                observed=obj["observed"],
                evidence=obj["evidence"],
                fx=fx,
                allocatedFee=allocation,
            )
        elif obj["kind"] == "refund":
            j.refund(scope, obj["job"], obj["id"], obj["amount"], obj["evidence"])
        else:
            kind = obj["kind"]
            need(
                kind
                in (
                    "snapshot",
                    "plan-allowance",
                    "allocation",
                    "topup",
                    "outside",
                    "adjust",
                    "subscription-cash",
                    "expense",
                    "operator-time",
                    "provider-wait",
                    "reconciliation",
                    "job-status",
                ),
                "Unsupported event",
            )
            fields = {
                k: v
                for k, v in obj.items()
                if k
                in (
                    "evidence",
                    "observed",
                    "confidence",
                    "subject",
                    "shot",
                    "scene",
                    "episode",
                    "project",
                    "job",
                    "category",
                    "minutes",
                    "rate",
                    "currency",
                    "status",
                    "source",
                )
            }
            if kind == "snapshot":
                fields.update(
                    asOf=int(obj["observed"]), validUntil=int(obj["validUntil"])
                )
                need(
                    fields["validUntil"] > fields["asOf"], "Invalid observation window"
                )
            if kind in ("expense", "subscription-cash"):
                need(
                    scope["unit"] in ("USD", "CAD")
                    and obj.get("currency") == scope["unit"],
                    "Cash scope mismatch",
                )
            if kind in ("operator-time", "provider-wait"):
                need(amount(obj["minutes"]) >= 0, "Invalid time")
            elif kind not in ("reconciliation", "job-status"):
                fields["amount"] = decimalstr(amount(obj["amount"], kind == "adjust"))
            j.append("operator:" + obj["id"], kind, scope, **fields)
    finally:
        j.close()
    summary(root)
