#!/usr/bin/env python3
"""Prepare or run the separate, invented-only Book Two diagnostic route on macOS."""
import argparse
import fcntl
import os
import re
from pathlib import Path
import subprocess
import sys

scripts = Path(__file__).resolve().parent
sys.path.insert(0, str(scripts / "reader"))
import edition
import route
from selection import ReaderError, need


# Validate again at the display boundary, including files added after collection.
field_type = r"(?:absent|null|object|array|number|string|boolean)"
markers = r"CHILD_START|STREAM_ENDED|TRACE_LIMIT|INPUT_LIMIT_EXCEEDED|INVALID_JSON_FRAME|TOOL_(?:COMPLETED|UNAVAILABLE)|OUTPUT_LIMIT_EXCEEDED"
methods = r"initialize|notifications/(?:initialized|cancelled)|tools/(?:list|call)|server/discover|ping|other"
tools = r"tomoe_(?:status|search|passage|context)|other"
reasons = (r"ACCEPTED|DISPATCHED|REJECTED|VALIDATION_REJECTED|(?:RECEIVE|OFFER)_LINE_[0-9]{1,5}|"
           r"INITIALIZE_ACCEPTED|COMPATIBLE_REINITIALIZE|INITIALIZED_NOTIFICATION_MISSING|REQUEST_BEFORE_READY|"
           r"INITIALIZE_AWAITING_NOTIFICATION|INITIALIZE_IN_FLIGHT|INVALID_INITIALIZE_PARAMS|"
           r"INCOMPATIBLE_INITIALIZE|READER_SCOPE_CHECK_FAILED")
safe_line = re.compile(
    rf"[0-9]{{1,10}} [0-9]{{1,16}} [0-9]{{1,5}} (?:(?:{markers})|"
    rf"(?:{methods}) (?:{tools}) [012]->[012] (?:0|-32[0-9]{{3}}) (?:{reasons})(?: busy)?"
    rf"(?: changed-(?:protocolVersion|clientInfo|capabilities|_meta|extension)| invalid-offer){{0,4}}"
    rf" id={field_type}/[0-9]{{1,5}} meta={field_type} version=(?:2025-11-25|2026-07-28|other))",
    re.ASCII,
)


def prepare(original, trial):
    old, installed = route.binding(original)
    if trial.exists():
        route.binding(trial)
        print("Existing diagnostic binding verified.")
        return
    java, jar = edition.binaries()
    tools, static, _ = edition.tools_and_pins(trial)
    need("context" in tools, "The four-tool trial requires the pinned tokenizer")
    cfg = old["constants"].copy()
    need(str(java) in old["pins"] and cfg["CLIENT"] in old["pins"], "Reader runtime mismatch")
    trial.mkdir(mode=0o700)
    folder = trial / "route"
    profiles = folder / "profiles"
    scratch = folder / "scratch"
    synthetic = trial / "synthetic"
    trace = trial / "trace"
    for path in (folder, profiles, scratch, synthetic, trace):
        path.mkdir(mode=0o700)
    edition.save(synthetic / "edition.json", edition.invented())
    command = ["/usr/bin/env", "-i", "PATH=/usr/bin:/bin", str(java),
               "-Dtomoe.reader.syntheticTrace=" + str(trace), "-jar", str(jar),
               "reader", "serve", "--lease", str(synthetic / "lease.json")]
    profile = profiles / "reader-synthetic.yaml"
    profile.write_text(route.profile(cfg["ACCOUNT"], old["organization"], command))
    cfg.update(PROFILES=str(profiles), SCRATCH=str(scratch), HEALTH=str(folder / "health.url"),
               PID=str(folder / "client.pid"), SYNTHETIC_ONLY="1")
    inputs = {**old["pins"], **installed, **static, **edition.pins([profile, Path(__file__)])}
    edition.save(folder / "binding.json", dict(constants=cfg, pins=inputs,
                 organization=old["organization"], workspace=old["workspace"]))
    route.build_helper(folder)
    subprocess.run(["/usr/bin/codesign", "--verify", folder / "credential"], check=True)
    edition.save(folder / "installed.json", edition.pins([
        folder / "credential", folder / "binding.json", synthetic / "edition.json"]))
    route.binding(trial)
    print("Prepared the separate synthetic diagnostic binding.")


def start(original, trial):
    route.binding(original)
    route.binding(trial)
    # Share the original launch exclusion for the entire foreground lifetime.
    with (original / "route/active.lock").open("r") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise ReaderError("Stop the foreground reader with Control-C first.") from None
        need(not any((original / mode / "lease.json").exists() for mode in ("synthetic", "real")),
             "Original reader still has a lease")
        route.start(trial, "synthetic")


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("prepare", "start", "ready", "verify", "trace"))
    args = parser.parse_args()
    common = subprocess.check_output(["git", "-C", scripts, "rev-parse", "--path-format=absolute",
                                      "--git-common-dir"], text=True).strip()
    work = Path(common).parent / "workfiles"
    original = work / "reader-010d"
    trial = work / "reader-010db-trial"
    if args.action == "prepare":
        prepare(original, trial)
    elif args.action == "start":
        start(original, trial)
    elif args.action == "ready":
        route.ready(trial)
    elif args.action == "verify":
        route.ready(trial)
        need((trial / "synthetic/lease.json").is_file(), "Diagnostic reader is offline")
        edition.verify_lines(edition.load(trial / "synthetic/edition.json"), synthetic=True)
    else:
        # The Java writer emits only bounded fixed categories, numeric source lines and phases.
        logs = sorted((trial / "trace").glob("child-*.log"), key=lambda p: p.stat().st_mtime_ns)
        if not logs:
            print("No diagnostic reader generation recorded.")
        for path in logs[-4:]:
            if path.is_file() and not path.is_symlink():
                for line in path.read_text().splitlines()[-100:]:
                    if safe_line.fullmatch(line):
                        print(line)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, subprocess.SubprocessError, EOFError) as exc:
        sys.exit(str(exc) if isinstance(exc, ReaderError) else "Diagnostic reader unavailable. Check local pins and launch state.")
    except KeyboardInterrupt:
        print("Stopped.")
