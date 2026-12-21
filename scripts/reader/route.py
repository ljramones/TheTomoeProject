"""Manual dedicated route binding and foreground supervision. No hosted setup during preparation."""

from contextlib import contextmanager
import fcntl
import json
import os
from pathlib import Path
import re
import secrets
import shlex
import shutil
import signal
import subprocess

import time

from edition import (
    CODE,
    binaries,
    checked_real,
    check_pins,
    confirm,
    environment,
    filehash,
    invented,
    load,
    need,
    pins,
    save,
    tools_and_pins,
    verify_lines,
)

PERSONAL = (
    "Check the personal Gmail owner in Platform and the personal Gmail login in ChatGPT. "
    "Compare the account, organization, workspace, plugin and tunnel identifiers in both settings. "
    "Confirm exclusive personal access, a NEW dedicated tunnel and restricted runtime key, "
    "and no company, shared or other workspace association. Stop if you cannot establish all of these."
)


def profile(tunnel, organization, command):
    return f"""config_version: 1
control_plane:
  base_url: "https://api.openai.com"
  organization_id: {json.dumps(organization)}
  tunnel_id: {json.dumps(tunnel)}
  api_key: "env:CONTROL_PLANE_API_KEY"
health:
  listen_addr: "127.0.0.1:0"
admin_ui:
  enabled: false
  open_browser: false
log:
  level: info
  format: json
mcp:
  commands:
    - channel: main
      command: {json.dumps(shlex.join(command))}
"""


def native_header(config):
    def literal(value):
        return json.dumps(str(value), ensure_ascii=False)

    paths = ", ".join(
        "@" + literal(p) + ": @" + literal(v) for p, v in config["pins"].items()
    )
    defines = ["#define READER_PINS @{" + paths + "}"]
    for k, v in config["constants"].items():
        defines.append("#define READER_" + k + " " + literal(v))
    return "\n".join(defines) + "\n"


