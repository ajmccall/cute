"""Exercise the manual handoff without touching an operator's emulator or service."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / "run-android-playtest"


class ManualAndroidPlaytest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.checkout = root / "requested feature"
        self.checkout.mkdir()
        subprocess.run(["git", "init", "-q", self.checkout], check=True)
        subprocess.run(
            ["git", "-c", "user.name=Test", "-c", "user.email=test@example.test",
             "commit", "-qm", "Feature", "--allow-empty"], cwd=self.checkout, check=True,
        )
        self.avd_root = root / "private state"
        self.config = self.avd_root / "avd/cute-private-playtest.avd/config.ini"
        self.log = root / "calls"
        sdk = root / "sdk"
        for abi in ("arm64-v8a", "x86_64"):
            self.put(sdk / f"system-images/android-36/google_apis/{abi}/package.xml", "")
        self.put(sdk / "cmdline-tools/latest/bin/avdmanager", r'''#!/bin/bash
set -eu
printf 'create:%s\n' "$*" >> "$CALLS"
mkdir -p "$ANDROID_AVD_HOME/cute-private-playtest.avd"
touch "$ANDROID_AVD_HOME/cute-private-playtest.ini"
printf 'hw.keyboard=no\n' > "$ANDROID_AVD_HOME/cute-private-playtest.avd/config.ini"
''')
        self.put(sdk / "emulator/emulator", "#!/bin/bash\nexit 42\n")
        self.put(sdk / "platform-tools/adb", r'''#!/bin/bash
set -eu
printf 'adb:%s\n' "$*" >> "$CALLS"
case "$*" in
    *' devices') printf 'List of devices attached\nemulator-16584\tdevice\n' ;;
    *' getprop sys.boot_completed') echo 1 ;;
    *' emu avd name'|*' getprop ro.boot.qemu.avd_name') echo "$DEVICE_NAME" ;;
    *' install -r '*) exit "$INSTALL_STATUS" ;;
    *' run-as md.alasdair.cute '*) printf 'endpoint:%s\n' "$(cat)" >> "$CALLS" ;;
    *' am start '*) echo 'Activity: md.alasdair.cute/.MainActivity' ;;
esac
''')
        self.put(self.checkout / "android/gradlew", r'''#!/bin/bash
set -eu
printf 'gradle:%s\n' "$*" >> "$CALLS"
mkdir -p app/build/outputs/apk/debug
printf build > app/build/outputs/apk/debug/app-debug.apk
''')
        self.put(root / "jdk/bin/java", "#!/bin/bash\nexit 0\n")
        self.env = dict(os.environ, HOME=str(root), JAVA_HOME=str(root / "jdk"), ANDROID_HOME=str(sdk),
                        CUTE_ANDROID_PLAYTEST_HOME=str(self.avd_root), CALLS=str(self.log),
                        DEVICE_NAME="cute-private-playtest", INSTALL_STATUS="0",
                        ADB_SERVER_SOCKET="tcp:localhost:5037")

    @staticmethod
    def put(path, content):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        path.chmod(0o700)

    def run_handoff(self):
        return subprocess.run([SCRIPT, self.checkout], env=self.env, text=True, capture_output=True, timeout=10)

    def test_first_handoff_creates_a_host_local_avd_and_later_handoffs_reuse_it(self):
        for _ in range(2):
            result = self.run_handoff()
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn(str(self.checkout), result.stdout)
        self.assertEqual(self.config.read_text(), "hw.keyboard=yes\n")
        calls = self.log.read_text().splitlines()
        self.assertEqual(sum(line.startswith("create:") for line in calls), 1)
        installs = [line for line in calls if " install " in line]
        self.assertEqual(len(installs), 2)
        for line in installs:
            self.assertIn("-P 15038 -s emulator-16584 install -r ", line)
            self.assertTrue(line.endswith(str(self.checkout / "android/app/build/outputs/apk/debug/app-debug.apk")))
        self.assertNotIn("-P 5037", self.log.read_text())

    def test_the_app_is_pointed_at_the_local_service_with_its_private_ca(self):
        ca = self.avd_root / "service/ca.pem"
        self.put(ca, "public certificate")
        database = self.avd_root / "service/game.sqlite"
        self.put(database, "old Players")
        self.env.pop("CUTE_PLAYTEST_CA", None)
        result = self.run_handoff()
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.log.read_text().splitlines()
        device = "adb:-P 15038 -s emulator-16584 "
        self.assertIn(device + "reverse tcp:18443 tcp:18443", calls)
        self.assertIn('endpoint:{"baseUrl":"https://127.0.0.1:18443"}', calls)
        self.assertIn(f"{device}push {ca} /sdcard/Download/cute-playtest-ca.crt", calls)
        self.assertEqual(database.read_text(), "old Players")

    def test_wrong_device_is_refused_before_install(self):
        self.env["DEVICE_NAME"] = "cute-api36"
        result = self.run_handoff()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("No app changes made", result.stderr)
        self.assertNotIn(" install ", self.log.read_text())

    def test_failed_install_does_not_clear_data_or_launch_the_old_build(self):
        self.env["INSTALL_STATUS"] = "1"
        result = self.run_handoff()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("not uninstalled", result.stderr)
        calls = self.log.read_text()
        for command in (" uninstall ", " pm clear ", " am start "):
            self.assertNotIn(command, calls)


if __name__ == "__main__":
    unittest.main()
