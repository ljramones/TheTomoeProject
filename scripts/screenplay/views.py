from html import escape
from pathlib import Path
import re
import shutil


def e(value):
    return escape(str(value), quote=True)


def time(n):
    return f"{'-' if n < 0 else ''}{abs(n) // 60:02}:{abs(n) % 60:02}"


def span(pair):
    if pair is None:
        return "untimed"
    return time(pair[0]) if pair[0] == pair[1] else "–".join(time(n) for n in pair)


def duration(row):
    if None in row["intervals"]:
        return None
    return [sum(x[i] for x in row["intervals"]) for i in range(2)]


def paragraph(block):
    text = e(block["text"])
    if block["cue"] in ("sound", "action"):
        return f'<p class="{block["cue"]}">{text}</p>'
    return f'<div class="speech"><b>{e(block["cue"])}</b><p>{text}</p></div>'


def scene(row):
    return (
        f'<article class="scene" id="s-{row["id"]}"><h2>{e(row["heading"])}</h2>'
        + "".join(map(paragraph, row["blocks"]))
        + "</article>"
    )


def page(path, title, section, body):
    nav = "".join(
        f'<a href="{dest}"'
        + (' aria-current="page"' if name == section else "")
        + f">{name}</a>"
        for name, dest in [
            ("Read", "index.html"),
            ("Plan", "plan.html"),
            ("Compare", "compare.html"),
        ]
    )
    path.write_text(
        f'<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>{e(title)}</title><link rel="stylesheet" href="reader.css"><header><span>Tomoe / Screenplay</span><nav>{nav}</nav></header><main>{body}</main></html>'
    )


def clockline(clock):
    s, o, r = [span(clock["totals"][k]) for k in ("scripted", "outlined", "reserved")]
    lo, hi = clock["balance"]
    balance = (
        span([lo, hi]) + " unallocated"
        if lo >= 0
        else span([-hi, -lo]) + " overrun"
        if hi <= 0
        else f"{time(-lo)} over to {time(hi)} under"
    )
    if lo == hi == 0:
        balance = (
            "no time left on the known subtotal" if clock["unknown"] else "exact fit"
        )
    if clock["unknown"]:
        balance += " on known intervals · provisional; untimed: " + ", ".join(
            clock["unknown"]
        )
    return f"{s} scripted · {o} outlined · {r} reserved. Known subtotal {span(clock['known'])} of {time(clock['target'])} · {balance}."


def summary(rows):
    return (
        span([sum(x[i] for row in rows for x in row["intervals"]) for i in range(2)])
        if all(None not in r["intervals"] for r in rows)
        else "partly untimed"
    )


def timing_basis(rows):
    measured = sum(len(r["measured"]) for r in rows)
    if not measured:
        return "estimated"
    return (
        "measured"
        if measured == sum(len(r["blocks"]) for r in rows)
        else "measured and estimated"
    )


def boundary(board):
    rows = board["1"]["rows"]
    return next((r for r in reversed(rows) if r["kind"] == "scripted"), None)


def boundary_text(row):
    if not row:
        return "No scripted ending yet."
    return " ".join(b["text"] for b in row["blocks"][-2:])


def editorial(board):
    here = {
        b["beat"]
        for r in board["1"]["rows"]
        if r["kind"] == "scripted"
        for b in r["beats"]
    }
    if "S3" in here:
        return "Nia’s allegation travels into the break. Will the guard act on what she said?"
    if "S2" in here:
        return "The red shape disappears before anyone names the passenger. Whom did Nia think she saw?"
    return "The ending has changed. Review the question carried by the last scripted scene."


