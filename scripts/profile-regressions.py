"""Run the offline profile checks with an installed Pillow-capable interpreter."""

import importlib.util
import os
import shutil
import sys
import subprocess
import unittest

if not importlib.util.find_spec("PIL"):
    for name in ("python3.14", "python3.13", "python3.12", "python3.11"):
        candidate = shutil.which(name)
        if (
            candidate
            and subprocess.run(
                [candidate, "-c", "import PIL"], capture_output=True
            ).returncode
            == 0
        ):
            os.execv(candidate, [candidate, "-B", __file__])
    sys.exit("Pillow is required for the offline artistic intake checks.")
suite = unittest.defaultTestLoader.loadTestsFromName("profiles.regressions")
sys.exit(not unittest.TextTestRunner(verbosity=1).run(suite).wasSuccessful())
