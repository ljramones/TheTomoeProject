"""Ask the packaged synthetic studio the episode-break questions with no model or tunnel."""

from contextlib import closing
from pathlib import Path
import runpy

HERE = Path(__file__).resolve().parent
host = runpy.run_path(str(HERE / "mcp-hosted-regressions.py"))
Client, exchange = host["Client"], host["exchange"]


def client(folder):
    config = folder.resolve() / "grant.json"
    return closing(
        Client(
            config,
            argv=[
                "java",
                "-jar",
                str(HERE.parent / "target/tomoe.jar"),
                "studio",
                "serve",
                "--config",
                str(config),
            ],
        )
    )


def exercise(folder):
    with client(folder) as c:
        exchange(c, first=True)

        def call(name, **args):
            exchange(c)
            return c.call(name, **args)

        status = call("status")
        print(status["project"])
        a, b = status["editions"]
        for cut in (a, b):
            first, second = cut["episodes"]
            transition = call(
                "episode", operation="transition", reference=first["reference"]
            )
            for label, key in (
                ("Closing", "closing"),
                ("Next opening", "followingOpening"),
            ):
                edge = transition[key]
                result = call(
                    "screenplay",
                    operation="read",
                    reference=edge["scene"]["reference"],
                    offset=edge["offset"],
                    limit=2,
                )
                print(f"Cut {cut['cut']} · {label} · {result['summary']}")
                for line in result["rows"]:
                    print(
                        " ",
                        line["cue"],
                        "·",
                        line["text"],
                        "[" + line["reference"] + "]",
                    )
            for ep in (first, second):
                clock = call("episode", operation="clock", reference=ep["reference"])[
                    "estimatedSeconds"
                ]

                def span(pair):
                    values = [f"{n // 60:02}:{n % 60:02}" for n in pair]
                    return values[0] if values[0] == values[1] else "–".join(values)

                print(
                    f"  Episode {ep['episode']} estimates · scripted {span(clock['totals']['scripted'])}"
                    f" · known planned {span(clock['known'])} · unallocated {span(clock['balance'])}"
                    + (" · untimed placements pending" if clock["unknown"] else "")
                )
            logic = call(
                "episode", operation="dependencies", reference=second["reference"]
            )
            for item in logic["rows"]:
                print(
                    " ", item["type"], "·", item.get("state", item.get("payoffState"))
                )
        result = call(
            "compare",
            operation="changes",
            **{"from": a["reference"], "to": b["reference"]},
            limit=8,
        )
        for item in result["rows"]:
            if (
                item["type"] == "moved placement"
                and item["from"]["episode"] != item["to"]["episode"]
            ):
                print(
                    "Moved across break:",
                    item["from"]["title"],
                    "·",
                    item["from"]["episode"],
                    "→",
                    item["to"]["episode"],
                )
                script = call(
                    "screenplay", operation="read", reference=item["to"]["placement"]
                )
                for line in script["rows"]:
                    origin = call(
                        "screenplay", operation="origin", reference=line["reference"]
                    )
                    if origin["recordedBasis"]:
                        print(
                            " ",
                            line["cue"],
                            "→",
                            origin["recipient"],
                            "·",
                            origin["recordedBasis"],
                            "·",
                            origin["adaptation"],
                        )
                        for ref in origin["citations"]:
                            print(
                                "  Source:",
                                call("passage", reference=ref["reference"])["text"],
                            )
        visuals = call(
            "visual", operation="list", reference=a["episodes"][0]["reference"]
        )
        for place in visuals["rows"]:
            v = call("visual", operation="compare", reference=place["reference"])
            print("Visual handoff ·", v["period"], "·", " ".join(v["framing"]))
            for kind in ("earlierRelease", "current"):
                for d in v[kind]:
                    if d["intrinsicSwatch"]:
                        print(
                            " ",
                            kind,
                            d["subject"],
                            d["intrinsicSwatch"],
                            "[" + d["designRevision"] + "]",
                        )
            print(" ", *v["questions"])
            print(" ", v["evidence"])
