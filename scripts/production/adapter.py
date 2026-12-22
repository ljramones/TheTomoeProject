"""Typed command boundary for one documented CLI model. The only transport is our offline double."""

from dataclasses import dataclass
from pathlib import Path
import json
import os
import re
import selectors
import shutil
import subprocess
import sys
import tempfile
import time
from .model import filehash, need, read, package_id, amount

MODEL = "kling3_0"
DOUBLE = Path(__file__).resolve().with_name("fake_higgsfield.py")


@dataclass(frozen=True)
class KlingRequest:
    seconds: int
    mode: str
    aspect: str
    sound: bool
    prompt: str
    opening: Path
    closing: Path | None
    package: Path
    fingerprint: str

    @classmethod
    def load(cls, folder):
        folder = folder.resolve(strict=True)
        s = read(folder / "settings.json")
        need(
            s["simulation"]
            and s["route"] == "cli"
            and s["model"] == MODEL
            and s["strategy"] == "boundary"
            and s["outputs"] == 1,
            "Unsupported CLI request",
        )
        need(
            s["mode"] in ("std", "pro", "4k")
            and type(s["seconds"]) is int
            and s["seconds"] > 0
            and s["aspect"] in ("16:9", "9:16", "1:1")
            and type(s["audio"]) is bool,
            "Unsupported CLI controls",
        )
        need(
            s["references"] in (["opening.png"], ["opening.png", "closing.png"]),
            "Unverified reference strategy",
        )
        return cls(
            s["seconds"],
            s["mode"],
            s["aspect"],
            s["audio"],
            (folder / "prompt.txt").read_text(),
            folder / "opening.png",
            folder / "closing.png" if len(s["references"]) == 2 else None,
            folder,
            package_id(folder),
        )

    def args(self):
        need(package_id(self.package) == self.fingerprint, "Outgoing bytes changed")
        v = [
            MODEL,
            "--prompt",
            self.prompt,
            "--start-image",
            str(self.opening),
            "--duration",
            str(self.seconds),
            "--mode",
            self.mode,
            "--sound",
            "on" if self.sound else "off",
            "--aspect_ratio",
            self.aspect,
        ]
        if self.closing:
            v += ["--end-image", str(self.closing)]
        return v


class OfflineCLI:
    def __init__(self, work):
        self.work = Path(work).resolve(strict=True)
        need(
            (self.work / "simulation.json").is_file()
            and read(self.work / "simulation.json").get("simulation") is True,
            "Simulation directory required",
        )

    def call(self, *args, timeout=4):
        cmd = [sys.executable, "-IB", str(DOUBLE), *args, "--json"]
        process = subprocess.Popen(
            cmd,
            cwd=self.work,
            env={"LANG": "C", "TMPDIR": str(self.work)},
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
        )
        buf = bytearray()
        deadline = time.monotonic() + timeout
        try:
            with selectors.DefaultSelector() as sel:
                sel.register(process.stdout, selectors.EVENT_READ)
                while True:
                    remaining = deadline - time.monotonic()
                    if remaining <= 0 or not sel.select(remaining):
                        raise TimeoutError("CLI acknowledgement unavailable")
                    data = os.read(process.stdout.fileno(), 8192)
                    if not data:
                        break
                    buf.extend(data)
                    need(len(buf) <= 65536, "CLI response exceeds limit")
            need(
                process.wait(timeout=max(0.01, deadline - time.monotonic())) == 0,
                "CLI rejected the request; inspect settings locally",
            )
            try:
                result = json.loads(buf)
            except (ValueError, UnicodeError):
                raise ValueError("Unreadable CLI response") from None
            need(
                isinstance(result, dict) and result.get("simulation") is True,
                "Unexpected CLI response",
            )
            return result
        finally:
            if process.poll() is None:
                process.kill()
                process.wait()
            process.stdout.close()

    def inspect(self):
        result = self.call("model", "get", MODEL)
        need(result.get("id") == MODEL, "Model differs")
        return result

    def balance(self):
        return self.call("account", "status")

    def cost(self, req):
        response = self.call("generate", "cost", *req.args())
        return amount(response["credits_exact"])

    def create(
        self,
        req,
        permit,
        journal,
        scope,
        job,
        now,
        plan,
        check_release,
        entitlement=None,
    ):
        need(
            check_release() == req.fingerprint == plan["package"]
            and plan["seconds"] == req.seconds
            and plan["model"] == MODEL
            and plan["route"] == "cli",
            "Settings differ from reserved job",
        )
        need(
            journal.reservation(job)["auth"] == permit,
            "Different single-use authorization",
        )
        args = req.args()
        journal.intent(scope, job, now, plan, entitlement)
        try:
            out = self.call("generate", "create", *args)
            ref = out["job_id"]
            need(
                re.fullmatch(r"sim-[a-z0-9-]{1,80}", ref),
                "Missing simulated job reference",
            )
            return ref
        except (
            OSError,
            ValueError,
            KeyError,
            TimeoutError,
            subprocess.SubprocessError,
        ):
            journal.uncertain(
                scope,
                job,
                "Lost or invalid acknowledgement; inspect history before settlement",
            )
            raise

    def get(self, ref):
        need(re.fullmatch(r"sim-[a-z0-9-]{1,80}", ref), "Invalid job reference")
        return self.call("generate", "get", ref)

    def poll(self, ref, limit=4):
        need(1 <= limit <= 8, "Bounded polling required")
        for _ in range(limit):
            r = self.get(ref)
            need(r.get("job_id") == ref, "Unmatched job")
            if r["status"] == "completed":
                return r
            need(r["status"] in ("queued", "in_progress"), "No usable job result")
        raise TimeoutError("Polling stopped. Reconcile the same job.")

    def receive(self, result, dest):
        # No URL handling: the double can return only a leaf in its private local delivery spool.
        leaf = result.get("result_file", "")
        need(
            re.fullmatch(r"[a-z0-9-]+\.mp4", leaf),
            "Remote or untrusted result location",
        )
        source = self.work / "delivery" / leaf
        need(not source.is_symlink() and source.is_file(), "Incomplete local delivery")
        with tempfile.NamedTemporaryFile(dir=dest.parent, delete=False) as tmp:
            path = Path(tmp.name)
        try:
            shutil.copyfile(source, path)
            need(filehash(path) == result["sha256"], "Interrupted or changed delivery")
            need(not dest.exists(), "Receipt would overwrite original")
            os.link(path, dest)
        finally:
            path.unlink(missing_ok=True)
        return dest
