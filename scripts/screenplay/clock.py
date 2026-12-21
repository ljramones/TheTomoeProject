"""Whole seconds. A segment can contain simultaneous action and speech, followed by a pause."""

import math


def integer(value):
    if type(value) is not int or value < 0:
        raise ValueError("Times must be nonnegative whole seconds")
    return value


def bounds(value):
    if value is None:
        return None
    if type(value) is int:
        value = [value, value]
    if len(value) != 2 or integer(value[0]) > integer(value[1]):
        raise ValueError("Invalid duration range")
    return list(value)


def interval(block, timing, rate):
    if not integer(rate):
        raise ValueError("Delivery rate must be positive")
    if "measured" in timing:
        if not timing.get("reading", "").strip() or "override" in timing:
            raise ValueError("Measured timing needs one reading or animatic reference")
        value = integer(timing["measured"])
        return [value, value]
    if "override" in timing:
        if not timing.get("reason", "").strip():
            raise ValueError("A duration override needs a rationale")
        return bounds(timing["override"])
    dialogue = block["cue"] not in ("action", "sound")
    action = bounds(timing.get("seconds", 0 if dialogue else None))
    if action is None:
        return None
    speech = math.ceil(60 * len(block["text"].split()) / rate) if dialogue else 0
    return [max(sec, speech) + integer(timing.get("pause", 0)) for sec in action]


def scene_intervals(blocks, timings, rate):
    """Adjacent blocks can share a start. Charge the maximum once per interval."""
    spans = []
    groups = []
    for block in blocks:
        timing = timings.get(block["id"], {})
        span = interval(block, timing, rate)
        spans.append(span)
        if "over" in timing:
            if not groups or timing["over"] != groups[-1][0]:
                raise ValueError(
                    "An overlap must name the active interval in this scene"
                )
            groups[-1][1].append(span)
        else:
            groups.append((block["id"], [span]))
    intervals = []
    for _, pieces in groups:
        known = [s for s in pieces if s is not None]
        if known:
            intervals.append([max(s[edge] for s in known) for edge in range(2)])
        if None in pieces:
            intervals.append(None)
    return spans, intervals


def total(rows, target):
    totals = {k: [0, 0] for k in ("scripted", "outlined", "reserved")}
    unknown = []
    for row in rows:
        for span in row["intervals"]:
            if span is None:
                if row["id"] not in unknown:
                    unknown.append(row["id"])
            else:
                group = totals[row["kind"]]
                for edge in range(2):
                    group[edge] += span[edge]
    known = [sum(v[i] for v in totals.values()) for i in range(2)]
    return dict(
        totals=totals,
        known=known,
        unknown=unknown,
        target=integer(target),
        balance=[target - known[1], target - known[0]],
    )
