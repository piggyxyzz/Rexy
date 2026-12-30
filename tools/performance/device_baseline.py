#!/usr/bin/env python3
"""Verify Rexy's isolated artifacts and optionally sample empty-library launches."""
import argparse
import csv
import re
import subprocess
import time
from pathlib import Path
from xml.etree import ElementTree as ET

APP = "com.rex.rexy.instrumented"
TEST = APP + ".test"
BUILD = Path("app/build")
APP_APK = BUILD / "outputs/apk/instrumented/app-instrumented.apk"
TEST_APK = BUILD / "outputs/apk/androidTest/instrumented/app-instrumented-androidTest.apk"
ANDROID = "{http://schemas.android.com/apk/res/android}"


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def verify(sdk, *, performance=True):
    aapt = sdk / "build-tools/36.0.0/aapt"
    for apk, expected in [(APP_APK, APP), (TEST_APK, TEST)]:
        badging = command(aapt, "dump", "badging", str(apk))
        if not badging.splitlines()[0].startswith(f"package: name='{expected}' "):
            raise RuntimeError(f"Unexpected application ID in {apk}")
        if performance and expected == APP and "application-debuggable" in badging:
            raise RuntimeError("Build the isolated app with -PrexyPerformanceBaseline")
    packaged = BUILD / "intermediates/packaged_manifests"
    app = ET.parse(packaged / "instrumented/processInstrumentedManifestForPackage/AndroidManifest.xml").getroot()
    test = ET.parse(packaged / "instrumentedAndroidTest/processInstrumentedAndroidTestManifest/AndroidManifest.xml").getroot()
    runner = test.find("instrumentation")
    if (app.get("package") != APP or app.find("application").get(ANDROID + "allowBackup") != "false"
            or test.get("package") != TEST or runner.get(ANDROID + "targetPackage") != APP
            or runner.get(ANDROID + "name") != "com.rex.rexy.IsolatedInstrumentationRunner"):
        raise RuntimeError("Unexpected isolation manifest")
    print(f"Verified {APP}, {TEST}, the runner target, and disabled Android backup.")


def startup(sdk, serial, output, samples):
    def adb(*args):
        return command(sdk / "platform-tools/adb", "-s", serial, *args)

    print(adb("install", "-r", str(APP_APK)))
    print(adb("shell", "cmd", "package", "compile", "-m", "speed", "-f", APP))
    activity = APP + "/com.rex.rexy.MainActivity"
    try:
        with output.open("w", newline="") as stream:
            writer = csv.writer(stream)
            writer.writerow(["sample", "requested", "observed", "total_ms", "wait_ms", "pid"])
            for sample in range(1, samples + 1):
                adb("shell", "am", "force-stop", APP)
                cold_pid = None
                for expected in ("COLD", "WARM"):
                    # FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK
                    result = adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", activity)
                    fields = dict(re.findall(r"^(\w+):\s*(.+)$", result, re.M))
                    if fields.get("Status") != "ok" or fields.get("LaunchState") != expected:
                        raise RuntimeError(result)
                    pid = adb("shell", "pidof", APP)
                    if expected == "COLD":
                        cold_pid = pid
                    elif pid != cold_pid:
                        raise RuntimeError("The process changed during the warm launch")
                    writer.writerow([sample, expected, fields.get("LaunchState"), fields.get("TotalTime"),
                                     fields.get("WaitTime"), pid])
                    print(sample, expected, fields.get("LaunchState"), fields.get("TotalTime"), pid)
                    time.sleep(1)
    finally:
        adb("shell", "am", "force-stop", APP)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--serial", help="If supplied, install only the verified isolated app and sample launches")
    parser.add_argument("--output", type=Path, default=Path("/tmp/rexy-baseline-startup.csv"))
    parser.add_argument("--samples", type=int, default=7)
    args = parser.parse_args()
    verify(args.sdk)
    if args.serial:
        startup(args.sdk, args.serial, args.output, args.samples)


if __name__ == "__main__":
    main()
