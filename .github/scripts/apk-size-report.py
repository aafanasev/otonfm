#!/usr/bin/env python3
"""Compares two release builds of the app and prints a Markdown size report.

    ./gradlew :app:assembleRelease :app:bundleRelease
    python3 .github/scripts/apk-size-report.py BASE_APK PR_APK BASE_AAB PR_AAB > report.md

The report has a summary table, then diffuse's diff of the two APKs. It downloads pinned
releases of diffuse and bundletool into build/apk-size-tools and checks their SHA-256 first.
It needs curl, and Java 17 or newer on JAVA_HOME or PATH.

It only reports: it exits non-zero when a tool fails, never because the app grew.
"""

import argparse
import hashlib
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

DIFFUSE_VERSION = "0.3.0"
DIFFUSE_URL = (
    "https://github.com/JakeWharton/diffuse/releases/download/"
    f"{DIFFUSE_VERSION}/diffuse-{DIFFUSE_VERSION}.zip"
)
DIFFUSE_SHA256 = "e297903f8db124e3edb9afe5a92564475b166a7a0acd41ee9e0de745fd772eb3"

BUNDLETOOL_VERSION = "1.18.3"
BUNDLETOOL_URL = (
    "https://github.com/google/bundletool/releases/download/"
    f"{BUNDLETOOL_VERSION}/bundletool-all-{BUNDLETOOL_VERSION}.jar"
)
BUNDLETOOL_SHA256 = "a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29"

TOOLS_DIR = Path(__file__).resolve().parents[2] / "build" / "apk-size-tools"

# GitHub rejects comments over 65,536 characters. The margin leaves room for the workflow's
# marker and for characters GitHub may count twice.
MAX_REPORT_CHARS = 60_000

KEYSTORE_PASSWORD = "android"
KEY_ALIAS = "size"


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("base_apk", type=Path)
    parser.add_argument("pr_apk", type=Path)
    parser.add_argument("base_aab", type=Path)
    parser.add_argument("pr_aab", type=Path)
    parser.add_argument("--base-label", default="Base", help="column header for the base build")
    parser.add_argument("--pr-label", default="PR", help="column header for the PR build")
    args = parser.parse_args()

    diffuse_zip = fetch(DIFFUSE_URL, DIFFUSE_SHA256)
    bundletool = fetch(BUNDLETOOL_URL, BUNDLETOOL_SHA256)

    with tempfile.TemporaryDirectory(prefix="apk-size-") as tmp:
        tmp = Path(tmp)
        with zipfile.ZipFile(diffuse_zip) as archive:
            archive.extractall(tmp)
        diffuse = tmp / f"diffuse-{DIFFUSE_VERSION}" / "bin" / "diffuse"
        diffuse_text = run(["sh", diffuse, "diff", args.base_apk, args.pr_apk])

        keystore = make_keystore(tmp)
        base_download = download_size(bundletool, args.base_aab, tmp / "base.apks", keystore)
        pr_download = download_size(bundletool, args.pr_aab, tmp / "pr.apks", keystore)

    base_methods, pr_methods = method_counts(diffuse_text)
    rows = [
        ("APK", args.base_apk.stat().st_size, args.pr_apk.stat().st_size, format_size),
        ("Play download, min", base_download[0], pr_download[0], format_size),
        ("Play download, max", base_download[1], pr_download[1], format_size),
        ("dex in the APK, compressed", dex_size(args.base_apk), dex_size(args.pr_apk), format_size),
        ("Methods", base_methods, pr_methods, format_count),
    ]
    print(report(args.base_label, args.pr_label, rows, diffuse_text))


def fetch(url, sha256):
    """Downloads url into TOOLS_DIR once, and checks its SHA-256 on every run."""
    path = TOOLS_DIR / url.rsplit("/", 1)[1]
    if not path.exists():
        TOOLS_DIR.mkdir(parents=True, exist_ok=True)
        partial = path.with_name(path.name + ".part")
        run(["curl", "--fail", "--silent", "--show-error", "--location", "--retry", "3",
             "--output", partial, url])
        check_sha256(partial, sha256)
        partial.rename(path)
    else:
        check_sha256(path, sha256)
    return path


def check_sha256(path, expected):
    actual = hashlib.sha256(path.read_bytes()).hexdigest()
    if actual != expected:
        path.unlink()
        sys.exit(f"{path.name}: SHA-256 is {actual}, expected {expected}. Deleted it.")


