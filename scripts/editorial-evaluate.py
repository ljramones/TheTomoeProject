"""Summarize a completed study offline. Grade only invented answers with a matching adjudication."""

import argparse
from collections import Counter, defaultdict
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("study", type=Path)
parser.add_argument("--edition", default="reading")
args = parser.parse_args()
study = args.study.resolve()
if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_-]*", args.edition):
    raise SystemExit("Choose a directory name for the report edition.")


def read(path):
    return json.loads(path.read_text())


if not study.is_relative_to((ROOT / "workfiles/reports").resolve()):
    raise SystemExit("Choose a private report directory.")
examples = read(ROOT / "examples/editorial/pairs.json")
judgments = read(ROOT / "examples/editorial/qwen-observations.json")
rows = []
costs = defaultdict(Counter)
codes = {"S": "supported", "D": "duplicate", "X": "false", "U": "unresolved"}
for plan in read(study / "plan.json"):
    bundle = Path(plan["bundle"])
    manifest = read(bundle / "manifest.json")
    for directory in sorted(bundle.glob("local-*")):
        arm = directory.name.split("-")[1]
        repeat = directory.name.endswith("-repeat")
        edition = args.edition + ("-repeat" if repeat else "")
        comparison = read(bundle / edition / "comparison.json")
        label = {"P": "Compact reading", "F": "Full reading"}[arm]
        if len(manifest["packets"]) == 1:
            label = "Single reading"
        result = read(directory / "result.json")
        reading = comparison["arms"][label]
        stats = result["stats"]
        packet = manifest["packets"][arm]
        case = plan["case"]
        group = case if plan["private"] else "repeat" if repeat else "invented"
        count = costs[group, arm]
        for field in ("nativeInput", "nativeOutput", "calls", "elapsedMs"):
            count[field] += stats.get(field, 0)
        count["burr"] += packet["totalTokens"]
        count["complete"] += result["completion"] == "complete"
        if plan["private"]:
            continue
        family, variant = case.split("-")
        example = next(e for e in examples if e["family"] == family)
        needs = {f"R{n:03}" for n in example["needs"]}
        gold = judgments.get(result["rawDigest"])
        metrics = Counter()
        if gold is None:
            metrics["unjudgedRuns"] = 1
        else:
            if len(gold["verdicts"]) != len(reading["proposals"]):
                raise ValueError(f"Reassess {case} {arm}: citation results changed.")
            for lead, code in zip(reading["proposals"], gold["verdicts"]):
                if code == "S" and (
                    variant != "problem" or not needs.issubset(lead["evidence"])
                ):
                    raise ValueError(
                        "A supported issue requires its predeclared evidence."
                    )
                metrics[codes[code]] += 1
            if metrics["supported"] > 1:
                raise ValueError("Score one underlying issue per pair.")
            metrics["missed"] = int(variant == "problem" and not metrics["supported"])
            metrics["clean"] = int(
                variant == "control" and reading["status"] == "abstained"
            )
        metrics["failed"] = int(reading["status"] in ("unavailable", "unparseable"))
        metrics["invalid"] = len(reading["quarantine"])
        # Java has no compared target in this cohort. Never infer that for a future cohort.
        java = comparison["javaFindings"]
        workload = sum(
            any(r["origin"] == label for r in c["readings"])
            for c in comparison["cards"]
        )
        metrics["cards"] = workload
        if arm == "P":
            metrics["hybridExtraCards"] = comparison["hybridAdditionalCards"]
        rows.append(
            dict(
                family=family,
                variant=variant,
                arm=arm,
                repeat=repeat,
                javaFindings=java,
                javaCompared=comparison["javaCompared"],
                retained=len(needs.intersection(packet["ids"])),
                necessary=len(needs),
                metrics=dict(metrics),
                note=gold["note"] if gold else "Meaning unjudged",
                status=reading["status"],
                packetTokens=packet["totalTokens"],
                nativeInput=stats.get("nativeInput"),
                nativeOutput=stats.get("nativeOutput"),
                elapsedMs=stats["elapsedMs"],
                calls=stats["calls"],
            )
        )

