"""Conservative clause candidates over the same ranked mentions and exact reader spans as 016."""

import re
from design import book

COLOR = r"(?:dark|light|brown|black|grey|gray|green|blue|amber|golden|silver|white|red|pale|hazel|auburn)"
PATTERNS = [
    (
        "height",
        "physical",
        r"\b(\d+(?:\.\d+)?)\s*(cm|centimetres?|centimeters?|feet|inches)\s+tall\b",
    ),
    ("eyes", "physical", rf"\beyes?\s+(?:were|was|are|looked)\s+({COLOR})\b"),
    ("eyes", "physical", rf"\b({COLOR})\s+eyes?\b"),
    ("hair", "physical", rf"\b({COLOR}|braided|long|short|cropped|tangled)\s+hair\b"),
    (
        "hair",
        "physical",
        rf"\bhair\s+(?:was|is|hung|fell)\s+({COLOR}|braided|long|short|loose|wet|cropped)\b",
    ),
    (
        "mark",
        "physical",
        r"\b(?:acquired|bore|had|wore)\s+(?:a\s+)?(scar(?:\s+(?:across|on)\s+(?:her|his|their|the)\s+\w+)?)\b",
    ),
    ("freckles", "physical", r"\b(?:no|without|had)\s+(freckles)\b"),
    (
        "resemblance",
        "relationship",
        r"\b((?:her|his|their)\s+(?:mother|father)[’']s eyes)\b",
    ),
    (
        "wardrobe",
        "costume",
        rf"\b(?:wore|wearing)\s+(?:an?\s+)?((?:{COLOR}\s+)?(?:scarf|cloak|coat|armour|armor|robe|mask|kimono))\b",
    ),
    (
        "apparent age",
        "disguise",
        r"\b(?:appeared|looked)\s+(\d+|forty|thirty|young|older|younger)\b",
    ),
    ("voice", "voice", r"\b(soft|low|clear|hoarse|rough|quiet)\s+voice\b"),
    ("gait", "movement", r"\b(limped|stumbled|walked slowly|walked briskly)\b"),
    ("gesture", "mannerism", r"\b(frowned|smiled|clenched (?:her|his|their) fists?)\b"),
    (
        "build",
        "physical",
        r"\b(tall|short|slender|broad-shouldered|slight)\s+(?:woman|man|figure|girl|boy)\b",
    ),
]
compiled = [(f, g, re.compile(p, re.I)) for f, g, p in PATTERNS]


def extract(source, chapters, people, placements, part_index=None, existing=()):
    candidates = [
        dict(
            id=k,
            terms=list(
                dict.fromkeys(
                    [
                        p["name"],
                        *p["aliases"],
                        *(r["term"] for r in p.get("relationships", [])),
                    ]
                )
            ),
        )
        for k, p in people.items()
    ]
    parts, hits = book.lookup(
        dict(chapters=chapters, edition=source), dict(subjects=candidates)
    )
    if part_index is not None:
        book.need(part_index == parts, "Reader parts changed")
    mentions = {}
    for hit in hits:
        a = hit["span"]
        mentions.setdefault((a["chapter"], a["paragraph"]), set()).add(hit["subject"])
    for row in existing:
        a = row["span"]
        if row["association"] in people:
            mentions.setdefault((a["chapter"], a["paragraph"]), set()).add(
                row["association"]
            )
    out = {}
    for c, paragraphs in enumerate(chapters, 1):
        prior = set()
        for p, text in enumerate(paragraphs, 1):
            local = mentions.get((c, p), set())
            recent = prior
            for sentence in re.finditer(r"[^.!?\n]+[.!?]?", text):
                clause = sentence.group()
                named = {
                    s["id"]
                    for s in candidates
                    if s["id"] in local
                    and any(
                        re.search(r"(?<!\w)" + re.escape(t) + r"(?!\w)", clause, re.I)
                        for t in s["terms"]
                    )
                }
                owners = named or (
                    recent
                    if re.search(r"\b(her|his|their|she|he|they)\b", clause, re.I)
                    else set()
                )
                for feature, category, pattern in compiled:
                    for m in pattern.finditer(clause):
                        if not owners:
                            continue
                        a = book.anchor(
                            chapters,
                            parts,
                            c,
                            p,
                            sentence.start() + m.start(),
                            sentence.start() + m.end(),
                        )
                        key = book.digest([source, a, feature])[:20]
                        attribution = re.search(
                            r"\b(?:the )?(\w+)\s+(?:said|claimed|reported|thought)\b",
                            clause,
                            re.I,
                        )
                        out[key] = dict(
                            id=key,
                            subject=next(iter(owners)) if len(owners) == 1 else None,
                            possibilities=sorted(owners),
                            feature=feature,
                            category=category,
                            value=m.group(1).lower(),
                            units=m.group(2) if feature == "height" else None,
                            polarity="negative"
                            if re.search(
                                r"\b(no|without|not)\b", clause[: m.end()], re.I
                            )
                            else "positive",
                            observer=attribution.group(1)
                            if attribution
                            else "unresolved",
                            perspective="testimony"
                            if attribution
                            else (
                                "comparison"
                                if feature == "resemblance"
                                else "observation"
                            ),
                            source=source,
                            span=a,
                            moment=placements.get((c, p)),
                            persistence="from event"
                            if feature == "mark" and "acquired" in m.group().lower()
                            else "scene",
                            context="memory"
                            if re.search(r"remember|recall", text, re.I)
                            else "narration",
                            method="ranked mention" if named else "nearby clause",
                            review="candidate",
                            disclosure=None,
                            layer="source",
                            wordingGroup=book.digest(clause.strip().casefold()),
                        )
                if named:
                    recent = named
            prior = local if text.strip() else set()
    for row in existing:
        if not row["feature"] or row["association"] not in people:
            continue
        k = book.digest([source, row["id"], "design review"])[:20]
        out[k] = dict(
            id=k,
            subject=row["association"],
            possibilities=[row["association"]],
            feature=row["feature"],
            category="physical",
            value=row["wording"],
            units=None,
            polarity="negative"
            if row["interpretation"] == "explicit negative"
            else "unknown",
            observer=row["observer"],
            perspective=row["interpretation"],
            source=source,
            span=row["span"],
            moment=None,
            persistence="open",
            context=row["applicability"],
            method="linked design review",
            review="candidate",
            disclosure=None,
            layer="source",
            wordingGroup=book.digest(row["context"].strip().casefold()),
        )
    return out, parts
