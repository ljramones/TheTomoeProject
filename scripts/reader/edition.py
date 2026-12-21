"""Offline preview, exact scope binding and local verification."""

import hashlib
import json
import os
from pathlib import Path
import secrets

import subprocess
import sys
import tempfile

from selection import (
    archive,
    filehash,
    include_confirmed_punctuation,
    locate,
    need,
    preview,
)

from reference import alignment, read_reference

CODE = Path(__file__).resolve().parents[2]
TOOLS = ["status", "search", "passage"]
FIELDS = [
    "edition label",
    "local paragraph",
    "part",
    "opaque reference",
    "selected wording",
]


def encoded(obj):
    return json.dumps(
        obj, ensure_ascii=False, separators=(",", ":"), sort_keys=True
    ).encode()


def digest(obj):
    return hashlib.sha256(encoded(obj)).hexdigest()


def load(path):
    return json.loads(path.read_bytes())


def save(path, obj):
    fd, tmp = tempfile.mkstemp(dir=path.parent)
    with os.fdopen(fd, "wb") as f:
        f.write(encoded(obj))
    os.replace(tmp, path)


def pins(paths):
    return {str(p.resolve()): filehash(p) for p in paths}


def check_pins(values):
    need(
        all(not Path(p).is_symlink() and filehash(p) == v for p, v in values.items()),
        "A pinned file changed",
    )


def binaries():
    java = (
        Path(
            subprocess.check_output(
                ["/usr/libexec/java_home", "-v", "25"], text=True
            ).strip()
        )
        / "bin/java"
    )
    return java.resolve(), CODE / "target/tomoe.jar"


def environment():
    return {"PATH": "/usr/bin:/bin", "LANG": "en_US.UTF-8"}


