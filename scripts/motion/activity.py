"""Enforce the rehearsal's process boundary and record aggregate activity without command arguments."""

from collections import Counter
from pathlib import Path
import sys


def monitor(allow_open=False):
    counts = Counter()

    def audit(event, args):
        if event in ("socket.connect", "socket.bind", "socket.getaddrinfo"):
            raise PermissionError("Network access is disabled for motion review")
        if event != "subprocess.Popen":
            return
        binary, argv, *_ = args
        name = Path(binary).name
        permitted = (
            (name == "ffprobe" and "file,pipe" in argv)
            or (
                name == "ffmpeg"
                and argv[-1] == "pipe:1"
                and "file,pipe" in argv
                and "-f" in argv
                and argv[-2] in ("rawvideo", "s16le")
            )
            or (
                name == "java"
                and len(argv) == 8
                and argv[4] == "tomoe.direction.MotionMeasurements"
            )
            or (
                allow_open
                and name == "open"
                and len(argv) == 2
                and Path(argv[1]).name == "index.html"
            )
        )
        if not permitted:
            raise PermissionError(
                "Process is outside the offline qualification boundary"
            )
        counts[name] += 1

    sys.addaudithook(audit)
    return counts
