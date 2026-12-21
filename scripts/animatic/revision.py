"""Save a private edit or remux its frame and sample selections into a new movie."""

from fractions import Fraction
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import wave
from .timeline import read, write, require, sample_at
from .media import link, video, vtt


def save_revision(root, label, file, export):
    private = root / "private"
    editions = read(private / "manifest.json")["editions"]
    draft = read(file) if file else dict(base=label)
    require(
        isinstance(draft, dict)
        and set(draft)
        <= {"base", "version", "edition", "testimony", "holds", "omitDusk", "fault"},
        "Unknown revision fields",
    )
    base = draft["base"]
    require(base in editions, "Unknown base edit")
    ed = editions[base]
    identity = hashlib.sha256((root / "player/screening.js").read_bytes()).hexdigest()
    if file:
        require(
            draft.get("version") == 1
            and draft.get("edition") == read(private / "edition.json")["id"],
            "Stale edit revision",
        )
    result = subprocess.run(
        [
            "node",
            "-e",
            "const l=require(process.argv[1]);let s='';process.stdin.on('data',x=>s+=x);process.stdin.on('end',()=>{let [e,d]=JSON.parse(s); console.log(JSON.stringify(l.assemble(e,d)))})",
            str(root / "player/layout.js"),
        ],
        input=json.dumps([ed, draft]),
        text=True,
        capture_output=True,
        check=True,
    )
    layout = json.loads(result.stdout)
    require(
        not export or not layout["issues"],
        "Resolve the private edit findings before export",
    )
    obj = dict(
        schema="animatic/revision.v1",
        edition=identity,
        base=base,
        selection=draft,
        **layout,
    )
    key = hashlib.sha256(json.dumps(obj, sort_keys=True).encode()).hexdigest()[:18]
    revisions = root / "revisions"
    revisions.mkdir(exist_ok=True)
    dest = revisions / key
    with tempfile.TemporaryDirectory(dir=revisions) as tmp:
        temp = Path(tmp)
        if not dest.exists():
            stage = temp / "new"
            stage.mkdir()
            write(stage / "revision.json", obj)
            stage.rename(dest)
        if export and not (dest / "screening.mp4").exists():
            frames = temp / "frames"
            frames.mkdir()
            captions = []
            rate = Fraction(*ed["fps"])
            with (
                wave.open(str(private / ("audio-" + base) / "mix.wav")) as original,
                wave.open(str(temp / "mix.wav"), "wb") as mix,
            ):
                mix.setparams(original.getparams())
                for c in layout["clips"]:
                    for f in range(c["start"], c["end"]):
                        source = c["src"] + (0 if c["hold"] else f - c["start"])
                        link(
                            private / ("reel-" + base) / f"{source:05}.png",
                            frames / f"{f:05}.png",
                        )
                    n = sample_at(c["end"], rate) - sample_at(c["start"], rate)
                    if c["hold"]:
                        # Repeat only the ambience bed. No held speech, identifying cue or effect.
                        with wave.open(
                            str(private / ("audio-" + base) / "ambience.wav")
                        ) as amb:
                            amb.setpos(sample_at(c["src"], rate))
                            loop = amb.readframes(max(1, sample_at(1, rate)))
                        mix.writeframesraw((loop * (n * 4 // len(loop) + 1))[: n * 4])
                    else:
                        original.setpos(sample_at(c["src"], rate))
                        mix.writeframesraw(original.readframes(n))
                        for cue in ed["captions"]:
                            lo = max(cue["start"], c["src"])
                            hi = min(cue["end"], c["stop"])
                            if lo < hi:
                                captions.append(
                                    dict(
                                        cue,
                                        start=c["start"] + lo - c["src"],
                                        end=c["start"] + hi - c["src"],
                                    )
                                )
            video(frames, temp / "screening.mp4", rate, temp / "mix.wav")
            (temp / "screening.vtt").write_text(vtt(dict(ed, captions=captions)))
            (temp / "screening.vtt").replace(dest / "screening.vtt")
            (temp / "screening.mp4").replace(dest / "screening.mp4")
    return dest / ("screening.mp4" if export else "revision.json")
