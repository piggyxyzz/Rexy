#!/usr/bin/env python3
"""Capture full-display PNGs from Rexy's isolated Compose test host."""
import argparse
import datetime
import os
from pathlib import Path
import re
import struct
import subprocess
import sys

sys.dont_write_bytecode = True
from performance.device_baseline import APP, APP_APK, TEST, TEST_APK, verify


def main():
    os.chdir(Path(__file__).resolve().parents[1])
    screens = Path("app/src/androidTest/assets/screens.txt").read_text().splitlines()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default=os.getenv("ANDROID_SERIAL"))
    parser.add_argument("--theme", choices=["light", "dark"])
    parser.add_argument("--list", action="store_true")
    parser.add_argument("screens", nargs="*")
    args = parser.parse_args()
    if args.list:
        print(*screens, sep="\n")
        return
    selected = list(dict.fromkeys(args.screens or screens))
    if not selected or not set(selected) <= set(screens) or not all(re.fullmatch(r"\d\d-[a-z-]+", s) for s in selected):
        parser.error("Use the numbered names from --list")
    themes = [args.theme] if args.theme else ["light", "dark"]
    sdk = os.getenv("ANDROID_HOME", os.getenv("ANDROID_SDK_ROOT", ""))
    if Path("local.properties").exists():
        sdk = next((s[8:] for s in Path("local.properties").read_text().splitlines() if s.startswith("sdk.dir=")), sdk)
    subprocess.run(["./gradlew", ":app:assembleInstrumented", ":app:assembleInstrumentedAndroidTest"], check=True)
    verify(Path(sdk), performance=False)
    serial = args.serial or subprocess.check_output(["adb", "get-serialno"], text=True).strip()

    def adb(*command):
        return subprocess.check_output(["adb", "-s", serial, *command])

    size = adb("shell", "wm", "size").decode().strip()
    if not re.fullmatch(r"Physical size: \d+x\d+", size):
        raise RuntimeError(f"Expected native display size, got {size}")
    dimensions = tuple(map(int, size.split()[-1].split("x")))
    user = adb("shell", "am", "get-current-user").strip().decode()
    if not user.isdecimal():
        raise RuntimeError("Could not identify Android user")
    output = Path("captures").resolve() / datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    output.mkdir(parents=True)
    print(output, flush=True)
    for apk in (APP_APK, TEST_APK):
        print(adb("install", "-r", "--user", user, str(apk)).decode().strip())
    if adb("shell", "pm", "clear", "--user", user, APP).strip() != b"Success":
        raise RuntimeError("Could not initialize isolated fixtures")
    print(f"Capturing {len(selected)} views in {', '.join(themes)} on {serial} at {size.split()[-1]}. "
          "Allow several minutes for a full run.", flush=True)
    result = adb("shell", "am", "instrument", "--user", user, "-w", "-e", "class",
                 "com.rex.rexy.ScreenshotTest", "-e", "screens", ",".join(selected),
                 "-e", "themes", ",".join(themes), TEST + "/com.rex.rexy.IsolatedInstrumentationRunner").decode()
    print(result, flush=True)
    missing = []
    for theme in themes:
        (output / theme).mkdir()
        for name in selected:
            filename = f"{theme}/{name}.png"
            data = adb("exec-out", "cat", f"/storage/emulated/{user}/Android/data/{APP}/files/{filename}")
            if (len(data) < 32 or not data.startswith(b"\x89PNG\r\n\x1a\n") or not data.endswith(b"IEND\xaeB`\x82")
                    or struct.unpack(">II", data[16:24]) != dimensions):
                missing.append(filename)
                continue
            (output / filename).write_bytes(data)
    print(f"{len(list(output.glob('*/*.png')))} screenshots in {output}")
    if missing or "OK (1 test)" not in result:
        raise SystemExit(f"Capture incomplete. Missing {missing}")


if __name__ == "__main__":
    main()
