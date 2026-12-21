"""Create a portable, invented MCP workspace. Does not start or register any service."""

import argparse
import json
import os
from pathlib import Path
import tempfile
import zipfile

root = Path(__file__).resolve().parents[1]
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--parent", type=Path, default=root / "workfiles/reports")
p.add_argument(
    "--data-only",
    action="store_true",
    help="Extract the workspace without client registrations.",
)
args = p.parse_args()
os.umask(0o077)
args.parent.mkdir(parents=True, exist_ok=True)
out = Path(tempfile.mkdtemp(dir=args.parent, prefix="mcp-ferry-")).resolve()
with zipfile.ZipFile(root / "examples/mcp/ferry.zip") as z:
    for name in z.namelist():
        dest = out / name
        if not dest.resolve().is_relative_to(out) or dest.exists():
            raise ValueError("Invalid fixture member")
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(z.read(name))
tok = root / "workfiles/tokenizers/llama31.json"
if tok.exists():
    path = out / "author.json"
    cfg = json.loads(path.read_text())
    cfg["tokenizer"] = str(tok)
    path.write_text(json.dumps(cfg, indent=2) + "\n")
for audience in () if args.data_only else ("author", "director"):
    directory = out / ("codex-" + audience)
    directory.mkdir()
    argv = [
        "-jar",
        str(root / "target/tomoe.jar"),
        "mcp",
        "serve",
        "--config",
        str(out / (audience + ".json")),
    ]
    (directory / "config.toml").write_text(
        '[mcp_servers.tomoe_ferry]\ncommand = "java"\nargs = ' + json.dumps(argv) + "\n"
    )
print(out)
