"""Check the actual printable pages and the restricted image and tracks."""

import json
import subprocess
import xml.etree.ElementTree as ET
import numpy as np
from PIL import Image
from .media import probe, decode
from .timeline import read, require, identifying_cue


def audit(r, s, editions):
    web = r / "player"
    b = read(s / "binding.json")
    concealed = read(s / b["screenplay"] / "plan.json")["concealedCues"]
    words = subprocess.check_output(["pdftotext", "-bbox", web / "storyboard.pdf", "-"])
    root = ET.fromstring(words)
    pages = root.findall(".//{*}page")
    require(
        len(pages) == sum((len(e["panels"]) + 3) // 4 for e in editions.values()),
        "Unexpected printed page count",
    )
    transcript = []
    for page in pages:
        w, h = map(float, (page.get("width"), page.get("height")))
        require(w > h, "Landscape print changed")
        for word in page.findall(".//{*}word"):
            require(
                float(word.get("xMin")) >= 0
                and float(word.get("xMax")) <= w
                and float(word.get("yMin")) >= 0
                and float(word.get("yMax")) <= h,
                "Print text extends outside the page",
            )
            transcript.append(word.text or "")
    text = " ".join(transcript)
    require(
        "I saw the keeper cross." in text
        and "What time did you tie up last night?" in text,
        "Missing printed lines",
    )
    require(not identifying_cue(text, concealed), "Unreleased speaker in print")
    for ed in editions.values():
        clue = ed["ranges"]["crossing"] + ed["clue"]
        require(
            all(not c["start"] <= clue < c["end"] for c in ed["captions"]),
            "Caption covers the clue",
        )
        require(
            all(
                not identifying_cue(c["text"] + " " + c["speaker"], concealed)
                for c in ed["captions"]
            ),
            "Unexpected identifying caption",
        )
    still = np.asarray(
        Image.open(s / "restricted/clue.png").convert("RGB"), dtype=np.int16
    )
    count = 0
    for packet in (r / "restricted").iterdir():
        require(
            {p.name for p in packet.iterdir()} == {"index.html", "study.mp4"},
            "Unexpected restricted file",
        )
        movie = packet / "study.mp4"
        data = probe(movie)
        require(
            len(data["streams"]) == 1
            and data["streams"][0]["codec_type"] == "video"
            and not data["streams"][0]["disposition"]["attached_pic"],
            "Restricted hidden track",
        )
        messages = (
            json.dumps(data["streams"][0].get("tags", {}))
            + json.dumps(data["format"].get("tags", {}))
            + (packet / "index.html").read_text()
        )
        require(
            not identifying_cue(messages, concealed) and "workfiles" not in messages,
            "Restricted metadata disclosure",
        )
        decoder = decode(movie)
        try:
            for i in range(24):
                raw = decoder.stdout.read(still.size)
                require(len(raw) == still.size, "Restricted image missing")
                actual = np.frombuffer(raw, dtype=np.uint8).reshape(still.shape)
                require(
                    float(np.abs(still - actual).mean()) < 3,
                    "Restricted image differs from the permitted still",
                )
            require(
                not decoder.stdout.read(1) and decoder.wait() == 0,
                "Unexpected restricted sample length",
            )
        finally:
            decoder.stdout.close()
            if decoder.poll() is None:
                decoder.kill()
        count += 1
    require(count > 0, "No restricted screening")
    return dict(
        landscapePages=len(pages),
        restrictedSamples=count,
        restrictedPictureFrames=24,
        restrictedAudioTracks=0,
        captionAtClue=False,
    )