def tools_and_pins(root):
    java, jar = binaries()
    files = [
        java,
        jar,
        Path("/usr/bin/env"),
        Path(sys.executable).resolve(),
        CODE / "scripts/chapter-reader.py",
        *(
            CODE / "scripts/reader" / f
            for f in (
                "edition.py",
                "reference.py",
                "selection.py",
                "route.py",
                "credential.m",
            )
        ),
    ]
    tokenizer = root.parent / "tokenizers/llama31.json"
    tools = TOOLS.copy()
    if tokenizer.is_file():
        probe = subprocess.run(
            [java, "-jar", jar, "reader", "tokenizer", tokenizer],
            env=environment(),
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        if probe.returncode == 0:
            tools.append("context")
            settings = load(tokenizer)
            files.extend(
                [
                    tokenizer,
                    *(tokenizer.parent / settings[k] for k in ("jar", "definition")),
                ]
            )
    return tools, pins(files), str(tokenizer) if "context" in tools else None


def invented():
    edition = secrets.token_hex(6).upper()
    paragraphs = [
        [
            "An invented opening beside the copper clock.",
            "The copper clock rang " + secrets.token_hex(4) + " times.",
        ],
        [
            "At dawn the copper clock displayed " + secrets.token_hex(4) + ".",
            "An invented ending beside the quay.",
        ],
    ]
    return {"edition": edition, "chapters": paragraphs}


def prepare(root, originals):
    directory = root / "real"
    directory.mkdir(exist_ok=True)
    need(not (directory / "lease.json").exists(), "Stop the running edition first")
    manifest_path = root / "input.json"
    manifest_bytes = manifest_path.read_bytes()
    manifest = json.loads(manifest_bytes)
    restore = root / "restore.sqlite"
    chapters = manifest["chapters"]
    inputs = {
        str(restore.resolve()): manifest["snapshot"],
        str(manifest_path.resolve()): hashlib.sha256(manifest_bytes).hexdigest(),
    }
    refs = []
    if originals:
        need(
            len(originals) == len(chapters) == 2, "Supply two original uploads in order"
        )
        for filename, chapter in zip(originals, chapters):
            path = Path(filename).absolute()
            need(not path.is_symlink(), "Use the original file directly")
            ref = read_reference(path, chapter)
            refs.append(ref)
            inputs[str(path)] = ref["pin"]
        search_specs = [ref["spec"] for ref in refs]
    else:
        search_specs = chapters
    projects = archive(restore, manifest["snapshot"], manifest["universe"])
    result = locate(projects, search_specs)
    for ref, sel in zip(refs, result["selections"]):
        include_confirmed_punctuation(projects[sel["project"]], sel, ref["visible"])
        evidence = alignment(ref, sel["parts"])
        sel["comparison"] = evidence
        if (
            evidence["withheld"]
            or not evidence["decoded"]["equal"]
            or not evidence["paragraphAlignment"]
            or any(
                c["kind"] not in {"whitespace", "Unicode composition"}
                for c in evidence["characterChanges"]
            )
        ):
            result["status"] = "selection required"
    check_pins(inputs)
    tools, files, tokenizer = tools_and_pins(root)
    edition = secrets.token_hex(6).upper()
    preview(root, result, chapters, edition, "context" in tools)
    proposal = dict(
        edition=edition,
        result=result,
        tools=tools,
        fields=FIELDS,
        pins=files,
        tokenizer=tokenizer,
        inputs=inputs,
    )
    bind_preview(root, proposal)
    for filename in ("selection.json", "approval.json"):
        (directory / filename).unlink(missing_ok=True)
    print("Preview ready. Exact matches:", result["counts"], "·", result["status"])
    if result["selections"]:
        print(
            "Archive paragraph counts:",
            *[len(s["parts"]) for s in result["selections"]],
            "· Excluded gap comparison words:",
            result["gapTokens"],
            "· Intervening paragraphs:",
            result["interveningParagraphs"],
        )


def bind_preview(root, prop):
    # The private offline page identifies the scope it was rendered for. The
    # receipt will bind both the rendered page and the underlying provenance.
    page = root / "preview.html"
    with page.open("a") as f:
        f.write("\n<!-- reviewed scope " + digest(prop) + " -->\n")
    save(root / "proposal.json", dict(prop, preview=filehash(page)))


def proposal(root):
    prop = load(root / "proposal.json")
    page = root / "preview.html"
    expected = digest({k: v for k, v in prop.items() if k != "preview"})
    need(
        filehash(page) == prop["preview"]
        and page.read_text().endswith("<!-- reviewed scope " + expected + " -->\n"),
        "Preview and proposed scope differ. Prepare a fresh preview",
    )
    check_pins(prop["inputs"])
    check_pins(prop["pins"])
    need(len(prop["result"]["selections"]) == 2, "No unique bounded pair to select")
    return prop


def release(prop):
    return dict(
        edition=prop["edition"],
        chapters=[
            [p["text"] for p in s["parts"]] for s in prop["result"]["selections"]
        ],
    )


def confirm(message, phrase):
    need(sys.stdin.isatty(), "This action requires the operator at a local terminal")
    need(
        input(message + "\nType " + phrase + " to continue: ") == phrase,
        "Confirmation cancelled",
    )


def decision(root, action):
    prop = proposal(root)
    folder = root / "real"
    need(
        not any((root / m / "lease.json").exists() for m in ("real", "synthetic")),
        "Stop the reader before changing approval",
    )
    edition = prop["edition"]
    stamp = dict(edition=edition, proposal=digest(prop))
    if action == "select":
        confirm(
            "Select both archive ranges exactly as shown, including the disputed wording and outer boundaries.",
            "select " + edition,
        )
        save(folder / "selection.json", stamp)
        return
    if prop["result"]["status"] != "verified":
        need(
            (folder / "selection.json").exists()
            and load(folder / "selection.json") == stamp,
            "Select the disputed archive wording first",
        )
    confirm(
        "Approve only the two previewed ranges in order for "
        + ", ".join(prop["tools"])
        + ". The host could retain both chapters.",
        "approve " + edition,
    )
    data = release(prop)
    save(folder / "edition.json", data)
    route = root / "route/installed.json"
    save(
        folder / "approval.json",
        dict(
            **stamp,
            export=digest(data),
            route=filehash(route) if route.exists() else None,
        ),
    )
    print("Approved locally. Hosted access requires a separate start.")


def checked_real(root):
    prop = proposal(root)
    folder = root / "real"
    receipt = load(folder / "approval.json")
    need(
        receipt
        == dict(
            edition=prop["edition"],
            proposal=digest(prop),
            export=digest(release(prop)),
            route=filehash(root / "route/installed.json"),
        )
        and filehash(folder / "edition.json") == receipt["export"],
        "Approval or released edition differs",
    )
    return prop


def verify_lines(data, synthetic=False):
    for i in range(2):
        print("Verify the " + ("closing" if i == 0 else "opening") + " citation.")
        label = input("Source label: ").strip()
        p = input("Local paragraph number: ").strip()
        line = input("Paste the exact short line or excerpt: ")
        texts = data["chapters"][i]
        number = len(texts) if i == 0 else 1
        need(
            line.strip()
            and label == data["edition"] + "-" + str(i + 1)
            and p == str(number)
            and line in texts[number - 1],
            "Citation did not verify",
        )
        if synthetic:
            need(
                line == texts[number - 1],
                "Use the complete invented boundary sentence, including its random value",
            )
    print("Both chapter-transition citations verified locally.")