lines = [
    "# Comparative editorial evaluation",
    "",
    "Seven invented problem/control pairs. Each supported issue needs the named source premises, "
    "the intended meaning and a defensible qualification. A question about an explicitly resolved "
    "control counts against the reader. A valid location by itself earns no credit.",
    "",
    "J uses normal archive access. J + P adds only the compact reader, with no additional generation. "
    "A zero Java comparison leaves the target unassessed. Clean abstentions here require an explicit "
    "editorial abstention on a resolved control.",
    "",
    "| Family | Arm | Supported | Missed | False | Unresolved | Duplicate | Quarantined | Clean | Failed | Cards |",
    "|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
]
primary = [r for r in rows if not r["repeat"]]
totals = {}
for family in [e["family"] for e in examples] + ["All"]:
    scope = [r for r in primary if family in ("All", r["family"])]
    java_zero = all(r["javaFindings"] == r["javaCompared"] == 0 for r in scope)
    if not java_zero:
        raise SystemExit("New Java results require independent semantic adjudication.")
    for arm in ("J", "F", "P", "J + P"):
        counter = Counter()
        if arm == "J":
            counter["missed"] = len(scope) // 4
        else:
            for r in scope:
                if r["arm"] == ("P" if arm == "J + P" else arm):
                    counter.update(r["metrics"])
            if arm == "J + P":
                counter["cards"] = counter["hybridExtraCards"]
        if family == "All":
            totals[arm] = dict(counter)
        lines.append(
            "| "
            + " | ".join(
                map(
                    str,
                    [family, arm]
                    + [
                        counter[k]
                        for k in (
                            "supported",
                            "missed",
                            "false",
                            "unresolved",
                            "duplicate",
                            "invalid",
                            "clean",
                            "failed",
                            "cards",
                        )
                    ],
                )
            )
            + " |"
        )
lines += ["", "## Evidence retained and interpretation", ""]
for example in examples:
    a, b = [
        next(
            r
            for r in primary
            if r["family"] == example["family"]
            and r["variant"] == "problem"
            and r["arm"] == arm
        )
        for arm in ("F", "P")
    ]
    lines.append(
        f"- {example['family'].capitalize()} · compact retained {b['retained']}/{b['necessary']} necessary "
        f"citations. Full reading — {a['note']} Compact reading — {b['note']}"
    )
lines += ["", "## Repeated requests", ""]
for r in rows:
    if r["repeat"]:
        original = next(
            x
            for x in primary
            if all(x[k] == r[k] for k in ("family", "variant", "arm"))
        )
        lines.append(
            f"- {r['family']} {r['variant']} {r['arm']} · "
            f"{'same' if original['metrics'] == r['metrics'] else 'different'} scored outcome. {r['note']}"
        )
lines += [
    "",
    "## Resource use",
    "",
    "| Scope | Arm | Calls | Completed | Burr input | Native input | Native output | Seconds |",
    "|---|---|---:|---:|---:|---:|---:|---:|",
]
for (group, arm), v in costs.items():
    lines.append(
        f"| {group} | {arm} | {v['calls']} | {v['complete']} | {v['burr']} | "
        f"{v['nativeInput']} | {v['nativeOutput']} | {v['elapsedMs'] / 1000:.1f} |"
    )
lines += [
    "",
    "Burr uses the pinned Llama vocabulary. Native counts include the backend's chat framing. "
    "Elapsed time includes verification and generation. Imported reviews have no measured provider usage. "
    "The JSON ledger retains per-case timings, control verdicts, citation recall and hybrid workload. "
    "No private suggestions received semantic scores. Editorial precision and author time saved are unknown.",
    "",
]
out = study / (args.edition + "-evaluation")
out.mkdir(mode=0o700)
(out / "technical.md").write_text("\n".join(lines))
(out / "technical.json").write_text(
    json.dumps(
        dict(
            rows=rows,
            totals=totals,
            costs={group + " " + arm: dict(v) for (group, arm), v in costs.items()},
        ),
        indent=2,
    )
)
