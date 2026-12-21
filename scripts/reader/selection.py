"""Locate comparison-token spans; retain only original-source slices for release."""

import hashlib
import html
import json
from pathlib import Path
import re
import sqlite3
import unicodedata

WORD = re.compile(r"[^\W_]+")


def normalize(text):
    return unicodedata.normalize("NFKC", text).casefold()


def tokens(text):
    return WORD.findall(normalize(text))


def signature(words):
    return hashlib.sha256(" ".join(words).encode("utf-8")).hexdigest()


def filehash(path):
    with Path(path).open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


class ReaderError(ValueError):
    """Messages safe to show in the operator terminal."""


def need(ok, message):
    if not ok:
        raise ReaderError(message)


def archive(path, expected, universe):
    need(
        all(not Path(str(path) + ext).exists() for ext in ("-wal", "-shm", "-journal")),
        "Snapshot has sidecars",
    )
    need(filehash(path) == expected, "Snapshot pin differs")
    db = sqlite3.connect(path.resolve().as_uri() + "?mode=ro&immutable=1", uri=True)
    db.row_factory = sqlite3.Row
    try:
        need(
            db.execute("select universe from archive").fetchone()[0] == universe,
            "Wrong universe",
        )
        need(
            db.execute("pragma integrity_check").fetchone()[0] == "ok"
            and not db.execute("pragma foreign_key_check").fetchone(),
            "Invalid restore",
        )
        rows = db.execute("""select f.alias,f.occurrence,f.revision,f.location,f.access,f.status,
                    p.n,p.raw from current_file f left join paragraph p on p.payload=f.payload
                    where f.branch='manuscript' and f.role='primary'""")
        projects = {}
        for row in rows:
            loc = json.loads(row["location"])
            items = loc["items"]
            need(
                items and loc["candidates"] == [items[-1]["key"]],
                "Ambiguous binder ordering",
            )
            item = dict(
                project=row["alias"],
                occurrence=row["occurrence"],
                revision=row["revision"],
                binder=[i["title"] for i in items],
                order=items[-1]["key"],
                paragraph=row["n"] or 0,
                text=row["raw"] or "",
                barrier=row["access"] != "readable"
                or row["status"] not in ("extracted", "empty"),
            )
            projects.setdefault(row["alias"], []).append(item)
        for rows in projects.values():
            rows.sort(key=lambda r: (r["order"], r["paragraph"]))
            need(
                len({(r["order"], r["paragraph"]) for r in rows}) == len(rows),
                "Unresolved binder order",
            )
        return projects
    finally:
        db.close()


def original_offset(text, normalized, offset):
    # Include only complete original codepoints. A compatibility expansion may make
    # an interior comparison boundary impossible; never round outwards.
    if text == normalized:
        return offset
    for i in range(len(text) + 1):
        prefix = normalize(text[:i])
        if len(prefix) == offset and prefix + normalize(text[i:]) == normalized:
            return i
    raise ValueError("Normalization boundary needs original inputs")


def slice_rows(rows, locations, start, end):
    a, lo, _ = locations[start]
    b, _, hi = locations[end - 1]
    parts = []
    for index in range(a, b + 1):
        row = rows[index]
        need(not row["barrier"], "Selection crosses unavailable manuscript text")
        raw = row["text"]
        left = original_offset(raw, normalize(raw), lo) if index == a else 0
        right = original_offset(raw, normalize(raw), hi) if index == b else len(raw)
        parts.append(
            {
                **{k: v for k, v in row.items() if k not in ("text", "barrier")},
                "start": left,
                "stop": right,
                "sourceLength": len(raw),
                "text": raw[left:right],
            }
        )
    return parts