def build_helper(route):
    header = route / "ReaderPins.h"
    cfg = load(route / "binding.json")
    header.write_text(native_header(cfg))
    subprocess.run(
        [
            "/usr/bin/clang",
            "-fobjc-arc",
            "-Wno-deprecated-declarations",
            "-framework",
            "Foundation",
            "-framework",
            "Security",
            "-I",
            str(route),
            str(CODE / "scripts/reader/credential.m"),
            "-o",
            str(route / "credential"),
        ],
        check=True,
    )
    subprocess.run(
        ["/usr/bin/codesign", "--force", "--sign", "-", route / "credential"],
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


def bind(root):
    route = root / "route"
    need(not route.exists(), "Route already bound. Use setup for its dedicated item")
    confirm(PERSONAL, "personal only")
    tunnel = input("New personal reader tunnel ID: ").strip()
    need(re.fullmatch(r"tunnel_[a-z0-9]{16,80}", tunnel), "Invalid tunnel identifier")
    organization = input("Verified personal Platform organization ID: ").strip()
    workspace = input(
        "Verified exclusive personal ChatGPT workspace identifier: "
    ).strip()
    need(
        re.fullmatch(r"org-[A-Za-z0-9_-]{2,120}", organization),
        "Invalid organization identifier",
    )
    need(
        re.fullmatch(r"[A-Za-z0-9_-]{4,128}", workspace)
        and workspace.casefold() != "personal",
        "Use the workspace identifier from its settings",
    )
    # Consult only the original demo's profile, never its credential.
    ferry = root.parent / "live-ferry-010b/profiles"
    for p in ferry.glob("tomoe-ferry-*.yaml"):
        need(tunnel not in p.read_text(), "The original ferry tunnel is reserved")
    java, jar = binaries()
    client = Path(
        shutil.which("tunnel-client") or "/opt/homebrew/bin/tunnel-client"
    ).resolve(strict=True)
    _, static, _ = tools_and_pins(root)
    route.mkdir(mode=0o700)
    profiles = route / "profiles"
    profiles.mkdir()
    scratch = route / "scratch"
    scratch.mkdir()
    synthetic = root / "synthetic"
    synthetic.mkdir(exist_ok=True)
    save(synthetic / "edition.json", invented())
    for mode in ("synthetic", "real"):
        # Scrub the tunnel credential before Java starts.
        cmd = [
            "/usr/bin/env",
            "-i",
            "PATH=/usr/bin:/bin",
            str(java),
            "-jar",
            str(jar),
            "reader",
            "serve",
            "--lease",
            str(root / mode / "lease.json"),
        ]
        (profiles / f"reader-{mode}.yaml").write_text(
            profile(tunnel, organization, cmd)
        )
    static.update(pins([client, *profiles.glob("reader-*.yaml")]))
    constants = dict(
        LOGIN=Path.home() / "Library/Keychains/login.keychain-db",
        ACCOUNT=tunnel,
        SCRATCH=scratch,
        CLIENT=client,
        PROFILES=profiles,
        PID=route / "client.pid",
        HEALTH=route / "health.url",
    )
    save(
        route / "binding.json",
        dict(
            organization=organization,
            workspace=workspace,
            pins=static,
            constants={k: str(v) for k, v in constants.items()},
        ),
    )
    build_helper(route)
    save(
        route / "installed.json",
        pins(
            [route / "credential", route / "binding.json", synthetic / "edition.json"]
        ),
    )
    print("Dedicated binding prepared. Run setup once in Terminal.")


def binding(root):
    route = root / "route"
    installed = load(route / "installed.json")
    check_pins(installed)
    cfg = load(route / "binding.json")
    check_pins(cfg["pins"])
    return cfg, installed


def trial_stamp(root):
    return dict(
        binding=filehash(root / "route/binding.json"),
        synthetic=filehash(root / "synthetic/edition.json"),
    )


def grant(root, mode):
    cfg, installed = binding(root)
    folder = root / mode
    if mode == "real":
        prop = checked_real(root)
        need(
            load(root / "route/trial.json") == trial_stamp(root),
            "First verify the invented route from a hosted conversation",
        )
        tokenizer = prop["tokenizer"]
        extra = [
            folder / "approval.json",
            root / "route/trial.json",
            root / "proposal.json",
            root / "preview.html",
            root / "input.json",
        ]
        # The Java server has no access path to private selections, matching data or archive in its grant.
        # The local supervisor verifies these private pins separately.
    else:
        _, _, tokenizer = tools_and_pins(root)
        extra = []
    runtime = {
        **cfg["pins"],
        **pins(
            [
                root / "route/installed.json",
                root / "route/credential",
                root / "route/binding.json",
                folder / "edition.json",
            ]
        ),
    }
    if mode == "real":
        runtime.update(pins([folder / "approval.json", root / "route/trial.json"]))
    lease = dict(supervisor=os.getpid(), generation=secrets.token_hex(16), pins=runtime)
    if tokenizer:
        lease["tokenizer"] = tokenizer
    monitored = {**installed, **pins(extra)}
    if mode == "real":
        monitored.update(prop["inputs"])
    return lease, monitored


def confirm_binding(root, phrase):
    cfg, _ = binding(root)
    print("Compare these bound identifiers in your personal settings.")
    print(
        "Tunnel:",
        cfg["constants"]["ACCOUNT"],
        "Organization:",
        cfg["organization"],
        "Workspace:",
        cfg["workspace"],
    )
    confirm(PERSONAL, phrase)


def setup(root):
    confirm_binding(root, "personal only")
    subprocess.run([root / "route/credential", "setup"], check=True, env=environment())


@contextmanager
def state_lock(root):
    with (root / "operator.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        yield


def stop(root, disable=False):
    with state_lock(root):
        for mode in ("synthetic", "real"):
            (root / mode / "lease.json").unlink(missing_ok=True)
        if disable:
            (root / "real/approval.json").unlink(missing_ok=True)
            (root / "route/trial.json").unlink(missing_ok=True)
    active = root / "route/active.lock"
    if active.exists():
        with active.open("a") as lock:
            deadline = time.monotonic() + 12
            while True:
                try:
                    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
                    break
                except BlockingIOError:
                    need(
                        time.monotonic() < deadline,
                        "Access revoked; foreground process is still shutting down",
                    )
                    time.sleep(0.1)
    print("Reader access withdrawn.")


def start(root, mode):
    confirm_binding(root, "start " + mode)
    route = root / "route"
    with (route / "active.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        with state_lock(root):
            lease, monitored = grant(root, mode)
            path = root / mode / "lease.json"
            need(
                not any(
                    (root / m / "lease.json").exists() for m in ("real", "synthetic")
                ),
                "Stop the previous edition first",
            )
            for f in ("health.url", "client.pid"):
                (route / f).unlink(missing_ok=True)
            save(path, lease)
        proc = None
        try:
            proc = subprocess.Popen(
                [route / "credential", mode],
                env=environment(),
                stdin=subprocess.DEVNULL,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                start_new_session=True,
            )
            print(
                "Running in foreground. Use ready in another Terminal. Control-C stops this reader.",
                flush=True,
            )
            while proc.poll() is None and path.exists():
                need(load(path) == lease, "Launch scope changed")
                check_pins(monitored)
                check_pins(lease["pins"])
                time.sleep(1)
            if proc.poll() is not None:
                need(
                    proc.returncode == 0,
                    "Dedicated tunnel client stopped before shutdown",
                )
        finally:
            path.unlink(missing_ok=True)
            if proc is not None and proc.poll() is None:
                os.killpg(proc.pid, signal.SIGTERM)
                try:
                    proc.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    os.killpg(proc.pid, signal.SIGKILL)
                    proc.wait()
            for f in ("health.url", "client.pid"):
                (route / f).unlink(missing_ok=True)


def ready(root):
    cfg, _ = binding(root)
    route = root / "route"
    url = (route / "health.url").read_text().strip()
    need(
        re.fullmatch(r"http://127\.0\.0\.1:[0-9]{1,5}", url),
        "No loopback health address",
    )
    need(
        any((root / m / "lease.json").is_file() for m in ("real", "synthetic")),
        "No active reader",
    )
    subprocess.run(
        [
            cfg["constants"]["CLIENT"],
            "health",
            "--url",
            url,
            "--pid-file",
            route / "client.pid",
            "--require-control-plane-poll",
        ],
        check=True,
        env=environment(),
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    print(
        "Control-plane poll confirmed. Hosted retrieval requires a separate citation check."
    )


def verify(root, mode):
    ready(root)
    need((root / mode / "lease.json").is_file(), "Wrong active reader")
    lease_path = root / mode / "lease.json"
    session = load(lease_path)
    check_pins(session["pins"])
    data = load(root / mode / "edition.json")
    verify_lines(data, synthetic=(mode == "synthetic"))
    confirm(
        "Confirm both citations came from separate passage calls in a fresh personal chat with only the new reader selected, "
        "and an excluded-material query received a scoped miss.",
        "verified hosted " + mode,
    )
    with state_lock(root):
        need(load(lease_path) == session, "Reader restarted during verification")
        check_pins(session["pins"])
        save(
            root
            / "route"
            / ("trial.json" if mode == "synthetic" else "real-verified.json"),
            trial_stamp(root)
            if mode == "synthetic"
            else dict(edition=data["edition"], binding=trial_stamp(root)),
        )
