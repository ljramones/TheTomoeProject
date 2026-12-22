"""Resolve physical baselines and story intervals independently of telling order."""

import calendar
from datetime import date, timedelta
from design.book import need


def age_range(value):
    if isinstance(value, int) and not isinstance(value, bool):
        value = [value, value]
    need(
        isinstance(value, list)
        and len(value) == 2
        and all(type(n) is int for n in value)
        and 0 <= value[0] <= value[1],
        "Invalid age range",
    )
    return value


def date_range(text):
    pieces = text.split("-")
    need(
        1 <= len(pieces) <= 3 and all(x.isdigit() for x in pieces),
        "Invalid calendar date",
    )
    year = int(pieces[0])
    month = int(pieces[1]) if len(pieces) > 1 else 1
    last_month = month if len(pieces) > 1 else 12
    day = int(pieces[2]) if len(pieces) > 2 else 1
    last_day = day if len(pieces) > 2 else calendar.monthrange(year, last_month)[1]
    return date(year, month, day), date(year, last_month, last_day)


def years(birth, at):
    return at.year - birth.year - int((at.month, at.day) < (birth.month, birth.day))


def resolve(state, person, moment=None, age=None, stage=None, at=None):
    who = state["people"][person]
    moments = state["moments"]
    event = moments[moment] if moment else {}
    key = moment
    visited = set()
    while "sameMoment" in event:
        need(key not in visited, "Cyclic chronology")
        visited.add(key)
        key = event["sameMoment"]
        event = moments[key]
    interval = event.get("ages", {}).get(person)
    if age is not None:
        need(not moment and not stage and not at, "Choose one time selector")
        interval = age_range(age)
    if stage is not None:
        need(not moment and not at and stage in who["targets"], "Unknown life stage")
        interval = age_range(stage) if type(stage) is int else None
    day = at or event.get("date")
    if (
        day
        and interval is None
        and who.get("birth")
        and who.get("calendar") == "gregorian"
        and (not moment or event.get("calendar") == "gregorian")
    ):
        b0, b1 = date_range(who["birth"])
        d0, d1 = date_range(day)
        if d0 >= b1:
            interval = [years(b1, d0), years(b0, d1)]
    alternatives = []
    if (
        day
        and interval is None
        and (not moment or event.get("calendar") == "gregorian")
    ):
        d0, d1 = date_range(day)
        bounds = []
        for anchor in moments.values():
            ages = anchor.get("ages", {}).get(person)
            if (
                not ages
                or anchor.get("calendar") != "gregorian"
                or not anchor.get("date")
            ):
                continue
            a0, a1 = date_range(anchor["date"])

            def back(d, n):
                year = d.year - n
                return date(
                    year, d.month, min(d.day, calendar.monthrange(year, d.month)[1])
                )

            bounds.append(
                (back(a0, ages[1] + 1) + timedelta(days=1), back(a1, ages[0]))
            )
        if bounds:
            b0 = max(x for x, _ in bounds)
            b1 = min(y for _, y in bounds)
            if b0 <= b1 and d0 >= b1:
                interval = [years(b1, d0), years(b0, d1)]
            elif b0 > b1:
                alternatives = ["Conflicting calendar anchors"]
    if age is not None:
        basis = "Selected chronological age scenario"
    elif stage is not None:
        basis = "Registered life-stage study"
    elif person in event.get("ages", {}):
        basis = "Story-event age anchor"
    elif day and interval:
        basis = "Compatible calendar evidence"
    else:
        basis = "Unanchored chronology"
    physical = None if who.get("agingMode") == "unknown" else interval
    if interval and who.get("physicalCeiling") is not None:
        physical = [min(n, who["physicalCeiling"]) for n in interval]
    target = stage if stage is not None else event.get("stages", {}).get(person)
    if physical:
        target = physical[0] if physical[0] == physical[1] else None
    return dict(
        person=person,
        moment=moment,
        story=key,
        order=event.get("order"),
        chronological=interval,
        physical=physical,
        target=target,
        principal=target is not None and target in who["targets"],
        casting=who.get("casting"),
        alternatives=alternatives,
        basis=basis,
        ruleSource=who.get("rulesFrom"),
    )


def precedes(state, earlier, later):
    if not earlier or not later or earlier == later:
        return False
    todo = [later]
    seen = set()
    while todo:
        key = todo.pop()
        if key in seen:
            continue
        seen.add(key)
        links = state["moments"][key].get("after", [])
        if earlier in links:
            return True
        todo.extend(links)
    return False


def applies(state, claim, point):
    end = claim.get("endMoment")
    if end:
        boundary = resolve(state, point["person"], moment=end)
        if boundary["story"] == point["story"] or precedes(
            state, boundary["story"], point["story"]
        ):
            return "outside"
        if boundary["order"] is not None and point["order"] is not None:
            if point["order"] >= boundary["order"]:
                return "outside"
        elif boundary["chronological"] and point["chronological"]:
            if point["chronological"][0] >= boundary["chronological"][1]:
                return "outside"
            if point["chronological"][1] >= boundary["chronological"][0]:
                return "uncertain"
        elif not precedes(state, point["story"], boundary["story"]):
            return "uncertain"
    start = claim.get("moment")
    if claim.get("persistence") == "enduring":
        return "common"
    if not start:
        return "uncertain"
    event = resolve(state, point["person"], moment=start)
    if point["story"] and event["story"] == point["story"]:
        return "common"
    persistent = claim.get("persistence") == "from event"
    if precedes(state, point["story"], event["story"]):
        return "outside"
    if precedes(state, event["story"], point["story"]):
        return (
            "common"
            if persistent
            else ("uncertain" if claim.get("persistence") == "open" else "outside")
        )
    if point["order"] is not None and event["order"] is not None:
        if point["order"] < event["order"]:
            return "outside"
        if point["order"] > event["order"]:
            return (
                "common"
                if persistent
                else ("uncertain" if claim.get("persistence") == "open" else "outside")
            )
    lo, other = point["chronological"], event["chronological"]
    if lo and other:
        if lo[1] < other[0]:
            return "outside"
        if lo[0] > other[1]:
            return (
                "common"
                if persistent
                else ("uncertain" if claim.get("persistence") == "open" else "outside")
            )
    return "uncertain"
