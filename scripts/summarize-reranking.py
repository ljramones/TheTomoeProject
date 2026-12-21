#!/usr/bin/env python3
"""Summarize a local paired report. Never print queries, prose, references or source locations."""
import argparse
from collections import Counter
import json
from pathlib import Path
from statistics import median


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path)
    args = parser.parse_args()
    report = json.loads(args.report.read_bytes())
    runs = report["runs"]
    bases = {(r["case"], r["pass"]): r for r in runs if r["arm"] == "java"}
    for r in runs:
        control = bases.get((r["case"], r["pass"]))
        if control:
            assert r["inputHash"] == control["inputHash"] and r["pool"] == control["pool"]
    rows, costs, repeats = [], [], []
    for arm in ("java", "inkling", "mistral", "qwen"):
        arm_runs = [r for r in runs if r["arm"] == arm]
        if not arm_runs:
            continue
        primary = [r for r in arm_runs if r["pass"] == "original"]
        calls = [r["response"] for r in arm_runs if r["response"]["called"]]
        costs.append(dict(arm=arm, calls=len(calls), retries=0, statuses=dict(Counter(r["response"]["status"] for r in arm_runs)),
                          prompt=sum(x["prompt"] for x in calls), generated=sum(x["generated"] for x in calls),
                          firstLoadMs=calls[0]["loadMs"] if calls else None, firstWallMs=calls[0]["millis"] if calls else None,
                          medianSubsequentWallMs=median(x["millis"] for x in calls[1:]) if len(calls)>1 else None))
        for variation in ("repeat", "shuffle"):
            same = 0
            packet_same = 0
            tested = 0
            for r in arm_runs:
                if r["pass"] != variation:
                    continue
                original = next(x for x in primary if x["case"] == r["case"])
                if any(x["response"]["status"] not in ("valid","control") for x in (r, original)):
                    continue
                tested += 1
                same += original["response"]["order"] == r["response"]["order"]
                packet_same += original["budgets"]["2000"]["packetHash"] == r["budgets"]["2000"]["packetHash"]
            repeats.append(dict(arm=arm, passType=variation, validPairs=tested, sameOrder=same,samePacket=packet_same))
        for family in ("research","continuity","anime"):
            family_runs = [r for r in primary if r["family"] == family]
            if not family_runs:
                continue
            for budget in ("512","2000","8000"):
                for mode in ("end-to-end", "valid-only"):
                    if arm=="java" and mode=="valid-only":
                        continue
                    totals=Counter()
                    for r in family_runs:
                        status=r["response"]["status"]
                        if mode=="valid-only" and status!="valid":
                            continue
                        totals["questions"]+=1
                        totals["fallbacks"]+=status not in ("control","valid","no candidates")
                        p=r["budgets"][budget]
                        assert p["tokens"]<=int(budget)
                        totals["checkedCitations"]+=p["citations"]
                        if r.get("unjudged"):
                            totals["unjudged"]+=1
                            continue
                        if r["sample"]:
                            totals["sampledQuestions"]+=1
                            totals["sampledFound"]+=len(p["requiredFound"])
                            totals["sampledExpected"]+=r["required"]
                            continue
                        if not r["required"]:
                            totals["noAnswerCases"]+=1
                            totals["abstentions"]+=p["selected"]==0
                            continue
                        totals["answerable"]+=1
                        totals["required"]+=r["required"]
                        totals["atInput"]+=len(r["atInput"])
                        totals["visibleAtInput"]+=len(r["visibleAtInput"])
                        totals["atFive"]+=len(p["atFive"])
                        totals["inPacket"]+=len(p["requiredFound"])
                        complete=len(p["requiredFound"])==r["required"]
                        totals["complete"]+=complete
                        totals["misleading"]+=p["misleading"]
                        totals["missing"]+=r["required"]-len(p["requiredFound"])
                        totals["heldOut"]+=r.get("heldOut",False)
                        totals["heldOutComplete"]+=bool(r.get("heldOut")) and complete
                        java=bases.get((r["case"],"original"))
                        if java is None or arm=="java":
                            continue
                        j=java["budgets"][budget]
                        # Compare matched facts first, then count prelabelled misleading citations.
                        a=(len(p["requiredFound"]),-p["misleading"])
                        b=(len(j["requiredFound"]),-j["misleading"])
                        totals["wins" if a>b else "losses" if a<b else "ties"]+=1
                        if complete and len(j["requiredFound"])==r["required"] and not (j["misleading"] or p["misleading"]):
                            totals["comparable"]+=1
                            totals["javaTokens"]+=j["tokens"]
                            totals["modelTokens"]+=p["tokens"]
                    rows.append(dict(arm=arm,family=family,budget=int(budget),mode=mode,**totals))
    print(json.dumps(dict(rows=rows,costs=costs,repeats=repeats),indent=2))


if __name__=="__main__":
    main()
