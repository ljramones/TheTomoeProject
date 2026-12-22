"""Test the qualification decisions with virtual edit lists and observations; no media writer."""

from .spec import (
    START,
    END,
    COUNT,
    mapping,
    trajectory,
    exposure,
    fold,
    technical,
    require,
)


def virtual_tracks():
    original = list(range(START, END))
    reverse = original.copy()
    reverse[24:36] = reversed(reverse[24:36])
    shift = original.copy()
    shift[24:36] = original[12:24]
    hold = original.copy()
    hold[29:35] = [original[28]] * 6
    return dict(
        reverse=dict(
            label="Virtual reversal · original frames", first=24, indices=reverse
        ),
        slip=dict(label="Virtual twelve-frame slip", first=24, indices=shift),
        freeze=dict(label="Virtual freeze · original frames", first=29, indices=hold),
    )


def exercise():
    cases = []

    def add(name, expect, observed, method, first=None):
        matched = observed["outcome"] == expect and (
            first is None or observed.get("first") == first
        )
        cases.append(
            dict(
                name=name,
                expected=expect,
                actual=observed,
                matched=matched,
                method=method,
                expectedFirst=first,
            )
        )

    src = list(range(START, END))
    for name, params in [
        ("Opening one frame early", dict(opening=START - 1)),
        ("Opening one frame late", dict(opening=START + 1)),
        ("Exclusive end used as last image", dict(last=END)),
    ]:
        add(name, "fail", mapping(src, **params), "Virtual edit range")
    for n in (71, 73):
        add(
            f"{n} displayed frames",
            "fail",
            mapping(list(range(START, START + n))),
            "Virtual edit range",
        )
    shift = virtual_tracks()["slip"]["indices"]
    add(
        "Twelve-frame internal slip",
        "fail",
        mapping(shift),
        "Virtual source indices",
        24,
    )
    points = [(i * 3.0, 8.0) for i in range(COUNT + 2)]
    conf = [1.0] * len(points)

    def track(name, variant, expect, first=None, confidence=conf, reference=points):
        add(
            name,
            expect,
            trajectory(reference, variant, confidence),
            "Simulated annotated landmark; pixels and pixels/frame",
            first,
        )

    reverse = points.copy()
    reverse[25:37] = reversed(reverse[25:37])
    track("Matched endpoints, reversed interior", reverse, "fail", 24)
    frozen = points.copy()
    frozen[30:36] = [points[29]] * 6
    track("Unplanned freeze", frozen, "fail", 29)
    track("Documented intentional hold", frozen, "pass", reference=frozen)
    jump = points.copy()
    jump[1] = (jump[1][0] + 1.75, jump[1][1])
    track("Entry velocity discontinuity", jump, "fail", 0)
    track(
        "Missing or unreliable landmark", points, "unknown", confidence=[0.2] + conf[1:]
    )
    for length, first in [(1, 37), (4, 60)]:
        samples = [0] * COUNT
        samples[first : first + length] = [2] * length
        add(
            f"{length}-frame face exposure",
            "fail",
            exposure(samples, "r", "r"),
            "Simulated exposure observations",
            first,
        )
    for name, seq, revision, expect in [
        ("Clean complete observations", [0] * COUNT, "r", "pass"),
        ("Obscured intermediate frame", [0] * 22 + [None] + [0] * 49, "r", "unknown"),
        ("Stale visibility mask", [0] * COUNT, "old", "unknown"),
    ]:
        add(name, expect, exposure(seq, revision, "r"), "Simulated per-frame coverage")
    for name, on, off, expected in [
        ("Original cue timing", 11, 72, "pass"),
        ("Delayed but readable at checkpoint", 50, 72, "pass"),
        ("Early disclosure", 5, 72, "fail"),
        ("Late at local 61", 61, 72, "fail"),
        ("No fold", 72, 72, "fail"),
        ("Unrelated red object only", 72, 72, "fail"),
        ("Fold lost before checkpoint", 11, 58, "fail"),
    ]:
        # Target identity is independent of colour. The unrelated object never supplies a fold observation.
        add(
            name,
            expected,
            fold([on <= i < off for i in range(COUNT)]),
            "Simulated target-specific readability",
        )
    stream = dict(
        codec_type="video",
        codec_name="h264",
        width=640,
        height=360,
        time_base="1/24",
        duration_ts=72,
        avg_frame_rate="24/1",
        sample_aspect_ratio="1:1",
    )
    for name, streams, pts, expect in [
        ("Silent cadence control", [stream], list(range(72)), "pass"),
        (
            "Unexpected audio",
            [stream, dict(codec_type="audio")],
            list(range(72)),
            "fail",
        ),
        (
            "Extra subtitles",
            [stream, dict(codec_type="subtitle")],
            list(range(72)),
            "fail",
        ),
        (
            "Unsupported rate",
            [dict(stream, avg_frame_rate="25/1")],
            list(range(72)),
            "fail",
        ),
        ("Duplicate presentation timestamp", [stream], list(range(71)) + [70], "fail"),
        ("Out-of-order frames", [stream], [0, 2, 1] + list(range(3, 72)), "fail"),
    ]:
        add(
            name, expect, technical(streams, pts), "Metadata mutation; no encoded movie"
        )
    require(all(c["matched"] for c in cases), "Qualification decision regression")
    return cases
