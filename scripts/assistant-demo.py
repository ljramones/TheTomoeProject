"""Prepare and inspect the invented Tomoe assistant demonstration. No network or registration."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import runpy
import secrets
import shlex
import shutil
import subprocess
import sys
import tempfile
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / "target/tomoe.jar"
REPORTS = ROOT / "workfiles/reports"
ROLES = ("author", "director")
DETAILS = {
    "ticket": ("Ferry ticket", "The ferry ticket bears the code {}."),
    "parcel": ("Parcel receipt", "The parcel receipt bears the seal {}."),
}


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def save(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n")


def read(path):
    return json.loads(path.read_text())


def require(ok, message):
    if not ok:
        raise ValueError(message)


def make_detail(base, data, cfg, java, jar, key, edition):
    label, template = DETAILS[key]
    label += " " + edition
    folder = data / key
    folder.mkdir()
    value = secrets.token_hex(6).upper()
    draft, request = folder / "draft.md", folder / "request.json"
    draft.write_text(template.format(value) + "\n")
    save(
        request,
        dict(
            universe=cfg["universe"],
            project="Sources",
            audience="author",
            draft=draft.name,
        ),
    )
    out = folder / "java"
    subprocess.run(
        [
            java,
            "-jar",
            jar,
            "continuity",
            "check",
            data / cfg["archive"],
            "--request",
            request,
            "--out",
            out,
        ],
        cwd=base,
        check=True,
        stdout=subprocess.DEVNULL,
    )
    baseline = out / "review.json"
    cfg["reviews"].append(
        dict(
            label=label,
            snapshot=cfg["sha256"],
            request=str(request.relative_to(data)),
            review=str(baseline.relative_to(data)),
            pins={
                str(p.relative_to(data)): digest(p) for p in (draft, request, baseline)
            },
        )
    )
    return dict(value=value, source=label, paragraph=1)


def prepare(parent=REPORTS):
    os.umask(0o077)
    require(JAR.is_file(), "Build the packaged JAR with mvn -q verify first.")
    with zipfile.ZipFile(JAR) as built:
        require(
            "tomoe/archive/assistant-author.txt" in built.namelist(),
            "Build the CODEX-010A JAR with mvn -q verify first.",
        )
    parent.mkdir(parents=True, exist_ok=True)
    base = Path(tempfile.mkdtemp(dir=parent, prefix="tomoe-assistant-")).resolve()
    data = Path(
        subprocess.check_output(
            [
                sys.executable,
                "-B",
                ROOT / "scripts/mcp-demo.py",
                "--data-only",
                "--parent",
                base / "workfiles/reports",
            ],
            text=True,
        ).strip()
    )
    executable = shutil.which("java")
    require(executable, "Select Java 25 before preparing the demo.")
    java = Path(executable).resolve()
    version = subprocess.run(
        [java, "-version"], capture_output=True, text=True, check=True
    )
    require(
        'version "25' in version.stderr, "Select Java 25 before preparing the demo."
    )
    jar = base / "tomoe.jar"
    shutil.copyfile(JAR, jar)
    author = read(data / "author.json")
    with zipfile.ZipFile(ROOT / "examples/mcp/ferry.zip") as seed:
        require(
            hashlib.sha256(seed.read("snapshot.sqlite")).hexdigest()
            == digest(data / "snapshot.sqlite"),
            "Invented snapshot required.",
        )
    edition = secrets.token_hex(3).upper()
    key = {k: make_detail(base, data, author, java, jar, k, edition) for k in DETAILS}
    save(base / "answer-key.json", key)
    tokenizer = author.pop("tokenizer", None)
    extra = []
    # Reuse Java's artifact pins and conformance checks before copying optional data.
    if (
        tokenizer
        and subprocess.run(
            [
                java,
                "-jar",
                jar,
                "archive",
                "tokens",
                data / "snapshot.sqlite",
                "--tokenizer",
                tokenizer,
                "--input",
                data / "Witness/draft.md",
                "--format",
                "json",
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        ).returncode
        == 0
    ):
        old = Path(tokenizer)
        settings = read(old)
        for field, name in (("jar", "burr.jar"), ("definition", "vocabulary.bin")):
            source = old.parent / settings[field]
            shutil.copyfile(source, data / name)
            settings[field] = name
            extra.append(data / name)
        save(data / "tokenizer.json", settings)
        extra.append(data / "tokenizer.json")
        author["tokenizer"] = "tokenizer.json"
    save(data / "author.json", author)
    (base / "runtime-tmp").mkdir()
    # A static one-paragraph handoff has no adjacent source or callable archive.
    packet = data / "Witness/single/F.md"
    manifest = read(data / "Witness/single/manifest.json")
    require(
        len(manifest["draft"]) == 1
        and not manifest["references"]
        and not manifest["packets"]["F"]["ids"],
        "Expected the single-draft-only packet.",
    )
    shutil.copyfile(packet, base / "one-scene-packet.md")
    for role in ROLES:
        profile = data / (role + ".json")
        cfg = read(profile)
        paths = {jar, java, profile, data / "snapshot.sqlite"}
        if role == "author":
            paths.update(extra)
            for review in cfg["reviews"]:
                paths.update(data / name for name in review["pins"])
        seal = base / (role + "-binding.json")
        save(
            seal,
            dict(
                role=role,
                java=str(java),
                jar=str(jar),
                profile=str(profile),
                pins={str(p): digest(p) for p in sorted(paths)},
            ),
        )
        # The launch arguments pin this specific synthetic registration outside the editable JSON.
        argv = launch_arguments(seal)
        local = base / ("codex-" + role + "-demo")
        local.mkdir()
        identity = "tomoe_" + role + "_demo"
        (local / "config.toml").write_text(
            "[analytics]\nenabled = false\n[mcp_servers."
            + identity
            + "]\ncommand = "
            + json.dumps(argv[0])
            + "\nargs = "
            + json.dumps(argv[1:])
            + "\n"
        )
        save(base / (role + "-stdio.json"), dict(command=argv[0], args=argv[1:]))
        (base / (role + "-upstream.txt")).write_text(shlex.join(argv) + "\n")
    return base


def launch_arguments(seal):
    return [
        "/usr/bin/env",
        "-i",
        str(Path(sys.executable).resolve()),
        "-I",
        "-B",
        str(Path(__file__).resolve()),
        "serve",
        str(seal),
        digest(seal),
    ]


def checked_arguments(base, role):
    seal = base.resolve() / (role + "-binding.json")
    argv = launch_arguments(seal)
    spec = dict(command=argv[0], args=argv[1:])
    conf = (base / ("codex-" + role + "-demo/config.toml")).read_text()
    require(
        read(seal)["role"] == role
        and read(base / (role + "-stdio.json")) == spec
        and (base / (role + "-upstream.txt")).read_text().strip() == shlex.join(argv)
        and tomllib.loads(conf)
        == {
            "analytics": {"enabled": False},
            "mcp_servers": {"tomoe_" + role + "_demo": spec},
        },
        "Changed demo registration.",
    )
    return argv


def serve(seal, expected):
    # This entry point receives only fixed operator arguments. The client supplies MCP messages on stdin.
    require(digest(seal) == expected, "Changed launch binding.")
    cfg = read(seal)
    for name, pin in cfg["pins"].items():
        p = Path(name)
        require(
            p.resolve() == p and p.is_file() and digest(p) == pin,
            "Changed prepared input.",
        )
    profile = Path(cfg["profile"])
    policy = read(profile)
    require(
        cfg["role"] in ROLES
        and seal.name == cfg["role"] + "-binding.json"
        and profile.parent.parent == seal.parent / "workfiles/reports"
        and profile.name == cfg["role"] + ".json"
        and policy["audience"] == cfg["role"]
        and Path(cfg["jar"]) == seal.parent / "tomoe.jar"
        and policy["archive"] == "snapshot.sqlite",
        "Mismatched demo profile.",
    )
    with zipfile.ZipFile(ROOT / "examples/mcp/ferry.zip") as seed:
        original = json.loads(seed.read(cfg["role"] + ".json"))
    require(
        policy["sha256"]
        == original["sha256"]
        == digest(profile.parent / "snapshot.sqlite")
        and all(
            policy[k] == v
            for k, v in original.items()
            if k not in ("reviews", "tokenizer")
        ),
        "Only the prepared invented ferry is supported.",
    )
    os.chdir(profile.parent)
    java = cfg["java"]
    os.execve(
        java,
        [
            java,
            "-Djava.io.tmpdir=" + str(seal.parent / "runtime-tmp"),
            "-jar",
            cfg["jar"],
            "mcp",
            "serve",
            "--config",
            str(profile),
        ],
        {},
    )


def verify_answer(base, which):
    truth = read(base / "answer-key.json")[which]
    value = input("Returned code or seal: ").strip()
    source = input("Cited source label (including edition): ").strip()
    para = input("Cited paragraph number: ").strip()
    require(
        value == truth["value"]
        and source == truth["source"]
        and para == str(truth["paragraph"]),
        "Value or source citation does not match this edition.",
    )
    print(
        "Value and source citation match this edition. Inspect the tool call for live provenance."
    )


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest="action", required=True)
    sub.add_parser("prepare")
    for name in ("check", "codex", "verify", "upstream"):
        sp = sub.add_parser(name)
        sp.add_argument("workspace", type=Path)
        if name == "verify":
            sp.add_argument("detail", choices=DETAILS)
        if name == "upstream":
            sp.add_argument("role", choices=ROLES)
    sp = sub.add_parser("serve")
    sp.add_argument("binding", type=Path)
    sp.add_argument("pin")
    a = p.parse_args()
    try:
        if a.action == "prepare":
            print(prepare())
        elif a.action == "serve":
            serve(a.binding, a.pin)
        elif a.action == "verify":
            verify_answer(a.workspace, a.detail)
        elif a.action == "upstream":
            print(shlex.join(checked_arguments(a.workspace, a.role)))
        else:
            runpy.run_path(str(ROOT / "scripts/assistant-check.py"))["check"](
                a.workspace.resolve(), a.action == "codex"
            )
    except (ValueError, OSError, KeyError, subprocess.SubprocessError) as e:
        if a.action == "serve":
            sys.exit("Tomoe refused the prepared launch.")
        sys.exit(str(e))
