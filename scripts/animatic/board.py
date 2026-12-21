"""Printable landscape proof and episode-break contact sheet from the actual panel registry."""

from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from fractions import Fraction
from html import escape
import subprocess


def tc(f, fps):
    rate = round(float(Fraction(*fps)))
    s, fr = divmod(f, rate)
    h, s = divmod(s, 3600)
    m, s = divmod(s, 60)
    return f"{h:02}:{m:02}:{s:02}:{fr:02}"


def font(pt):
    for f in [
        "/System/Library/Fonts/Supplemental/Arial.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    ]:
        if Path(f).exists():
            return ImageFont.truetype(f, pt)
    return ImageFont.load_default(size=pt)


def print_board(editions, media, out):
    pages = []
    for edition, ed in editions.items():
        for offset in range(0, len(ed["panels"]), 4):
            cards = []
            for i, p in enumerate(ed["panels"][offset : offset + 4], offset + 1):
                sh = next(s for s in ed["shots"] if s["id"] == p["shot"])
                b = next(b for b in ed["blocks"] if b["id"] == p["block"])
                sounds = list(
                    dict.fromkeys(
                        c["label"]
                        for c in ed["cues"]
                        if c["start"] < p["end"] and c["end"] > p["frame"]
                    )
                )
                desc = (
                    b["text"]
                    if b["cue"] in ("action", "sound")
                    else b["cue"] + " — " + b["text"]
                )
                cards.append(
                    f'<article><img src="media/{p["image"]}"><h3>{escape(sh["id"])} · P{i:02} · {escape(p["pose"])} · {tc(p["frame"], ed["fps"])} · {p["end"] - p["frame"]} fr</h3><p>{escape(desc)}</p><small>{escape(sh["camera"])} · {escape(", ".join(sounds))} · {escape("No dialogue" if b["cue"] in ("action", "sound") else "Scratch read")}</small></article>'
                )
            pages.append(
                f"<section><header>The Empty Peg / {edition} <small>Storyboard · sheet {offset // 4 + 1}</small></header><main>{''.join(cards)}</main></section>"
            )
    css = """@page{size:letter landscape;margin:8mm}*{box-sizing:border-box}body{margin:0;color:#253831;font:9pt Arial,sans-serif}section{break-after:page;height:196mm}section:last-child{break-after:auto}header{display:flex;justify-content:space-between;font:17pt Georgia,serif;margin-bottom:2mm}header small{font:10pt Arial}main{display:grid;grid-template-columns:1fr 1fr;grid-auto-rows:91mm;gap:2mm 7mm}article{break-inside:avoid}img{height:54mm;max-width:100%;object-fit:contain;display:block}h3{font-size:10pt;margin:1mm 0}p,small{margin:0;font-size:9pt;line-height:1.25}small{color:#42564d}"""
    html = out / "board-print.html"
    html.write_text(
        '<!doctype html><meta charset="utf-8"><title>The Empty Peg — Storyboard</title><style>'
        + css
        + "</style>"
        + "".join(pages)
    )
    subprocess.run(
        [
            "node",
            Path(__file__).resolve().parents[1] / "storyboard-print.cjs",
            html,
            out / "storyboard.pdf",
        ],
        check=True,
    )
    sheet = Image.new("RGB", (1500, 1120), "#142622")
    d = ImageDraw.Draw(sheet)
    d.text(
        (42, 28),
        "The Empty Peg   /   At the episode break",
        font=font(34),
        fill="#f1e9cc",
    )
    for i, key in enumerate(("A", "B", "B-short")):
        e = editions[key]
        br = e["ranges"]["1"]["end"]
        for j, (f, title) in enumerate(
            ((br - 1, "Episode one ends"), (br, "Episode two opens"))
        ):
            p = next(p for p in reversed(e["panels"]) if p["frame"] <= f)
            img = Image.open(media / p["image"]).resize((530, 298))
            x = 46 + j * 733
            y = 90 + i * 341
            sheet.paste(img, (x, y))
            d.text(
                (x, y + 300),
                f"{key}   ·   {title}   ·   {tc(f, e['fps'])}",
                font=font(21),
                fill="#f3ecd9",
            )
    Image.init()
    sheet.save(out / "episode-breaks.jpg", quality=90)
