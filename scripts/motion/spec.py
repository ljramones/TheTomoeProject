"""Frame and observation contracts. These thresholds are fixed before examining a take."""

from fractions import Fraction
from itertools import groupby
from math import dist, isfinite

VERSION = "ferry-motion/1"
START, END, HANDLES = 708, 780, 12
RATE, COUNT, ONSET, CHECK = 24, END - START, 11, 60
LEAD, STOP = START - HANDLES, END + HANDLES
LANDMARK_PX = 2.0
VELOCITY_PX_PER_FRAME = 1.0
MIN_CONFIDENCE = 0.8


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def runs(flags):
    output = []
    for flag, seq in groupby(enumerate(flags), key=lambda p: p[1]):
        group = list(seq)
        if flag:
            output.append([group[0][0], group[-1][0] + 1])
    return output


def result(outcome, value, reason, **extra):
    require(outcome in ("pass", "fail", "unknown", "not-applicable"), "Unknown outcome")
    return dict(outcome=outcome, value=value, reason=reason, **extra)


def resolve(manifest, planning, production, revision, expected_revision):
    require(
        planning["schema"] == "animatic/planning-015.v1",
        "Unsupported planning contract",
    )
    uses = [tuple(u) for s in planning["shots"] for u in s["uses"]]
    expected = [
        (cut, s["id"]) for cut, e in manifest["editions"].items() for s in e["shots"]
    ]
    require(
        len(uses) == len(set(uses)) == len(expected) == 45
        and set(uses) == set(expected)
        and len(planning["shots"]) == planning["uniqueSetups"] == 17,
        "Ambiguous or incomplete 014 handoff",
    )
    edit = manifest["editions"]["A"]
    matches = [s for s in edit["shots"] if s["id"] == "A-03"]
    require(
        len(matches) == 1 and revision == expected_revision,
        "Wrong shot or stale source revision",
    )
    shot = matches[0]
    registry = {
        (cut, row["id"]): row
        for cut, e in manifest["editions"].items()
        for row in e["shots"]
    }
    for setup in planning["shots"]:
        for use in setup["uses"]:
            row = registry[tuple(use)]
            require(
                row["end"] - row["start"] == setup["frames"]
                and set(row["blocks"]) == set(setup["dependencies"]),
                "Placement duration or dependencies changed",
            )
    ref = next(s for s in planning["shots"] if ["A", "A-03"] in s["uses"])
    require(
        ref["shot"] == shot["key"] == "cross-03"
        and ref["frames"] == shot["end"] - shot["start"]
        and set(ref["dependencies"]) == set(shot["blocks"]),
        "Setup mismatch",
    )
    require(
        sum(s["start"] < STOP and s["end"] > LEAD for s in edit["shots"]) == 1
        and shot["start"] <= LEAD < STOP <= shot["end"],
        "Window or handles cross an edit",
    )
    offset = shot["start"] - shot["source"]
    require(
        edit["fps"] == [24, 1]
        and edit["ranges"]["crossing"] == offset == 480
        and (START - offset, END - 1 - offset) == (228, 299),
        "Shifted or noncontiguous source mapping",
    )
    prod = production["cuts"]["A"]
    require(
        [s["id"] for s in prod["shots"]] == [s["id"] for s in edit["shots"]]
        and all(
            all(p[k] == s[k] for k in ("id", "revision", "start", "end", "source"))
            for p, s in zip(prod["shots"], edit["shots"])
        ),
        "015 and 014 edit revisions differ",
    )
    require(
        offset + edit["firstReadable"] == START + ONSET
        and offset + edit["clue"] == START + CHECK,
        "Clue proposal conflicts with the revision",
    )
    return shot, offset


def substitute(original, replacement):
    require(
        len(original) == STOP - LEAD and len(replacement) == COUNT,
        "Incomplete virtual edit",
    )
    return [*original[: START - LEAD], *replacement, *original[END - LEAD :]]


def mapping(indices, opening=START, last=END - 1):
    expected = list(range(START, END))
    if opening != START or last != END - 1 or len(indices) != COUNT:
        return result(
            "fail",
            [opening, last, len(indices)],
            "Opening, final displayed frame or sample count differs",
        )
    bad = [i for i, (a, b) in enumerate(zip(indices, expected)) if a != b]
    return result(
        "fail" if bad else "pass",
        bad,
        "Display-order source indices; intentional picture holds keep distinct timestamps",
        first=bad[0] if bad else None,
    )


