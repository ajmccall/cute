"""Public CLI checks that don't require the SDKs or start a device."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


RUNNER = Path(__file__).resolve().parents[1] / "check-lost-join"


class LostJoinRunnerTest(unittest.TestCase):
    def run_cli(self, *args, env=None, runner=RUNNER):
        return subprocess.run(
            ["python3", str(runner), *args], text=True, capture_output=True,
            timeout=10, env=env,
        )

    def test_help_describes_both_isolated_device_choices(self):
        result = self.run_cli("--help")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("ios", result.stdout)
        self.assertIn("android", result.stdout)

    def test_unknown_platform_is_rejected(self):
        result = self.run_cli("physical-phone")
        self.assertEqual(result.returncode, 2)
        self.assertIn("invalid choice", result.stderr)

    def test_failed_preflight_retains_stage_but_no_private_workspace(self):
        with tempfile.TemporaryDirectory() as folder:
            evidence = Path(folder) / "evidence"
            env = {**os.environ, "CUTE_LOST_JOIN_EVIDENCE": str(evidence),
                   "CUTE_NODE": str(Path(folder) / "missing-node")}
            checkout = Path(folder) / "checkout"
            runner = checkout / "scripts" / RUNNER.name
            runner.parent.mkdir(parents=True)
            shutil.copyfile(RUNNER, runner)
            result = self.run_cli("ios", env=env, runner=runner)
            self.assertEqual(result.returncode, 1)
            self.assertIn("Node", result.stderr)
            runs = list(evidence.iterdir())
            self.assertEqual(len(runs), 1)
            self.assertEqual({file.name for file in runs[0].iterdir()}, {"stages.log"})
            self.assertIn("FAILED", (runs[0] / "stages.log").read_text())
            self.assertEqual(runs[0].stat().st_mode & 0o777, 0o700)
            self.assertFalse(any(path.is_dir() for path in (checkout / ".build").iterdir()))


if __name__ == "__main__":
    unittest.main()
