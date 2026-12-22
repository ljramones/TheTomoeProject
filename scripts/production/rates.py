"""Planning snapshots, separate units, and minimal manual exchanges. No provider I/O."""

from decimal import Decimal
from .model import (
    STILLS,
    ANIME,
    ROUTES,
    amount,
    decimalstr,
    exact_total,
    identity,
    need,
)


def row(route, model, res, seconds, paid, unlimited=None, **settings):
    return dict(
        route=route,
        model=model,
        resolution=res,
        seconds=seconds,
        outputs=1,
        media=False,
        settings=settings,
        credits_exact=paid,
        unlimited_exact=unlimited,
        source="Fictional simulation",
        date="2026-01-01",
        unit="plan-credit",
    )


def fictional_rates():
    rows = [
        row("plugin", m, res, None, price, style="film")
        for m in STILLS
        for res, price in [("1K", "1"), ("2K", "1.75"), ("4K", "2.75")]
    ]
    for model, options in [
        (ANIME, [("480p", "8"), ("1080p", "20")]),
        ("seedance-flash", [("720p", "11"), ("1080p", "23")]),
        ("seedance-detail", [("720p", "48"), ("1080p", "96"), ("4K", "196")]),
        ("kling-comparator", [("1080p", "27")]),
    ]:
        rows.extend(
            row(
                "plugin",
                model,
                res,
                8,
                price,
                "0" if model != "kling-comparator" else None,
            )
            for res, price in options
        )
    return rows


def rate(rows, route, model, res, secs, mode, **settings):
    match = [
        r
        for r in rows
        if (
            r["route"],
            r["model"],
            r["resolution"],
            r["seconds"],
            r["outputs"],
            r["media"],
            r["settings"],
        )
        == (route, model, res, secs, 1, False, settings)
    ]
    if len(match) != 1 or mode not in ("paid", "active"):
        return None
    return match[0]["credits_exact" if mode == "paid" else "unlimited_exact"]


def art_cases(rows, attempts=1):
    cases = {}
    for mode in ("active", "paid", "expired"):
        # Paid artwork remains a separate line even if a video entitlement has expired.
        costs = [
            rate(rows, "plugin", m, "2K", None, "paid", style="film") for m in STILLS
        ]
        video = rate(rows, "plugin", ANIME, "1080p", 8, mode)
        cases[mode] = dict(
            newDesigns=exact_total(costs),
            existingDesigns="0",
            motion=video,
            attempts=attempts,
            composite="0",
            compositeBasis="Local operator composite; log hands-on time separately",
            existing=exact_total([video] * attempts),
            commission=exact_total(costs + [video] * attempts),
            caveat="Conditional no-media scenario. Reference-bearing quotes and delivery are unverified.",
        )
    return cases


def portable(label, s):
    need(1 <= len(label) <= 80, "Use a local request label")
    keys = ["seconds", "resolution", "aspect", "audio", "outputs", "mode"]
    if s["model"] == ANIME:
        keys += [
            "style",
            "palette",
            "light",
            "tempo",
            "direction",
            "drawings",
            "language",
        ]
    return dict(
        schema="production.exchange.v1",
        simulation=True,
        label=label,
        route=s["route"],
        vendor=s["vendor"],
        model=s["model"],
        controls={k: s[k] for k in keys},
        mediaIncluded=False,
        amount=None,
        unit=None,
        observed=None,
        expires=None,
        job=None,
        workspace=None,
        owner=None,
    )


def import_quote(j, scope, packet, observed, expected_owner, expected_workspace):
    need(
        packet["simulation"] is True
        and observed.get("simulation") is True
        and packet["schema"] == "production.exchange.v1"
        and packet.get("mediaIncluded") is False,
        "Only rehearsal exchanges accepted",
    )
    need(
        observed["request"] == identity(packet)
        and observed["owner"] == expected_owner == scope["account"]
        and observed["workspace"] == expected_workspace == scope["workspace"],
        "Request or private workspace mismatch",
    )
    need(
        observed["route"] == packet["route"] and observed["unit"] == scope["unit"],
        "Wrong route or currency",
    )
    need(
        observed["route"] in ROUTES and observed["mode"] in ("paid", "entitlement"),
        "Unknown quote mode",
    )
    q = dict(
        packet=identity(packet),
        vendor=packet["vendor"],
        route=packet["route"],
        model=packet["model"],
        seconds=packet["controls"]["seconds"],
        shot=packet["label"],
        controls=packet["controls"],
    )
    if observed["amount"] is None:
        return None
    key = "exchange:" + identity(observed)
    j.quote(
        key,
        scope,
        q,
        observed["amount"],
        observed["observed"],
        observed["expires"],
        observed["mode"],
        False,
    )
    return key


def compare(quotes, now):
    eligible = [
        q
        for q in quotes
        if q.get("price") is not None and q["observed"] <= now < q["expires"]
    ]
    if len(eligible) != len(quotes) or not eligible:
        return dict(least=None, reason="Missing or stale exact quote")
    if (
        len(
            {
                (
                    q["controls"],
                    q.get("mediaIdentity", "no media"),
                    q["unit"],
                    q["vendor"],
                    q["billing"],
                )
                for q in eligible
            }
        )
        != 1
    ):
        return dict(least=None, reason="Controls, billing units or vendor differ")
    least = min(amount(q["price"]) for q in eligible)
    return dict(
        least=[q["route"] for q in eligible if amount(q["price"]) == least],
        price=decimalstr(least),
    )


def comparisons_from_journal(j, now):
    """Latest manual quote per channel for each settings-only request label and model."""
    groups = {}
    for _, event, kind, record in j.rows():
        if kind != "quote" or not event.startswith("exchange:"):
            continue
        plan = record["plan"]
        key = (plan["shot"], plan["model"])
        if plan["route"] not in ("plugin", "website", "cli"):
            continue
        quotes = groups.setdefault(key, {})
        quote = dict(
            route=plan["route"],
            price=record["price"],
            unit=record["unit"],
            observed=record["observed"],
            expires=record["expires"],
            controls=identity(plan["controls"]),
            vendor=plan.get("vendor", "Higgsfield"),
            billing=record["billing"],
        )
        old = quotes.get(quote["route"])
        if old is None or old["observed"] <= quote["observed"]:
            quotes[quote["route"]] = quote
    result = []
    for (label, model), routes in groups.items():
        assessment = (
            compare(list(routes.values()), now)
            if len(routes) == 3
            else dict(least=None, reason="Missing channel quote")
        )
        result.append(dict(label=label, model=model, **assessment))
    return result


def cash(entries, allocation=None, fx=None):
    totals = {}
    for cur, v in entries:
        totals[cur] = totals.get(cur, Decimal(0)) + amount(v)
    converted = (
        None
        if fx is None or not fx.get("date") or set(totals) - {"CAD", "USD"}
        else decimalstr(
            totals.get("CAD", 0) + totals.get("USD", 0) * amount(fx["USD_CAD"])
        )
    )
    return dict(
        cash={k: decimalstr(v) for k, v in totals.items()},
        allocatedOnly=allocation,
        convertedCAD=converted,
        fx=fx,
    )