def exposure(samples, revision, expected):
    if revision != expected or samples is None or len(samples) != COUNT:
        return result("unknown", None, "Missing coverage or stale evidence")
    bad = runs([v is not None and v > 0 for v in samples])
    if bad:
        return result(
            "fail",
            bad,
            "Confirmed visible face pixels or explicit exposure observation",
            first=bad[0][0],
        )
    if any(v is None or v < 0 for v in samples):
        return result(
            "unknown", None, "At least one frame lacks a reliable observation"
        )
    return result("pass", 0, "No exposure in the supplied full-interval observations")


def fold(samples):
    if len(samples) != COUNT:
        return result("unknown", None, "Incomplete observation sequence")
    valid = [s is True for s in samples]
    if not any(valid):
        return result(
            "unknown" if None in samples else "fail",
            None,
            "No confirmed fold in the observed interval",
        )
    first = valid.index(True)
    lost = runs([i >= first and s is False for i, s in enumerate(samples)])
    value = dict(
        first=first, delta=first - ONSET, checkpoint=samples[CHECK], lostDwell=lost
    )
    if samples[CHECK] is False or (first > CHECK and None not in samples[: CHECK + 1]):
        return result(
            "fail", value, "Clue absent at recognition checkpoint", first=CHECK
        )
    if None in samples:
        return result("unknown", value, "Incomplete fold observations")
    if first < ONSET or lost:
        return result(
            "fail",
            value,
            "Early disclosure or lost dwell",
            first=first if first < ONSET else lost[0][0],
        )
    return result(
        "pass", value, "Readable by and at checkpoint; onset deviation recorded"
    )


def trajectory(expected, observed, confidence):
    """Both lists include the two neighbours; coordinates are in reference picture pixels."""
    if (
        len(expected) != COUNT + 2
        or len(observed) != len(expected)
        or len(confidence) != len(expected)
    ):
        return result("unknown", None, "Missing track or neighbour")
    gaps = []
    bad = []
    position = []
    velocity = []
    for i, (p, q, c) in enumerate(zip(expected, observed, confidence)):
        if (
            p is None
            or q is None
            or c is None
            or not isfinite(c)
            or not MIN_CONFIDENCE <= c <= 1
            or len(p) != 2
            or len(q) != 2
            or not all(isfinite(x) for x in (*p, *q))
        ):
            gaps.append(i)
            continue
        residual = dist(p, q)
        position.append(residual)
        if residual > LANDMARK_PX:
            bad.append(i - 1)
        if i and i - 1 not in gaps:
            pv = [x - y for x, y in zip(p, expected[i - 1])]
            qv = [x - y for x, y in zip(q, observed[i - 1])]
            drift = dist(pv, qv)
            velocity.append(drift)
            if drift > VELOCITY_PX_PER_FRAME:
                bad.append(i - 1)
    metrics = dict(
        positionPx=max(position, default=None),
        velocityPxPerFrame=max(velocity, default=None),
        missing=len(gaps),
    )
    return result(
        "fail" if bad else "unknown" if gaps else "pass",
        metrics,
        "Aligned landmark positions and consecutive displacement vectors, including both joins",
        first=min(bad) if bad else None,
    )


def technical(streams, pts, count=COUNT, video_only=True):
    videos = [s for s in streams if s.get("codec_type") == "video"]
    if len(videos) != 1:
        return result("fail", None, "Expected one picture stream")
    v = videos[0]
    try:
        tb = Fraction(v["time_base"])
        rate = Fraction(v["avg_frame_rate"])
        times = [int(t) * tb for t in pts]
        dimensions = (int(v["width"]), int(v["height"]))
        par = Fraction(v.get("sample_aspect_ratio", "1:1").replace(":", "/"))
        orientation = int(v.get("tags", {}).get("rotate", 0)) or next(
            (
                float(d["rotation"])
                for d in v.get("side_data_list", [])
                if "rotation" in d
            ),
            0,
        )
        bad = [i for i, t in enumerate(times) if t != Fraction(i, RATE)]
        good = (
            v["codec_name"] == "h264"
            and max(dimensions) <= 4096
            and min(dimensions) > 0
            and dimensions[0] * par / dimensions[1] == Fraction(16, 9)
            and not orientation
            and rate == RATE
            and int(v["duration_ts"]) * tb == Fraction(count, RATE)
            and len(times) == count
            and not bad
            and (not video_only or len(streams) == 1)
        )
        value = dict(
            dimensions=dimensions,
            orientation=orientation,
            rate=str(rate),
            timebase=str(tb),
            frames=len(times),
            duration=str(int(v["duration_ts"]) * tb),
            tracks=[s["codec_type"] for s in streams],
            cadenceErrors=bad[:12],
        )
        return result(
            "pass" if good else "fail",
            value,
            "H.264 display order, upright 16:9, zero-based exact 24 fps and permitted tracks",
        )
    except (KeyError, TypeError, ValueError, ZeroDivisionError):
        return result("fail", None, "Missing or invalid presentation metadata")
