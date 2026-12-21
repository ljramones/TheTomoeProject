"""Run a prose-only editorial reading and its revision in a fresh private directory."""
import json
import os
from pathlib import Path
import subprocess
import tempfile

os.umask(0o077)
root = Path("workfiles/reports")
root.mkdir(parents=True, exist_ok=True)
out = Path(tempfile.mkdtemp(dir=root, prefix="continuity-demo-")).resolve()
db = out / "archive.sqlite"
jar = Path(os.environ.get("TOMOE_JAR", "target/tomoe.jar")).resolve()


def cli(*args):
    subprocess.run(["java", "-jar", str(jar), *map(str, args)],
                   check=True, stdout=subprocess.DEVNULL)


cli("archive", "init", db, "--universe", "Harbour exercise")
cli("archive", "add", db, "Harbour", Path(__file__).resolve().parents[1] / "examples/archive/FerryA.scriv")
draft = out / "scene.md"
first = ("The sealed tin contained three brass tokens. Mira took four brass tokens from the tin.\n\n"
         "Before dusk, Corin lent the blue scarf to Éva. At midnight, Corin wore the blue scarf.")
draft.write_text(first)
request = out / "check.json"
cli("continuity", "start", db, "--project", "Harbour", "--draft", draft, "--out", request)
cli("continuity", "check", db, "--request", request, "--out", out / "reading")
assert [r["priority"] for r in json.loads((out/"reading/review.json").read_text())["findings"]] == [
    "Contradiction", "Check this"]
qualified = json.loads(request.read_text())
qualified["persistPossession"] = True
(out / "qualified.json").write_text(json.dumps(qualified))
cli("continuity", "check", db, "--request", out / "qualified.json", "--out", out / "qualified")
initial_cards = json.loads((out / "reading/review.json").read_text())["findings"]
qualified_cards = json.loads((out / "qualified/review.json").read_text())["findings"]
assert qualified_cards[0] == initial_cards[0]
assert qualified_cards[1]["key"] == initial_cards[1]["key"]
assert qualified_cards[1]["version"] != initial_cards[1]["version"]
draft.write_text(first.replace("Mira took", "Mira added two brass tokens to the tin. Mira took")
                 .replace("At midnight", "Then Éva returned the blue scarf to Corin. At midnight"))
cli("continuity", "check", db, "--request", request, "--out", out / "revised")
assert not json.loads((out / "revised/review.json").read_text())["findings"]
print(out)