def write(folder, data):
    folder.mkdir()
    shutil.copyfile(Path(__file__).with_name("reader.css"), folder / "reader.css")
    title, cut, board, cfg, analysis = (
        data[k] for k in ("title", "selected", "board", "config", "assessment")
    )
    current = board[cut]
    for ep, name in [("1", "index"), ("2", "next")]:
        rows = [r for r in current[ep]["rows"] if r["kind"] == "scripted"]
        heading = (
            title
            if ep == "1"
            else "The following morning"
            if rows and rows[0]["scene"] == "dawn"
            else "Across the break"
        )
        text = f'<div class="pages"><h1>{e(heading)}</h1><p class="sub">Cut {cut} · Episode {ep} {"sequence" if ep == "1" else "opening pages"} · {summary(rows)} {timing_basis(rows)}</p>'
        text += "".join(scene(r) for r in rows)
        text += (
            '<footer><a href="next.html">Read the next episode’s opening →</a> · <a href="notes.html">Author notes and evidence</a></footer></div>'
            if ep == "1"
            else '<footer><a href="index.html">Return to the sequence</a></footer></div>'
        )
        page(folder / (name + ".html"), heading, "Read", text)
    text = f'<h1>The episode board</h1><p class="sub">Cut {cut} · {time(cfg["target"])} including titles · minutes and seconds</p>'
    for ep, episode in current.items():
        text += (
            f"<h2>Episode {ep}"
            + (" · partial opening and later outline" if ep == "2" else "")
            + "</h2>"
        )
        text += f"<p>{e(clockline(episode['clock']))}</p>"
        if ep == "1":
            reserve = episode["clock"]["totals"]["reserved"]
            text += f"<p>Story allowance after reservations: {span([cfg['target'] - reserve[1], cfg['target'] - reserve[0]])}.</p>"
        text += '<ol class="board">'
        for r in episode["rows"]:
            dest = (
                (("index" if ep == "1" else "next") + ".html#s-" + r["id"])
                if r["kind"] == "scripted"
                else ("notes.html#n-" + r["id"])
            )
            text += f'<li><span class="meta">{r["kind"].capitalize()} · {span(duration(r))} {timing_basis([r]) if r["kind"] == "scripted" else ""}</span><h3><a href="{dest}">{e(r["title"])}</a></h3><p>{e(r["purpose"])}</p><p>{e(r["turn"])}</p></li>'
        text += "</ol>"
    page(folder / "plan.html", "Episode board", "Plan", text)
    text = '<h1>Where to leave the river</h1><p class="decision">For a break built on the viewer’s own suspicion, choose the image in B. Choose A if the accusation should hang over the interval. The choice rests on what you want the silence to do.</p><div class="grid">'
    if any(
        not boundary(board[k]) or boundary(board[k])["scene"] != expected
        for k, expected in [("A", "account"), ("B", "crossing")]
    ):
        text = '<h1>Where to leave the river</h1><p class="decision">The endings have been rearranged. Read the last moment and the next opening together before choosing the break.</p><div class="grid">'
    for label, episodes in board.items():
        row = boundary(episodes)
        following = next(
            (r for r in episodes["2"]["rows"] if r["kind"] == "scripted"), None
        )
        text += f'<section><h2>Cut {label} · {e(row["title"]) if row else "Unscripted"}</h2><p>{e(editorial(episodes))}</p><p class="quote"><mark>{e(boundary_text(row))}</mark></p>'
        text += f"<p>Next page: <b>{e(following['heading']) if following else 'Unwritten'}</b></p><p>{e(following['blocks'][0]['text']) if following else ''}</p>"
        for ep, value in episodes.items():
            text += f'<p class="meta">Episode {ep} · {e(clockline(value["clock"]))}</p>'
        text += f'<p><a href="cut-{label}.html">Read both sides of this break</a></p></section>'
        both = ""
        for ep, value in episodes.items():
            both += f"<h2>Episode {ep}</h2>" + "".join(
                scene(r) for r in value["rows"] if r["kind"] == "scripted"
            )
        page(
            folder / f"cut-{label}.html",
            f"Cut {label}",
            "Compare",
            f'<div class="pages"><h1>Cut {label}</h1>{both}</div>',
        )
    text += "</div><h2>What moves</h2>"

    def placements(episodes):
        return {r["id"]: (ep, r) for ep, v in episodes.items() for r in v["rows"]}

    a, b = map(placements, (board["A"], board["B"]))
    for ep in ("1", "2"):
        ac, bc = [board[k][ep]["clock"] for k in ("A", "B")]
        delta = [bc["known"][i] - ac["known"][i] for i in range(2)]
        if delta[0] == delta[1] and delta[0]:
            text += f"<p>Episode {ep}’s known subtotal is {time(abs(delta[0]))} {'longer' if delta[0] > 0 else 'shorter'} in B.</p>"
    for k in dict.fromkeys([*a, *b]):
        if k not in a or k not in b:
            text += f"<p>{e(k)} appears in only one cut.</p>"
            continue
        ep, r = a[k]
        dest, other = b[k]
        if ep != dest:
            text += f"<p><strong>{e(r['title'])}</strong> moves from episode {ep} to {dest}: {span(duration(other))}. It plays once in each cut.</p>"
        if r["blocks"] != other["blocks"]:
            for label, src, vers in [("A", r, other), ("B", other, r)]:
                for block in src["blocks"]:
                    if block not in vers["blocks"]:
                        text += f'<p class="quote">{label} · <mark>{e(block["text"])}</mark></p>'
    for label, episodes in board.items():
        report = analysis["cuts"][label]
        text += f"<h3>Cut {label} · setup and disclosure</h3>" + consequences(
            episodes, report
        )
        at_break = (
            analysis["cuts"][label + "-break"]["signals"]
            .get("first", {})
            .get("rows", [])
        )
        text += (
            "<p>On reviewed pages at the break: "
            + e(
                " ".join(s["text"] for s in at_break)
                or "No registered disclosure assessed."
            )
            + "</p>"
        )
        confirmed = any(
            s["basis"] == "confirm"
            for s in analysis["cuts"][label + "-pages"]["signals"]
            .get("first", {})
            .get("rows", [])
        )
        text += (
            "<p>"
            + (
                "Identity confirmed on the reviewed pages."
                if confirmed
                else "Identity remains unconfirmed on the reviewed pages."
            )
            + "</p>"
        )
        for name, thread in cfg.get("threads", {}).items():
            loc = [
                (ep, r["id"], r["kind"])
                for ep, v in episodes.items()
                for r in v["rows"]
                if any(p["beat"] == thread["payoff"] for p in r["beats"])
            ]
            if not loc:
                state = thread["absent"]
            elif loc[0][0] == "2":
                state = (
                    f"{thread['carry']} at the break; payoff {loc[0][2]} at {loc[0][1]}"
                )
            else:
                state = (
                    "resolved on reviewed pages"
                    if confirmed
                    else "payoff moved into episode one; review its disclosure"
                )
            text += f"<p>Thread · {e(name)}: {e(state)}.</p>"
        origin = [
            p["beat"]
            for ep in episodes.values()
            for r in ep["rows"]
            for p in r["beats"]
        ]
        if "S6" in origin and (
            "S4" not in origin or origin.index("S6") < origin.index("S4")
        ):
            text += '<p class="note">First identity disclosure moved before its dawn boundary on the mystery thread. Recheck this placement. Screen permissions remain placement-specific.</p>'
    text += '<details><summary>Open the source and adaptation evidence</summary><p><a href="notes.html">Read exact occurrences, decisions and staging questions</a></p></details>'
    page(folder / "compare.html", "Compare episode endings", "Compare", text)
    notes(folder, data)