def make_keystore(directory):
    """Creates a throwaway signing key, so both builds are signed alike on every machine.

    Without --ks, bundletool signs with ~/.android/debug.keystore, or leaves the APKs unsigned
    when there is none, as on a runner that builds only release. A signature adds a few KB,
    as Play's own signing does.
    """
    keystore = directory / "size.jks"
    run([java_tool("keytool"), "-genkeypair", "-noprompt",
         "-keystore", keystore, "-storetype", "PKCS12", "-storepass", KEYSTORE_PASSWORD,
         "-alias", KEY_ALIAS, "-keyalg", "RSA", "-keysize", "2048", "-validity", "1",
         "-dname", "CN=apk-size-report"])
    return keystore


def download_size(bundletool, aab, apks, keystore):
    """Returns bundletool's (MIN, MAX) estimate of the Play download, in bytes."""
    java = java_tool("java")
    run([java, "-jar", bundletool, "build-apks", f"--bundle={aab}", f"--output={apks}",
         f"--ks={keystore}", f"--ks-pass=pass:{KEYSTORE_PASSWORD}", f"--ks-key-alias={KEY_ALIAS}"])
    output = run([java, "-jar", bundletool, "get-size", "total", f"--apks={apks}"])
    header, values = output.strip().splitlines()[-2:]
    if header != "MIN,MAX":
        sys.exit(f"Unexpected output from bundletool get-size:\n{output}")
    minimum, maximum = values.split(",")
    return int(minimum), int(maximum)


def dex_size(apk):
    with zipfile.ZipFile(apk) as archive:
        return sum(
            entry.compress_size
            for entry in archive.infolist()
            if re.fullmatch(r"classes\d*\.dex", entry.filename)
        )


def method_counts(diffuse_text):
    """Reads the method counts from the row of diffuse's DEX table."""
    match = re.search(r"^\s*methods\s*│\s*(\d+)\s*│\s*(\d+)\s*│", diffuse_text, re.MULTILINE)
    if match is None:
        sys.exit("Found no method counts in diffuse's output.")
    return int(match[1]), int(match[2])


def report(base_label, pr_label, rows, diffuse_text):
    lines = [
        "### Release size",
        "",
        f"| | {base_label} | {pr_label} | Change |",
        "|:--|--:|--:|--:|",
    ]
    for name, old, new, format_value in rows:
        lines.append(f"| {name} | {format_value(old)} | {format_value(new)} | "
                     f"{format_change(old, new, format_value)} |")
    lines += [
        "",
        "Play download sizes are bundletool's estimates for the device with the smallest and "
        "the largest download. KB and MB are 1024 bytes and 1024 KB, as in diffuse's KiB and MiB.",
        "",
        "",
    ]
    head = "\n".join(lines)

    # A fence longer than any run of backticks in the text, which lists the app's strings.
    fence = "`" * max(3, max((len(run) for run in re.findall(r"`+", diffuse_text)), default=0) + 1)
    summary = f"<details>\n<summary>diffuse {DIFFUSE_VERSION}: APK diff</summary>\n\n{fence}\n"
    end = f"\n{fence}\n\n</details>\n"
    shown = diffuse_text.rstrip("\n")
    note = ""
    budget = MAX_REPORT_CHARS - len(head) - len(summary) - len(end) - 200
    if len(shown) > budget:
        print(diffuse_text, file=sys.stderr)
        total_lines = shown.count("\n") + 1
        shown = shown[:shown.rfind("\n", 0, budget)]
        shown_lines = shown.count("\n") + 1
        note = (f"\nCut to fit a PR comment: {shown_lines} of {total_lines} lines shown. "
                "The full output is in the log of the step that wrote this report.\n")
    return head + summary + shown + end + note


def format_size(size):
    if abs(size) >= 1024 * 1024:
        return f"{size / 1024 / 1024:.2f} MB"
    if abs(size) >= 1024:
        return f"{size / 1024:.1f} KB"
    # Only changes are this small. In KB, a change of a few bytes would read -0.0 KB.
    return f"{size} B"


def format_count(count):
    return f"{count:,}"


def format_change(old, new, format_value):
    delta = new - old
    if delta == 0:
        return "no change"
    sign = "+" if delta > 0 else "-"
    percent = abs(delta) / old * 100
    percent_text = f"{percent:.1f}%" if percent >= 0.05 else "<0.1%"
    return f"{sign}{format_value(abs(delta))} ({sign}{percent_text})"


def java_tool(name):
    java_home = os.environ.get("JAVA_HOME")
    return str(Path(java_home, "bin", name)) if java_home else name


def run(command):
    """Runs command and returns its stdout. Its stderr, where the tools warn, goes to ours."""
    command = [str(part) for part in command]
    result = subprocess.run(command, stdout=subprocess.PIPE, encoding="utf-8")
    if result.returncode != 0:
        sys.exit(f"Exit code {result.returncode} from: {' '.join(command)}\n{result.stdout}")
    return result.stdout


if __name__ == "__main__":
    main()
