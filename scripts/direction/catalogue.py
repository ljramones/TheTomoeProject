"""Bounded local import of the reference-only style catalogue."""

import json
from pathlib import Path, PurePosixPath
import re
import shutil
import stat
import tempfile
import zipfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def load_members(source):
    limit = 8 * 1024 * 1024
    members = {}

    def accept(name, size, reader):
        p = PurePosixPath(name)
        require(
            name in {"styles.json", "source-notes.txt"}
            or re.fullmatch(r"refs/[\w .-]+\.webp", name, re.ASCII),
            "Unexpected catalogue member",
        )
        require(
            not p.is_absolute()
            and ".." not in p.parts
            and name not in members
            and 0 < size <= limit,
            "Invalid catalogue member",
        )
        require(len(members) < 4, "Too many catalogue members")
        data = reader()
        require(len(data) == size, "Incomplete catalogue member")
        members[name] = data

    require(not source.is_symlink(), "Supply a regular catalogue ZIP or directory")
    if source.is_dir():
        for f in source.rglob("*"):
            require(not f.is_symlink(), "Catalogue contains a link")
            if f.is_dir():
                require(
                    f.relative_to(source).as_posix() == "refs",
                    "Unexpected catalogue directory",
                )
            else:
                require(f.is_file(), "Expected regular catalogue file")
                accept(f.relative_to(source).as_posix(), f.stat().st_size, f.read_bytes)
    else:
        with zipfile.ZipFile(source) as z:
            for info in z.infolist():
                if info.is_dir() and info.filename == "refs/":
                    continue
                require(
                    stat.S_IFMT(info.external_attr >> 16) in (0, stat.S_IFREG)
                    and not info.flag_bits & 1,
                    "Linked or encrypted catalogue member",
                )
                accept(info.filename, info.file_size, lambda i=info: z.read(i))
    require(
        len(members) == 4 and {"styles.json", "source-notes.txt"} <= members.keys(),
        "Incomplete style catalogue",
    )
    return members


def webp(data):
    require(
        data[:4] == b"RIFF"
        and data[8:12] == b"WEBP"
        and int.from_bytes(data[4:8], "little") + 8 == len(data),
        "Invalid WEBP container",
    )
    position = 12
    image_chunks = 0
    while position < len(data):
        require(position + 8 <= len(data), "Truncated WEBP chunk header")
        size = int.from_bytes(data[position + 4 : position + 8], "little")
        kind = data[position : position + 4]
        require(kind not in (b"ANIM", b"ANMF"), "Use still reference screenshots")
        if kind in (b"VP8 ", b"VP8L"):
            image_chunks += 1
            require(size >= (10 if kind == b"VP8 " else 5), "Truncated WEBP pixels")
        position += 8 + size + (size % 2)
    require(position == len(data) and image_chunks == 1, "Incomplete WEBP image")
    tag = data[12:16]
    if tag == b"VP8X":
        w, h = (1 + int.from_bytes(data[i : i + 3], "little") for i in (24, 27))
    elif tag == b"VP8 ":
        require(data[23:26] == b"\x9d\x01\x2a", "Invalid WEBP frame")
        w, h = (int.from_bytes(data[i : i + 2], "little") & 16383 for i in (26, 28))
    elif tag == b"VP8L":
        require(data[20] == 47, "Invalid lossless WEBP frame")
        bits = int.from_bytes(data[21:25], "little")
        w, h = (bits & 16383) + 1, ((bits >> 14) & 16383) + 1
    else:
        raise ValueError("Unsupported WEBP format")
    require(
        0 < w <= 8192 and 0 < h <= 8192 and w * h <= 24_000_000,
        "Oversize reference image",
    )


def import_catalogue(source, root):
    members = load_members(Path(source))
    data = json.loads(members["styles.json"])
    require(
        data["schema"] == "tomoe.style-input.v1"
        and data["release"] == "private-reference-only"
        and data["approvedForProvider"] is False,
        "Private reference flags required",
    )
    rows = data["styles"]
    require(
        [r["id"] for r in rows] == [f"S{i:02}" for i in range(1, 34)],
        "Expected 33 numbered reference cards",
    )
    images = set(members) - {"styles.json", "source-notes.txt"}
    require(
        {r.get("reference") for r in rows if r.get("reference")} == images,
        "Reference bindings differ",
    )
    members["source-notes.txt"].decode("utf-8")
    for r in rows:
        require(
            all(
                isinstance(r[k], str) and len(r[k]) <= 16000
                for k in (
                    "name",
                    "sourcePrompt",
                    "sourceGuidance",
                    "proposedRole",
                    "directionNote",
                )
            )
            and isinstance(r["suggestedTags"], list)
            and all(isinstance(t, str) for t in r["suggestedTags"]),
            "Invalid reference card",
        )
    for name in images:
        webp(members[name])
    # Immutable import. A repeat can reopen identical sources without replacing them.
    dest = root / "private-catalogue"
    if dest.exists():
        require(
            all((dest / k).read_bytes() == v for k, v in members.items()),
            "This workspace already has a different catalogue",
        )
    else:
        stage = Path(tempfile.mkdtemp(dir=root))
        try:
            for name, b in members.items():
                p = stage / name
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_bytes(b)
                p.chmod(0o600)
            stage.rename(dest)
        finally:
            if stage.exists():
                shutil.rmtree(stage)
    return data
