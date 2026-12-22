"""Local executable double. Only fixture data and relative spool files are used."""

import json
import sys
import hashlib
from pathlib import Path


def reply(**fields):
    print(json.dumps(dict(simulation=True, **fields)))


def main(args):
    config = json.loads(Path("simulation.json").read_text())
    if not config.get("simulation") or args[-1:] != ["--json"]:
        return 2
    args = args[:-1]
    if args == ["account", "status"]:
        reply(credits_exact=config["balance"])
        return 0
    if args == ["model", "get", "kling3_0"]:
        reply(
            id="kling3_0",
            schema_revision="public-cli-fixture-1",
            modes=["std", "pro", "4k"],
        )
        return 0
    if args[:2] == ["generate", "get"]:
        f = Path("jobs") / (args[2] + ".json")
        if not f.is_file():
            return 2
        rec = json.loads(f.read_text())
        rec["polls"] += 1
        f.write_text(json.dumps(rec))
        reply(
            job_id=args[2],
            status="completed" if rec["polls"] >= 2 else "in_progress",
            result_file=rec["file"],
            sha256=rec["sha256"],
        )
        return 0
    if (
        args[:2] not in (["generate", "cost"], ["generate", "create"])
        or args[2] != "kling3_0"
    ):
        return 2
    flags = dict(zip(args[3::2], args[4::2], strict=True))
    if set(flags) - {
        "--prompt",
        "--start-image",
        "--end-image",
        "--duration",
        "--mode",
        "--sound",
        "--aspect_ratio",
    }:
        return 2
    if not Path(flags["--start-image"]).is_file() or flags["--sound"] != "off":
        return 2
    input_hash = hashlib.sha256(json.dumps(args[2:]).encode()).hexdigest()
    if args[1] == "cost":
        Path("cost-proof.json").write_text(json.dumps({"input": input_hash}))
        reply(credits_exact=config["price"])
        return 0
    jobs = Path("jobs")
    jobs.mkdir(exist_ok=True)
    job = "sim-job-" + str(len(list(jobs.glob("*.json"))) + 1)
    leaf = config["next"] + ".mp4"
    source = Path("delivery") / leaf
    rec = dict(
        input=input_hash,
        file=leaf,
        sha256=hashlib.sha256(source.read_bytes()).hexdigest(),
        polls=0,
    )
    (jobs / (job + ".json")).write_text(json.dumps(rec))
    if config.get("lostAck"):
        return 3
    reply(job_id=job, status="queued")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
