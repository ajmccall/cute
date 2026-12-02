#!/usr/bin/env python3
"""Verify the merged backup policy in actual debug and release APKs using aapt2."""
import re
import subprocess
import sys

EXPECTED = {
    ("sharedpref", "online-play.xml"),
    ("sharedpref", "online-play.xml.bak"),
    ("file", "online-checkpoint.json"),
    ("file", "online-seat.json"),
    ("file", "online-real-service-test.json"),
}


def dump(aapt, apk, *args):
    return subprocess.run([aapt, "dump", *args, apk], check=True, capture_output=True, text=True).stdout


def xmltree(aapt, apk, path):
    return subprocess.run(
        [aapt, "dump", "xmltree", apk, "--file", path],
        check=True,
        capture_output=True,
        text=True,
    ).stdout


def verify(aapt, apk, debug):
    manifest = xmltree(aapt, apk, "AndroidManifest.xml")
    manifest_ref = re.search(r"android:dataExtractionRules\(0x[0-9a-f]+\)=@(0x[0-9a-f]+)", manifest)
    assert manifest_ref, f"{apk}: manifest does not specify data extraction rules"
    backup = re.search(r"android:allowBackup\(0x[0-9a-f]+\)=(true|false)", manifest)
    if debug:
        assert backup and backup.group(1) == "false", f"{apk}: expected debug backup disabled"
    else:
        assert not backup or backup.group(1) == "true", f"{apk}: local backup was disabled"

    resources = dump(aapt, apk, "resources")
    resource = re.search(
        r"resource (0x[0-9a-f]+) xml/online_data_extraction\s+\(\) \(file\) (\S+) type=XML",
        resources,
    )
    assert resource, f"{apk}: missing packaged online data extraction resource"
    assert manifest_ref.group(1) == resource.group(1), f"{apk}: manifest references another resource"

    tree = xmltree(aapt, apk, resource.group(2))
    sections = {}
    section = None
    current = None
    for line in tree.splitlines():
        element = re.search(r"E: ([\w-]+) \(line=", line)
        if element:
            name = element.group(1)
            if name in ("cloud-backup", "device-transfer"):
                section = name
                assert name not in sections, f"{apk}: duplicate {name} section"
                sections[name] = []
            elif name == "exclude":
                assert section, f"{apk}: exclusion outside a transport"
                current = {}
                sections[section].append(current)
            elif name != "data-extraction-rules":
                raise AssertionError(f"{apk}: unexpected rule {name}")
        attribute = re.search(r'A: (domain|path)="([^"]*)"', line)
        if attribute:
            assert current is not None, f"{apk}: attribute without an exclusion"
            current[attribute.group(1)] = attribute.group(2)

    assert set(sections) == {"cloud-backup", "device-transfer"}, f"{apk}: incomplete transports"
    for section, rules in sections.items():
        pairs = [(rule.get("domain"), rule.get("path")) for rule in rules]
        assert len(pairs) == len(EXPECTED) and set(pairs) == EXPECTED, (
            f"{apk}: unexpected {section} exclusions {pairs}"
        )
    print(f"PASS {apk}: both transports exclude online data; local match remains eligible")


def main():
    if len(sys.argv) != 4:
        raise SystemExit("Usage: check-online-backup-policy.py AAPT2 DEBUG_APK RELEASE_APK")
    aapt, debug, release = sys.argv[1:]
    verify(aapt, debug, True)
    verify(aapt, release, False)


if __name__ == "__main__":
    main()
