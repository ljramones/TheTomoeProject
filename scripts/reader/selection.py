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


def preview(root, result, specs, edition, context):
    e = html.escape
    body = [
        "<h1>Two-chapter reader</h1>",
        f"<p>Local preview · Edition {e(edition)} · {e(result['status'])}</p>",
    ]
    if result["selections"]:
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
        body.append(
            f"<p>Excluded gap: {result['gapTokens']} comparison words, {result['interveningParagraphs']} intervening paragraphs, {result['unavailableGapItems']} unavailable items. At each outer edge the selection stops at the matched word boundary. Adjacent punctuation and whitespace outside the boundary are excluded from this edition.</p>"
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
    if result.get("alignment"):
        body.append(
            "<details><summary>Differences from the supplied originals (comparison words)</summary><pre>"
            + e(result["alignment"])
            + "</pre></details>"
        )
    if result["status"] != "verified" and result["selections"]:
        body.append(
            "<p>The archive candidate is bounded by matching opening and closing anchors. Full-text verification is incomplete. To use this archive wording, review both complete selections, then explicitly select this edition locally before approval.</p>"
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