def consequences(episodes, report):
    positions = {}
    for ep, value in episodes.items():
        for row in value["rows"]:
            for placement in row["beats"]:
                positions.setdefault(placement["beat"], []).append(
                    f"{placement['id']} (episode {ep}, {row['kind']})"
                )

    def pos(beat):
        return ", ".join(positions.get(beat, ["absent"]))

    text = f"<p>Cloak association: {e(pos('S1'))}. Crossing: {e(pos('S2'))}. Testimony: {e(pos('S3'))}. Dawn questioning: {e(pos('S4'))}.</p>"
    motivation = any(
        f["decision"] == "dS4" and f["kind"] == "required" for f in report["effects"]
    )
    text += (
        '<p class="note">The guard’s recorded motivation is missing at dawn.</p>'
        if motivation
        else "<p>The account precedes the guard’s question. He heard Nia; his belief is unestablished.</p>"
        if "S3" in positions and "S4" in positions
        else "<p>The motivation chain needs review.</p>"
    )
    text += f"<p>Loan flashback: {e(pos('S5'))}. A loan revises suspicion without confirming the wearer. First registered identity disclosure: {e(pos('S6'))}."
    if "S6" not in positions:
        text += " Identity remains unconfirmed."
    text += "</p>"
    for effect in report["effects"]:
        if effect["kind"] in ("unassessed", "open promise"):
            continue
        text += f'<p class="note">{e(effect["reason"])} · {e(effect["where"])} · {e(effect["thread"] or "")}</p>'
    return text


