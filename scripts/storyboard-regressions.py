"""Invented fixtures for the packaged edit clock, grant changes and frame-accurate revision rules."""

from fractions import Fraction
import json
from pathlib import Path
import runpy
import subprocess
import tempfile
from animatic.timeline import (
    boundary,
    build,
    edit_issues,
    identifying_cue,
    pins,
    read,
    sample_at,
    write,
    validate_handoff,
)

ROOT = Path(__file__).resolve().parents[1]
d = runpy.run_path(str(ROOT / "scripts/direction-demo.py"))


def layout(e, patch):
    code = "const [e,d]=JSON.parse(require('fs').readFileSync(0));console.log(JSON.stringify(require(process.argv[1]).assemble(e,d)))"
    p = subprocess.run(
        [
            "node",
            "-e",
            code,
            str(ROOT / "src/main/resources/tomoe/storyboard/layout.js"),
        ],
        input=json.dumps([e, patch]),
        text=True,
        capture_output=True,
        check=True,
    )
    return json.loads(p.stdout)


def miniature():
    rate = Fraction(24000, 1001)
    assert boundary(1001, rate) == 24000
    assert sample_at(24000, rate) == 48000 * 1001
    assert sum(
        sample_at(i + 1, rate) - sample_at(i, rate) for i in range(1920)
    ) == sample_at(1920, rate)
    e = dict(
        fps=[24000, 1001],
        blocks=[
            dict(id="z", scene="dusk", beat="S1", ep=1),
            dict(id="x", scene="dawn", beat="S4", ep=2),
        ],
        panels=[
            dict(id="peg", shot="s", key="latch", frame=0, end=17),
            dict(id="gate", shot="t", key="door", frame=17, end=42),
        ],
        shots=[dict(id="s", scene="dusk"), dict(id="t", scene="dawn")],
        captions=[],
        diagnostics={},
        dependencies={},
        ranges={"1": dict(gap=50, end=17)},
    )
    l = layout(e, {"holds": {"peg": 3}})
    assert [c["end"] for c in l["clips"]] == [17, 20, 45] and l["br"] == 20
    assert l["clips"][1]["hold"] and l["clips"][2]["src"] == 17

    with tempfile.TemporaryDirectory(prefix="fractional screening ") as tmp:
        movie = Path(tmp) / "miniature cut.mp4"
        subprocess.run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-f",
                "lavfi",
                "-i",
                "testsrc2=size=64x36:rate=24000/1001",
                "-f",
                "lavfi",
                "-i",
                "sine=frequency=220:sample_rate=48000",
                "-frames:v",
                "45",
                "-af",
                f"atrim=end_sample={sample_at(45, rate)}",
                "-ac",
                "2",
                "-c:v",
                "libx264",
                "-pix_fmt",
                "yuv420p",
                "-c:a",
                "aac",
                str(movie),
            ],
            check=True,
        )
        streams = json.loads(
            subprocess.check_output(
                ["ffprobe", "-v", "error", "-show_streams", "-of", "json", movie]
            )
        )["streams"]
        assert (
            Fraction(streams[0]["avg_frame_rate"]) == rate
            and int(streams[0]["nb_frames"]) == 45
        )
        assert streams[1]["channels"] == 2 and streams[1]["sample_rate"] == "48000"
        decoded = subprocess.check_output(
            [
                "ffmpeg",
                "-v",
                "error",
                "-i",
                movie,
                "-map",
                "0:v:0",
                "-f",
                "rawvideo",
                "-pix_fmt",
                "gray",
                "-",
            ]
        )
        assert len(decoded) == 64 * 36 * 45


def main():
    miniature()
    assert identifying_cue("The voice of Reed.", ["Reed"])
    assert not identifying_cue("Reeds rustle.", ["Reed"])
    with tempfile.TemporaryDirectory(prefix="screening path with spaces ") as path:
        root = Path(path)
        d["bind"](root)
        d["java"]("build", root, root / "viewer")
        hand = read(root / "viewer/014-handoff.json")
        seq = read(root / "viewer/sequence.json")["cuts"]
        validate_handoff(hand, seq)
        hand["cuts"]["A"][2]["referenceRevisions"].pop()
        try:
            validate_handoff(hand, seq)
        except ValueError:
            pass
        else:
            raise AssertionError("Stale shot design admitted")
        inputs = pins(root)
        evidence = {n: dict(clue=288, firstReadable=239) for n in ("A", "B", "B-short")}
        for label, expected in [
            ("A", (1560, 408, 1968, 13200)),
            ("B", (1248, 816, 2064, 13512)),
            ("B-short", (1200, 816, 2016, 13560)),
        ]:
            e = build(root, evidence, label)
            e["diagnostics"] = {}
            e["captions"] = []
            assert (
                e["ranges"]["1"]["end"],
                e["ranges"]["2"]["end"] - e["ranges"]["2"]["start"],
                e["frames"],
                e["ranges"]["1"]["gap"],
            ) == expected
            assert e["ranges"]["crossing"] + 288 == 768 and len(
                {p["id"] for p in e["panels"]}
            ) == len(e["panels"])
            assert e == dict(build(root, evidence, label), diagnostics={}, captions=[])
            assert (
                not edit_issues(e)
                and edit_issues(e, ["dusk", "crossing", "dawn", "account"])
                and edit_issues(e, ["crossing", "account", "dawn"])
            )
            assert not layout(e, {})["issues"]
            assert layout(e, dict(holds={"cross-03-1": -3}))["issues"]
            assert layout(e, dict(testimony="after-dawn"))["issues"]
            assert layout(e, dict(omitDusk=True))["issues"]
            moved = layout(e, dict(testimony="one"))
            assert moved["frames"] == e["frames"]
        b = read(root / "binding.json")
        book = root / b["screenplay"]
        for p in [
            book / "approvals.json",
            root / "shot-approval.json",
            book / "visual/history.json",
            root / "viewer/014-handoff.json",
            root / b["studioGrant"],
        ]:
            before = p.read_bytes()
            p.write_bytes(before + b" ")
            assert pins(root) != inputs
            p.write_bytes(before)
        prior = (root / "shot-approval.json").read_bytes()
        a = read(root / "shot-approval.json")
        a["shot"] = "B-03"
        write(root / "shot-approval.json", a)
        try:
            d["java"]("release", root, root / "denied")
        except ValueError:
            pass
        else:
            raise AssertionError("Withdrawn review allowed a new release")
        assert not (root / "denied").exists()
        (root / "shot-approval.json").write_bytes(prior)
        assert pins(root) == inputs
    print("Storyboard clock, disclosure and revocation regressions passed.")


if __name__ == "__main__":
    main()
