"""Project versioned design roles onto the existing storyboard edit list."""

def planning(editions, designs):
    roles = {d["designRevision"]: d["appearance"] for d in designs}
    used = {}
    for ed in editions.values():
        for sh in ed["shots"]:
            key = sh["key"] + ("-" + ed["label"] if sh["key"] == "cross-05" else "")
            group = used.setdefault(
                key,
                dict(
                    shot=key,
                    frames=sh["end"] - sh["start"],
                    uses=[],
                    referenceRoles=[
                        dict(revision=k, role=roles[k]) for k in sh["refs"]
                    ],
                    entry=sh["entry"],
                    exit=sh["exit"],
                    entryCandidate=sh["source"] if sh["source"] is not None else 0,
                    exitCandidate=(sh["source"] or 0) + sh["end"] - sh["start"] - 1,
                    category="Reusable directed setup"
                    if sh["refs"]
                    else "New footage / provisional key poses",
                    dependencies=sh["blocks"],
                    hold="Local timing proposal only",
                    open="Creative and release decision pending",
                ),
            )
            group["uses"].append([ed["label"], sh["id"]])
    return dict(
        schema="animatic/planning-015.v1",
        uniqueSetups=len(used),
        shots=list(used.values()),
        approvedHolds=[
            "Only the already released A-03 still may be held in the restricted sample."
        ],
    )
