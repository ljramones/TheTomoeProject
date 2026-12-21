#!/usr/bin/env python3
"""Build only the invented lore fixtures, including the manually restricted records."""

import json
import os
import subprocess
import tempfile
from pathlib import Path
import xml.etree.ElementTree as ET
import sqlite3

os.umask(0o077)
root = Path("workfiles/reports")
root.mkdir(parents=True, exist_ok=True)
out = Path(tempfile.mkdtemp(prefix="lore-invented-", dir=root)).resolve()
cases = json.loads(Path("examples/lore/cases.json").read_bytes())
pkg = out / "Demo.scriv"
project = ET.Element("ScrivenerProject")
binder = ET.SubElement(project, "Binder")
for i, c in enumerate(cases, 1):
    key = f"C{i:02}"
    node = ET.SubElement(binder, "BinderItem", ID=key, Type="Text")
    ET.SubElement(node, "Title").text = key
    folder = pkg / "Files" / "Data" / key
    folder.mkdir(parents=True)
    (folder / "content.txt").write_text(c["text"])
ET.ElementTree(project).write(pkg / "Demo.scrivx", encoding="utf-8")
db = out / "archive.sqlite"


def cli(cmd, *args):
    subprocess.run(
        ["java", "-jar", "target/tomoe.jar", "archive", cmd, db, *args],
        check=True,
        capture_output=True,
    )


cli("init", "--universe", "invented")
cli("add", "D", pkg)
with sqlite3.connect(db) as conn:
    for num, c in enumerate(cases, 1):
        if c["secret"]:
            cli(
                "label",
                conn.execute(
                    "select occurrence from current_file where title=?", (f"C{num:02}",)
                ).fetchone()[0],
                "--add",
                "authorial-knowledge",
            )
    refs = [
        conn.execute(
            "select revision from current_file where title=?", (f"C{i:02}",)
        ).fetchone()[0]
        + ":p1"
        for i in (1, 3, 4)
    ]
    (out / "demo-rubric.json").write_text(
        json.dumps(dict(query="Oren", anchors=refs, completeEvidenceKey=True))
    )
print(out)