def locate(projects, specs):
    hits = [[] for _ in specs]
    candidates = [[] for _ in specs]
    near = [[] for _ in specs]
    wanted = {s[k] for s in specs for k in ("first", "last")}
    anchor_counts = dict.fromkeys(wanted, 0)
    for alias, rows in projects.items():
        words, locations, barriers = [], [], []
        for i, row in enumerate(rows):
            if row["barrier"]:
                barriers.append(len(words))
                continue
            for token in WORD.finditer(normalize(row["text"])):
                words.append(token.group())
                locations.append((i, token.start(), token.end()))
        found = {key: [] for key in wanted}
        for i in range(len(words) - 31):
            digest = signature(words[i : i + 32])
            if digest in found:
                found[digest].append(i)
        for key, positions in found.items():
            anchor_counts[key] += len(positions)
        for j, s in enumerate(specs):
            date = tokens(s["date"])
            dates = [
                i
                for i, w in enumerate(words)
                if w == date[0] and words[i : i + len(date)] == date
            ]
            near[j].extend(
                {k: rows[locations[i][0]][k] for k in ("project", "order", "paragraph")}
                for i in dates
            )
            starts, ends = found[s["first"]], found[s["last"]]
            for i in starts:
                end = i + s["count"]
                if (
                    end - 32 in ends
                    and signature(words[i:end]) == s["full"]
                    and not any(i < x < end for x in barriers)
                ):
                    hits[j].append(
                        dict(
                            project=alias,
                            begin=i,
                            end=end,
                            match="verified",
                            parts=slice_rows(rows, locations, i, end),
                        )
                    )
            if len(starts) == len(ends) == 1:
                i, end = starts[0], ends[0] + 32
                if (
                    i < end
                    and abs(end - i - s["count"]) <= max(32, s["count"] // 20)
                    and any(i <= d < i + 32 for d in dates)
                    and not any(i < x < end for x in barriers)
                ):
                    candidates[j].append(
                        dict(
                            project=alias,
                            begin=i,
                            end=end,
                            match="candidate",
                            parts=slice_rows(rows, locations, i, end),
                        )
                    )
    counts = list(map(len, hits))
    blocked = dict(
        status="selection required", counts=counts, dateCandidates=near, selections=[]
    )
    if 1 not in counts or any(n > 1 for n in counts):
        return blocked
    pair = [h if h else c for h, c in zip(hits, candidates)]
    if any(len(p) != 1 for p in pair):
        return blocked
    a, b = (p[0] for p in pair)
    if a["project"] != b["project"] or a["end"] > b["begin"]:
        return blocked
    for sel, spec in zip((a, b), specs):
        sel["anchorCounts"] = [anchor_counts[spec[k]] for k in ("first", "last")]
    last, first = a["parts"][-1], b["parts"][0]
    rows = projects[a["project"]]
    between = [
        r
        for r in rows
        if (last["order"], last["paragraph"])
        < (r["order"], r["paragraph"])
        < (first["order"], first["paragraph"])
    ]
    return dict(
        status="verified" if counts == [1, 1] else "selection required",
        counts=counts,
        gapTokens=b["begin"] - a["end"],
        interveningParagraphs=len(between),
        unavailableGapItems=sum(r["barrier"] for r in between),
        selections=[a, b],
    )


def include_confirmed_punctuation(rows, sel, visible):
    """Only extend a fully matched cut to a corroborated original paragraph edge."""
    extensions = [0, 0]
    visible = visible.strip()
    if sel["match"] == "verified":
        for side, part in enumerate((sel["parts"][0], sel["parts"][-1])):
            row = next(
                r
                for r in rows
                if (r["order"], r["paragraph"]) == (part["order"], part["paragraph"])
            )
            raw = row["text"]
            margin = raw[: part["start"]] if side == 0 else raw[part["stop"] :]
            if not margin or not all(
                unicodedata.category(c).startswith("P") for c in margin
            ):
                continue
            edge = visible if side == 0 else visible[::-1]
            run = next(
                (
                    n
                    for n, c in enumerate(edge)
                    if not unicodedata.category(c).startswith("P")
                ),
                len(edge),
            )
            if edge[:run] != (margin if side == 0 else margin[::-1]):
                continue
            if side == 0:
                part["start"] = 0
            else:
                part["stop"] = len(raw)
            part["text"] = raw[part["start"] : part["stop"]]
            extensions[side] = len(margin)
    sel["confirmedEdgeCharacters"] = extensions


def comparison_preview(sel):
    comparison = sel["comparison"]
    lexical = comparison["decoded"]
    agree = "agree" if lexical["equal"] else "differ"
    changes = comparison["characterChanges"]
    start, end = sel["anchorCounts"]
    structure = "align" if comparison["paragraphAlignment"] else "require review"
    counts = {}
    for change in changes:
        kind = change["kind"]
        counts[kind] = counts.get(kind, 0) + 1
    summary = ", ".join(f"{n} {html.escape(kind)}" for kind, n in counts.items())
    details = [
        f"<p>The complete comparison-word sequences {agree}. Paragraph boundaries {structure}. "
        f"Character differences against the selected archive wording: {summary or 'none'}.</p>",
        "<details><summary>Comparison and normalization details</summary>",
        f"<p>Original comparison words: {comparison['original']['count']}. "
        f"Decoded: {lexical['count']}. Archive: {comparison['archiveCount']}. "
        f"Opening anchor occurrences: {start}. Closing: {end}. "
        f"Full decoded signature agrees: {'yes' if lexical['fullSignatureEqual'] else 'no'}. "
        f"External paragraphs: {comparison['externalParagraphs']}. Archive: {comparison['archiveParagraphs']}.</p>",
        f"<p>{html.escape(comparison['version'])} decoded {len(comparison['transformations'])} character references "
        "in the external comparison view. Archive spelling and punctuation are displayed above.</p>",
    ]
    if comparison["spacingEquivalent"]:
        details.insert(
            1,
            "<p>The displayed wording and punctuation agree character for character when non-breaking and ordinary spaces are treated alike.</p>",
        )
    markup = comparison["markup"]
    emphasis = sum(m["kind"] == "emphasis delimiter" for m in markup) // 2
    escapes = sum(m["kind"] == "Markdown escape" for m in markup)
    opening, closing = sel["confirmedEdgeCharacters"]
    details.append(
        f"<p>Presentation differences: {emphasis} Markdown emphasis spans and {escapes} escaped "
        f"punctuation marks. Punctuation corroborated beyond the opening and closing words: "
        f"{opening} and {closing} archive characters.</p>"
    )
    if comparison["transformations"]:
        details.append("<ul>")
        for edit in comparison["transformations"]:
            points = " ".join(f"U+{ord(c):04X}" for c in edit["value"])
            details.append(
                f"<li>Original character {edit['offset']} (zero-based) · "
                f"<code>{html.escape(edit['spelling'])}</code> → {points}</li>"
            )
        details.append("</ul>")
    if comparison["withheld"]:
        details.append(
            f"<p>Review {len(comparison['withheld'])} references retained in possible literal Markdown contexts.</p>"
        )
    if changes:
        details.append("<ul>")
        for change in changes:
            a, b = change["external"]
            details.append(
                f"<li>{html.escape(change['kind'])} · archive ¶{change['paragraph']} · "
                f"presented upload characters [{a}, {b}) (zero-based).</li>"
            )
        details.append("</ul>")
    details.append("</details>")
    return details


def preview(root, result, specs, edition, context):
    e = html.escape
    body = [
        "<h1>Two-chapter reader</h1>",
        f"<p>Local preview · Edition {e(edition)} · {e(result['status'])}</p>",
    ]
    if result["selections"]:
        if "comparison" not in result["selections"][0]:
            body.append(
                "<p>Manifest signatures only. Supply both original uploads to check punctuation and paragraph boundaries.</p>"
            )
        for i, sel in enumerate(result["selections"]):
            parts = sel["parts"]

            def trail(p):
                return " / ".join(p["binder"])

            text = [p["text"] for p in parts]
            body.extend(
                [
                    f"<h2>Chapter {i + 1} · {e(specs[i]['date'])}</h2>",
                    f"<p>{e(trail(parts[0]))} (¶{parts[0]['paragraph']}) → {e(trail(parts[-1]))} (¶{parts[-1]['paragraph']})</p>",
                    f"<p>Public label {e(edition)}-{i + 1} · {e(sel['match'])} · {len(parts)} paragraphs · {sel['end'] - sel['begin']} archive comparison words / {specs[i]['count']} supplied.</p>",
                    f"<p>Excluded outer edges: {parts[0]['start']} original characters before the opening, "
                    f"{parts[-1]['sourceLength'] - parts[-1]['stop']} after the closing in their respective paragraphs.</p>",
                    f"<p>Opening: {e(text[0][:220])}</p><p>Closing: {e(text[-1][-220:])}</p>",
                    "<details><summary>Read every permitted paragraph</summary>"
                    + "".join("<p>" + e(t) + "</p>" for t in text)
                    + "</details>",
                ]
            )
            if "comparison" in sel:
                body.extend(comparison_preview(sel))
        body.append(
            f"<p>Excluded gap: {result['gapTokens']} comparison words, {result['interveningParagraphs']} intervening paragraphs, {result['unavailableGapItems']} unavailable items. Cuts follow the matched outer words. A verified upload can also confirm the exact punctuation up to an original paragraph edge.</p>"
        )
    else:
        for i, c in enumerate(result.get("dateCandidates", [[], []])):
            body.append(
                f"<p>Selection {i + 1}: {result['counts'][i]} full matches. Date-heading candidates (binder item / paragraph): "
                + e(", ".join(f"{x['order']} / {x['paragraph']}" for x in c) or "none")
                + ".</p>"
            )
        body.append(
            "<p>Release blocked. Supply the original two Markdown files locally for comparison or review a revised selection.</p>"
        )
    if result["selections"]:
        body.append(
            "<p>Both ranges occur in the same manuscript in the order shown.</p>"
        )
        if result["status"] == "verified":
            body.append(
                "<p>Eligible for your approval. Review both selections before approving this edition.</p>"
            )
        else:
            body.append(
                "<p>Review required. Inspect the differences and outer cuts before deciding whether to select this archive wording.</p>"
            )
    body.append(
        "<h2>What the host could read</h2><p>Repeated calls can retrieve all selected text. The host may retain anything returned. Stopping or disabling access cannot recall earlier chat content.</p><p>Only edition labels, local paragraph and part numbers, selected wording and bounded references are exposed. Tools: status, search, passage"
        + (", exact Burr context" if context else "")
        + ". All other source material, original binder metadata, graph, editorial and production records stay outside the export. Approval and start are separate local actions.</p>"
    )
    (root / "preview.html").write_text(
        '<!doctype html><html lang="en"><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src &apos;none&apos;; style-src &apos;unsafe-inline&apos;"><meta name="viewport" content="width=device-width"><title>Private reader preview</title><style>body{max-width:48rem;margin:3rem auto;padding:0 1rem;font:18px/1.55 Georgia}p{white-space:pre-wrap}summary{cursor:pointer}</style><main>'
        + "".join(body)
        + "</main></html>"
    )