def notes(folder, data):
    cut, board, cfg = data["selected"], data["board"], data["config"]
    text = '<h1>Author notebook</h1><p class="sub">Private adaptation decisions and evidence</p>'
    for ep, value in board[cut].items():
        for r in value["rows"]:
            sid = r["scene"]
            text += f'<section id="n-{r["id"]}" class="panel"><h2>{e(r["title"])}</h2><p>{e(cfg["notes"].get(sid, r["turn"]))}</p>'
            if r["kind"] == "outlined" and not r["beats"]:
                text += "<p>Invented connective material. No source occurrence asserted.</p>"
            sources = set(cfg["scenes"].get(sid, {}).get("sources", []))
            sources.update(p["beat"] for p in r["beats"])
            for block in r["blocks"]:
                sources.update(data["reviews"][block["id"]]["sources"])
            for key in sorted(sources):
                for c in cfg["pins"].get(key, []):
                    text += f"<blockquote>{e(c['quote'])}</blockquote><small>{e(c['project'])} · {e(c['title'])} · {e(c['occurrence'])} · {e(c['ref'])}</small>"
            for block in r["blocks"]:
                item = data["reviews"][block["id"]]
                text += f"<p><b>{e(block['id'])}</b> · {e(item['mode'])}. {e(' '.join(item['issues']))}</p>"
            placed_data = data["assessment"]["cuts"][cut]["placements"]
            for place in r["beats"]:
                beat = placed_data[place["id"]]
                for intent in beat["intent"]:
                    text_note = intent.get("purpose", "")
                    signals = " ".join(
                        f"{s['view']} · {s['basis']}: {s['text']}"
                        for s in intent.get("signals", [])
                    )
                    # Keep author intent and knowledge registers on the private notes page only.
                    text += f"<details><summary>{e(intent['role'].capitalize())} · {e(intent['thread'])}</summary><p>{e(text_note)}</p><p>{e(signals)}</p></details>"
            text += "</section>"
    landing = next(
        (
            (ep, r["id"])
            for ep, episode in board[cut].items()
            for r in episode["rows"]
            if r["scene"] == "crossing"
        ),
        None,
    )
    where = (
        "the landing"
        if not landing
        else f'<a href="{("index" if landing[0] == "1" else "next")}.html#s-{landing[1]}">the midnight landing</a>'
    )
    text += f"<h2>Midnight design references</h2><p>The silhouette establishes an outline. How wet is the hem at {where}? Leave it open until the boarding geography is decided.</p>"
    text += "".join(
        f"<blockquote>{e(line)}</blockquote>" for line in data["card"]["framing"]
    )
    for design in data["card"]["designs"]:
        if design["appearance"] == "Hooded silhouette" and "image" in design:
            text += f'<figure><img width="240" src="{e(design["image"])}" alt="Approved hooded silhouette"><figcaption>Midnight · {e(design["designRevision"])}</figcaption></figure>'
    for label, card in [
        ("Original", data["original"]),
        ("Current midnight release", data["card"]),
    ]:
        for d in card["designs"]:
            colour = d.get("swatch", "")
            chip = (
                f'<span class="swatch" style="background:{colour}"></span>'
                if re.fullmatch("#[0-9A-Fa-f]{6}", colour)
                else ""
            )
            text += f"<p>{e(label)} · {chip} {e(d['appearance'])} {e(colour)} · {e(d['designRevision'])}</p>"
    deps = data["assessment"]["visualPlacement"]["designDependencies"]
    registered = any("swatch" in required for required in deps.values())
    text += (
        "<p>Midnight placement only. Dusk and the loan need separate permissions. "
        + (
            "Recheck the registered swatch dependency before combining revisions."
            if registered
            else "No artwork-to-swatch dependency is registered."
        )
        + "</p>"
    )
    text += f"<p>Dialogue at {cfg['rate']} words/minute. Overlapping action and speech share an interval. Pauses follow it.</p>"
    measured = [(key, t) for key, t in cfg["timing"].items() if "measured" in t]
    text += (
        "<p>No timed reading or animatic has been supplied.</p>"
        if not measured
        else "".join(
            f"<p>Measured {e(key)}: {time(t['measured'])} · {e(t['reading'])}</p>"
            for key, t in measured
        )
    )
    for key, t in cfg["timing"].items():
        if "override" in t:
            text += f"<p>Manual timing for {e(key)}: {e(t['reason'])}</p>"
    page(folder / "notes.html", "Author notebook", "Plan", text)
