#!/usr/bin/env python3
"""Run on an isolated emulator with both debug APKs installed. Never on player data.

ANDROID_SERIAL is mandatory. Seeds throwaway saves using the existing instrumented
fixture seam, then drives MainActivity from outside its process. Includes Android's
saved-task restoration (background SIGKILL), not merely force-stop or activity recreation.
"""
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

SERIAL = os.environ["ANDROID_SERIAL"]
assert SERIAL.startswith("emulator-"), "Dedicated emulator only"
PACKAGE = "md.alasdair.cute"
EVIDENCE = Path(os.environ.get("HOME_EVIDENCE", str(Path.home() / "Library/Caches/cute/evidence/92-android")))
EVIDENCE.mkdir(parents=True, exist_ok=True)


def adb(*args):
    result = subprocess.run(["adb", "-s", SERIAL, *args], text=True, capture_output=True)
    if args != ("shell", "pidof", PACKAGE):
        result.check_returncode()
    return result.stdout.strip()


def hierarchy():
    adb("shell", "uiautomator", "dump", "/sdcard/window_dump.xml")
    return adb("shell", "cat", "/sdcard/window_dump.xml")


def shows(node, text):
    """The node's text is [text], or what it says to screen readers starts with it."""
    return node.get("text") == text or (node.get("content-desc") or "").startswith(text)


def wait_for(text):
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        tree = hierarchy()
        if any(shows(node, text) for node in ET.fromstring(tree).iter("node")):
            return tree
        time.sleep(0.2)
    raise AssertionError(f"Missing {text}")


def tap(text):
    tree = wait_for(text)
    node = next(n for n in ET.fromstring(tree).iter("node") if shows(n, text))
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def launch():
    result = adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
    assert "md.alasdair.cute" in result, result


def assert_home(fixture, phase):
    tree = wait_for("Pass-and-play")
    for text in ("Chess Up to 11", "Two players on one phone. Play a match to 15 points.",
                 "Online play", "Two players on separate phones using the same Wi-Fi."):
        assert text in tree, text
    assert "Resume online match" not in tree and "to move" not in tree
    assert "Match to 15" not in tree
    for node in ET.fromstring(tree).iter("node"):
        assert node.get("selected") != "true"
    (EVIDENCE / f"home-C1-{fixture}-{phase}.xml").write_text(tree)


for fixture in ("local", "seat", "pending", "voluntary", "automatic-first", "automatic-second"):
    result = adb("shell", "am", "instrument", "-w", "-e", "class",
                 PACKAGE + ".HomeProcessFixtureTest", "-e", "homeFixture", fixture,
                 PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner")
    assert "OK (1 test)" in result and "FAILURES" not in result, result
    adb("shell", "am", "force-stop", PACKAGE)
    assert not adb("shell", "pidof", PACKAGE), "Process must be dead"
    launch()
    assert_home(fixture, "fresh")
    # Foreground Home retains Home.
    pid = adb("shell", "pidof", PACKAGE)
    adb("shell", "input", "keyevent", "HOME")
    launch()
    assert adb("shell", "pidof", PACKAGE) == pid
    assert_home(fixture, "foreground")
    # The band above as screen readers hear it: whose turn or decision it is.
    local_expected = {
        "voluntary": "White to answer. Black doubles to 2.",
        "automatic-first": "White, choose privately. Automatic double.",
        "automatic-second": "Black, choose privately. Automatic double.",
    }.get(fixture, "Black to move.")
    if fixture not in ("seat", "pending"):
        tap("Pass-and-play")
        expected = local_expected
    elif fixture == "pending":
        tap("Online play")
        expected = "Resume online match"
    else:
        tap("Online play")
        expected = "Sign out"
    wait_for(expected)
    # A live process retains its destination.
    adb("shell", "input", "keyevent", "HOME")
    launch()
    assert adb("shell", "pidof", PACKAGE) == pid
    wait_for(expected)
    # Background SIGKILL preserves the task's saved navigation bundle (unlike
    # force-stop). Verify death, then bring that same task forward at Home.
    adb("shell", "input", "keyevent", "HOME")
    deadline = time.monotonic() + 20
    while True:
        stopped = adb("shell", "dumpsys", "activity", "activities", PACKAGE)
        if "mHaveState=true" in stopped and "mIcicle=Bundle" in stopped:
            break
        assert time.monotonic() < deadline, "Task must have a saved state bundle"
        time.sleep(0.5)
    (EVIDENCE / f"home-C1-{fixture}-saved-task.txt").write_text(stopped)
    adb("shell", "run-as", PACKAGE, "kill", "-9", pid)
    for _ in range(30):
        if not adb("shell", "pidof", PACKAGE):
            break
        time.sleep(0.2)
    assert not adb("shell", "pidof", PACKAGE), "SIGKILL must actually end the process"
    launch()
    new_pid = adb("shell", "pidof", PACKAGE)
    assert new_pid and new_pid != pid
    print(f"DEATH {fixture}: old PID {pid}, absent after SIGKILL, new PID {new_pid}; saved task bundle verified", flush=True)
    assert_home(fixture, "restored-task")
    if fixture in ("seat", "pending"):
        tap("Online play")
        wait_for(expected)
        tap("Navigate up")
    tap("Pass-and-play")
    tree = wait_for(local_expected)
    assert "White stopped" not in tree and "White continued" not in tree
    wait_for("Match to 15 · White 3 · Black 5")
    print(f"PASS {fixture}: fresh launch, foreground, actual process death / saved-task relaunch, local separation", flush=True)
