"""Hermetic CLI regression tests. Run: python3 -m unittest discover -s scripts/tests -v."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


RUNNER = Path(__file__).resolve().parents[1] / "run-both"
STUB = r'''#!/usr/bin/env python3
import json, os, pathlib, sys
name = pathlib.Path(sys.argv[0]).name
args = sys.argv[1:]
with open(os.environ["CALLS"], "a") as log:
    log.write(json.dumps([name, args, os.environ.get("DEVELOPER_DIR")]) + "\n")
def setting(key, default=""):
    return os.environ.get(key, default)
if name == "xcode-select":
    print(setting("SELECTED", "/Library/Developer/CommandLineTools"))
    sys.exit(int(setting("SELECT_STATUS", "0")))
elif name == "find":
    if args[0] == "/Applications":
        print(setting("CANDIDATES"))
    elif "Products" in args[0]:
        print(args[0] + "/Debug-iphonesimulator/Cute.app")
    else:
        print(args[0] + "/app-debug.apk")
elif name == "xcrun":
    if args[:1] == ["--find"]:
        tool = args[1]
        if setting("MISSING_TOOL") == tool:
            print("tool unavailable: " + tool, file=sys.stderr)
            sys.exit(72)
        print(setting("TOOL_BIN") + "/" + tool)
    elif args[:3] == ["simctl", "list", "runtimes"]:
        print(setting("RUNTIMES", '{"runtimes":[{"platform":"iOS","isAvailable":true,"identifier":"runtime-27"}]}'))
        if setting("RUNTIME_ERROR"):
            print(setting("RUNTIME_ERROR"), file=sys.stderr)
            sys.exit(9)
    elif args[:3] == ["simctl", "list", "devicetypes"]:
        print(setting("DEVICE_TYPES", '{"devicetypes":[{"identifier":"com.apple.CoreSimulator.SimDeviceType.iPhone-18-Pro"}]}'))
        if setting("TYPE_ERROR"):
            print(setting("TYPE_ERROR"), file=sys.stderr)
            sys.exit(9)
    elif args[:3] == ["simctl", "list", "devices"]:
        print(setting("DEVICES", '{"devices":{"runtime-27":[{"name":"cute-home-accept","udid":"own-udid"},{"name":"another-session","udid":"other-udid"}]}}'))
        if setting("DEVICE_ERROR"):
            print(setting("DEVICE_ERROR"), file=sys.stderr)
            sys.exit(9)
    elif args[:2] == ["simctl", "create"]:
        print("new-own-udid")
elif name == "git":
    if args == ["rev-parse", "--show-toplevel"]:
        print(setting("REPO"))
    elif args[-2:] == ["--short", "HEAD"]:
        print("abc1234")
elif name == "emulator":
    if args == ["-list-avds"]:
        print("cute-api36")
    else:
        sys.exit("Unexpected real emulator start")
elif name == "adb":
    if args == ["devices"]:
        print("emulator-5556\tdevice")
    elif args == ["shell", "getprop", "sys.boot_completed"]:
        print("1")
    elif args == ["emu", "avd", "name"]:
        print("cute-api36")
elif name not in ("xcodebuild", "simctl", "open", "gradlew"):
    sys.exit("Unexpected tool: " + name)
'''


class RunBothTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="run both ")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.calls_file = self.root / "calls.jsonl"
        self.calls_file.touch()
        stub = self.bin / "stub"
        stub.write_text(STUB.replace("#!/usr/bin/env python3", f"#!{sys.executable}"))
        stub.chmod(0o755)
        for name in ("git", "find", "xcode-select", "xcrun", "xcodebuild", "simctl", "open"):
            (self.bin / name).symlink_to(stub)
        (self.bin / "python3").symlink_to(sys.executable)
        self.repo = self.root / "checkout"
        self.repo.mkdir()
        self.tree = self.root / "cute-home-accept"
        for directory in (".build", "ios", "android"):
            (self.tree / directory).mkdir(parents=True)
        (self.tree / ".build/emulator-port").write_text("5556\n")
        (self.tree / "android/gradlew").symlink_to(stub)
        sdk = self.root / "Android SDK"
        for tool in ("emulator/emulator", "platform-tools/adb"):
            target = sdk / tool
            target.parent.mkdir(parents=True, exist_ok=True)
            target.symlink_to(stub)
        self.env = dict(os.environ, PATH=f"{self.bin}:/usr/bin:/bin:/usr/sbin:/sbin",
                        HOME=str(self.root), REPO=str(self.repo), ANDROID_HOME=str(sdk),
                        CALLS=str(self.calls_file), TOOL_BIN=str(self.bin), CANDIDATES="")
        self.env.pop("DEVELOPER_DIR", None)
        self.developer = self.xcode("Xcode With Spaces")

    def xcode(self, name):
        developer = self.root / f"{name}.app/Contents/Developer"
        (developer / "usr/bin").mkdir(parents=True)
        (developer / "usr/bin/xcodebuild").symlink_to(self.bin / "xcodebuild")
        (developer.parent / "Applications/DeviceHub.app").mkdir(parents=True)
        return str(developer)

    def run_cli(self, stop=False, **env):
        return subprocess.run(["/bin/bash", str(RUNNER), *(["--stop"] if stop else []), "home"],
                              env=dict(self.env, **env), capture_output=True, text=True, timeout=10)

    def calls(self):
        return [json.loads(line) for line in self.calls_file.read_text().splitlines()]

    def test_missing_session_simulator_is_created_with_preflighted_type_and_runtime(self):
        result = self.run_cli(DEVELOPER_DIR=self.developer, DEVICES='{"devices":{}}')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(["xcrun", ["simctl", "create", "cute-home-accept", "com.apple.CoreSimulator.SimDeviceType.iPhone-18-Pro", "runtime-27"], self.developer], self.calls())
        self.assertIn(["xcrun", ["simctl", "bootstatus", "new-own-udid", "-b"], self.developer], self.calls())

    def test_stop_uses_selected_xcode_and_only_its_named_devices(self):
        result = self.run_cli(stop=True, CANDIDATES=self.developer, RUNTIME_ERROR="must not query runtimes")
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.calls()
        self.assertIn(["xcrun", ["simctl", "shutdown", "own-udid"], self.developer], calls)
        self.assertIn(["xcrun", ["simctl", "delete", "own-udid"], self.developer], calls)
        self.assertIn(["adb", ["-s", "emulator-5556", "emu", "kill"], self.developer], calls)
        self.assertFalse(any("other-udid" in args or name in ("open", "xcodebuild", "emulator") for name, args, _ in calls))
        self.assertFalse(any(name == "xcrun" and "runtimes" in args for name, args, _ in calls))

    def test_stop_with_no_matching_device_never_deletes_another_session(self):
        result = self.run_cli(stop=True, DEVELOPER_DIR=self.developer,
                              DEVICES='{"devices":{"runtime":[{"name":"another-session","udid":"other-udid"}]}}')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(any(name == "xcrun" and any(arg in args for arg in ("shutdown", "delete")) for name, args, _ in self.calls()))

    def test_no_available_ios_runtime_fails_before_worktree_or_emulator_changes(self):
        for runtimes in ([], [{"platform": "iOS", "isAvailable": False}],
                         [{"platform": "watchOS", "isAvailable": True}]):
            with self.subTest(runtimes=runtimes):
                self.calls_file.write_text("")
                result = self.run_cli(DEVELOPER_DIR=self.developer, RUNTIMES=json.dumps({"runtimes": runtimes}))
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("No iOS simulator runtime", result.stderr)
                self.assertIn("product owner", result.stderr)
                self.assertNotIn("Traceback", result.stderr)
                self.assertFalse(any(name == "adb" or (name == "git" and "checkout" in args) for name, args, _ in self.calls()))

    def test_failed_or_invalid_device_type_listing_is_actionable(self):
        for settings in ({"TYPE_ERROR": "device types unavailable"}, {"DEVICE_TYPES": "broken"},
                         {"DEVICE_TYPES": '{"devicetypes":null}'}, {"DEVICE_TYPES": '{"devicetypes":[{}]}'}):
            with self.subTest(settings=settings):
                result = self.run_cli(DEVELOPER_DIR=self.developer, **settings)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("simctl list devicetypes", result.stderr)
                self.assertNotIn("Traceback", result.stderr)
                if "TYPE_ERROR" in settings:
                    self.assertIn(settings["TYPE_ERROR"], result.stderr)

    def test_missing_xcrun_is_actionable(self):
        (self.bin / "xcrun").unlink()
        result = self.run_cli(DEVELOPER_DIR=self.developer, PATH=str(self.bin))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("xcrun is missing", result.stderr)
        self.assertIn("DEVELOPER_DIR", result.stderr)

    def test_explicit_xcode_app_path_is_honored(self):
        result = self.run_cli(DEVELOPER_DIR=str(Path(self.developer).parents[1]))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(["open", [self.developer + "/../Applications/DeviceHub.app"], self.developer], self.calls())

    def test_build_uses_xcrun_resolved_xcodebuild_not_unrelated_path_tool(self):
        tools = self.root / "resolved tools"
        tools.mkdir()
        for tool in ("xcodebuild", "simctl"):
            (tools / tool).symlink_to(self.bin / "stub")
        (self.bin / "xcodebuild").unlink()
        (self.bin / "xcodebuild").write_text("#!/bin/bash\necho 'Wrong Xcode from PATH' >&2\nexit 77\n")
        (self.bin / "xcodebuild").chmod(0o755)
        result = self.run_cli(DEVELOPER_DIR=self.developer, TOOL_BIN=str(tools))
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_missing_device_type_fails_before_worktree_or_emulator_changes(self):
        result = self.run_cli(DEVELOPER_DIR=self.developer, DEVICE_TYPES='{"devicetypes":[]}')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("iPhone-18-Pro", result.stderr)
        self.assertIn("product owner", result.stderr)
        self.assertFalse(any(name == "adb" or (name == "git" and "checkout" in args) for name, args, _ in self.calls()))

    def test_invalid_device_json_aborts_start_and_stop_without_traceback(self):
        for stop in (False, True):
            for payload in ("", "broken", "{}", '{"devices":[]}', '{"devices":{"runtime":[{}]}}'):
                with self.subTest(stop=stop, payload=payload):
                    self.calls_file.write_text("")
                    result = self.run_cli(stop=stop, DEVELOPER_DIR=self.developer, DEVICES=payload)
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn("Invalid JSON from simctl list devices", result.stderr)
                    self.assertNotIn("Traceback", result.stderr)
                    self.assertFalse(any(name == "adb" for name, _, _ in self.calls()))

    def test_failed_device_listing_aborts_start_and_stop_before_side_effects(self):
        for stop in (False, True):
            with self.subTest(stop=stop):
                self.calls_file.write_text("")
                result = self.run_cli(stop=stop, DEVELOPER_DIR=self.developer, DEVICE_ERROR="device service disconnected")
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("device service disconnected", result.stderr)
                self.assertIn("simctl list devices", result.stderr)
                self.assertNotIn("Traceback", result.stderr)
                self.assertFalse(any(name == "adb" or (name == "git" and any(arg in args for arg in ("fetch", "checkout", "worktree"))) for name, args, _ in self.calls()))

    def test_invalid_runtime_json_fails_without_traceback(self):
        for payload in ("", "not JSON", "{}", '{"runtimes":null}', '{"runtimes":[{}]}',
                        '{"runtimes":[{"platform":"iOS","isAvailable":true,"identifier":null}]}'):
            with self.subTest(payload=payload):
                result = self.run_cli(DEVELOPER_DIR=self.developer, RUNTIMES=payload)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("Invalid JSON from simctl list runtimes", result.stderr)
                self.assertNotIn("Traceback", result.stderr)

    def test_failed_runtime_listing_preserves_error_without_traceback(self):
        result = self.run_cli(DEVELOPER_DIR=self.developer, RUNTIME_ERROR="CoreSimulator service unavailable")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("CoreSimulator service unavailable", result.stderr)
        self.assertIn("simctl list runtimes", result.stderr)
        self.assertIn("DEVELOPER_DIR", result.stderr)
        self.assertNotIn("Traceback", result.stderr)
        self.assertFalse(any(name == "git" and "worktree" in args for name, args, _ in self.calls()))

    def test_missing_device_hub_fails_before_side_effects(self):
        Path(self.developer).parent.joinpath("Applications/DeviceHub.app").rmdir()
        result = self.run_cli(DEVELOPER_DIR=self.developer)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("DeviceHub.app", result.stderr)
        self.assertIn(self.developer, result.stderr)
        self.assertFalse(any(name in ("git", "emulator", "adb") for name, _, _ in self.calls()))

    def test_missing_apple_tool_fails_clearly_without_fallback(self):
        for tool in ("simctl", "xcodebuild"):
            with self.subTest(tool=tool):
                self.calls_file.write_text("")
                result = self.run_cli(DEVELOPER_DIR=self.developer, MISSING_TOOL=tool)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(tool, result.stderr)
                self.assertIn("DEVELOPER_DIR", result.stderr)
                self.assertIn("tool unavailable", result.stderr)
                self.assertFalse(any(name in ("git", "emulator", "adb", "find") for name, _, _ in self.calls()))

    def test_missing_or_ambiguous_xcodes_require_explicit_choice(self):
        other = self.xcode("Another Xcode")
        for candidates, count in (("", 0), (self.developer + "\n" + other, 2)):
            with self.subTest(count=count):
                self.calls_file.write_text("")
                result = self.run_cli(CANDIDATES=candidates)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(f"Found {count} installed Xcodes", result.stderr)
                self.assertIn("DEVELOPER_DIR", result.stderr)
                if count:
                    self.assertIn(self.developer, result.stderr)
                    self.assertIn(other, result.stderr)
                self.assertFalse(any(name in ("git", "emulator", "adb") for name, _, _ in self.calls()))

    def test_clt_or_no_selection_discovers_one_installed_xcode(self):
        for selection in ({}, {"SELECTED": "", "SELECT_STATUS": "2"}):
            with self.subTest(selection=selection):
                self.calls_file.write_text("")
                result = self.run_cli(CANDIDATES=self.developer, **selection)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertIn(["open", [self.developer + "/../Applications/DeviceHub.app"], self.developer], self.calls())

    def test_valid_selected_xcode_is_exported_without_discovery(self):
        result = self.run_cli(SELECTED=self.developer)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(["open", [self.developer + "/../Applications/DeviceHub.app"], self.developer], self.calls())
        self.assertFalse(any(name == "find" and args[0] == "/Applications" for name, args, _ in self.calls()))

    def test_explicit_xcode_with_spaces_scopes_tools_and_device_hub(self):
        result = self.run_cli(DEVELOPER_DIR=self.developer)
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.calls()
        self.assertIn(["open", [self.developer + "/../Applications/DeviceHub.app"], self.developer], calls)
        for name, _, developer in calls:
            if name in ("xcrun", "xcodebuild"):
                self.assertEqual(developer, self.developer)
        self.assertFalse(any(name == "xcode-select" for name, _, _ in calls))
        build = next(args for name, args, _ in calls if name == "xcodebuild")
        self.assertIn("id=own-udid", build)
        self.assertEqual(build[build.index("-derivedDataPath") + 1], str(self.tree / ".build/DerivedData"))
        self.assertIn(["xcrun", ["simctl", "launch", "own-udid", "md.alasdair.cute"], self.developer], calls)

    def test_explicit_invalid_developer_directory_fails_before_side_effects(self):
        for choice in (str(self.root / "missing"), "", "/Library/Developer/CommandLineTools"):
            with self.subTest(choice=choice):
                self.calls_file.write_text("")
                result = self.run_cli(DEVELOPER_DIR=choice, CANDIDATES=self.developer)
                self.assertNotEqual(result.returncode, 0, result.stdout)
                self.assertIn("DEVELOPER_DIR", result.stderr)
                self.assertIn(choice, result.stderr)
                self.assertFalse(any(name in ("emulator", "adb", "open", "find") for name, _, _ in self.calls()))


if __name__ == "__main__":
    unittest.main()
