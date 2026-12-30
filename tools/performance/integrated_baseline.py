#!/usr/bin/env python3
"""Run the Phase 7.4 journeys in a disposable, foreground Android user."""
import argparse
import re
import subprocess
import sys
import time
from pathlib import Path

from device_baseline import APP, APP_APK, TEST, TEST_APK, verify

RUNNER = TEST + "/com.rex.rexy.IsolatedInstrumentationRunner"
JOURNEY = "com.rex.rexy.benchmark.IntegratedAppBaselineTest#fullAppJourneys"
SIZES = (100, 1000, 5000, 10000, 25000, 50000)


def run(args):
    verify(args.sdk)
    adb = [str(args.sdk / "platform-tools/adb"), "-s", args.serial]
    user = str(args.user)

    def command(*parts):
        return subprocess.check_output([*adb, *parts], text=True).strip()

    def verify_user():
        if args.user <= 0 or command("shell", "am", "get-current-user") != user:
            raise RuntimeError("Switch to the disposable secondary user before running this suite.")
        users = command("shell", "pm", "list", "users")
        if not re.search(r"UserInfo\{" + user + r":RexyPhase74:[^}]+\}", users):
            raise RuntimeError("The secondary user must be named RexyPhase74.")

    verify_user()
    for apk in (APP_APK, TEST_APK):
        print(command("install", "--user", user, "-r", str(apk)), flush=True)
    print(command("shell", "cmd", "package", "compile", "-m", "speed", "-f", APP), flush=True)

    args.output.mkdir(parents=True, exist_ok=True)
    for count in args.counts:
        verify_user()
        prefix = args.output / f"{count}-{args.appearance.lower()}"
        cleared = command("shell", "pm", "clear", "--user", user, APP)
        if cleared != "Success":
            raise RuntimeError(cleared)
        command("shell", "pm", "grant", "--user", user, APP, "android.permission.READ_MEDIA_AUDIO")
        temperature = command("shell", "dumpsys", "battery")
        invocation = [
            "shell", "am", "instrument", "--user", user, "-w", "-r",
            "-e", "class", JOURNEY,
            "-e", "baselineSizes", str(count),
            "-e", "integratedAppearance", args.appearance,
            "-e", "integratedSoakSeconds", str(args.soak),
            "-e", "integratedBackgroundSeconds", str(args.background),
            "-e", "integratedStacks", str(args.stacks).lower(),
            "-e", "queueOnly", str(args.queue_only).lower(),
            "-e", "queueProfile", str(args.queue_profile).lower(),
            RUNNER,
        ]
        with (prefix.with_suffix(".runner.txt").open("w") as stream,
              prefix.with_suffix(".samples.txt").open("w") as samples):
            stream.write(temperature + "\n")
            stream.flush()
            collector = subprocess.Popen(
                [*adb, "logcat", "-T", "1", "-v", "threadtime", "RexyBaseline:I", "*:S"],
                stdout=samples, stderr=stream,
            )
            try:
                with subprocess.Popen([*adb, *invocation], text=True, stdout=subprocess.PIPE,
                                      stderr=subprocess.STDOUT) as process:
                    result = []
                    for line in process.stdout:
                        print(line, end="", flush=True)
                        stream.write(line)
                        stream.flush()
                        result.append(line)
                    exit_code = process.wait()
            finally:
                collector.terminate()
                collector.wait(timeout=10)
        with prefix.with_suffix(".runner.txt").open("a") as stream:
            stream.write("\n" + command("shell", "dumpsys", "battery") + "\n")
        if exit_code != 0 or "OK (1 test)" not in "".join(result):
            raise RuntimeError(f"The {count}-track journey failed. See {prefix}.runner.txt")
        if "integrated_frames" not in prefix.with_suffix(".samples.txt").read_text():
            raise RuntimeError(f"No frame records captured in {prefix}.samples.txt")
        print(f"Saved {count}-track samples to {prefix}.samples.txt", flush=True)
        if count != args.counts[-1]:
            time.sleep(15)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", type=Path, required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--user", type=int, required=True)
    parser.add_argument("--counts", type=int, nargs="+", choices=SIZES, default=[1000, 5000, 10000])
    parser.add_argument("--appearance", choices=["Dark", "Light"], default="Dark")
    parser.add_argument("--soak", type=int, default=60, choices=range(0, 241), metavar="0..240")
    parser.add_argument("--background", type=int, default=0, choices=range(0, 91), metavar="0..90",
                        help="Check uninterrupted playback with the activity stopped, then resume it")
    parser.add_argument("--stacks", action="store_true", help="Run a separate main-thread stack sampling pass")
    parser.add_argument("--queue-only", action="store_true", help="Run the original startup and Songs scroll checkpoints, followed by a playback check")
    parser.add_argument("--queue-profile", action="store_true", help="Record wall and thread CPU time for playback startup internals")
    parser.add_argument("--output", type=Path, required=True)
    try:
        run(parser.parse_args())
    except (subprocess.CalledProcessError, RuntimeError) as failure:
        sys.exit(str(failure))


if __name__ == "__main__":
    main()
