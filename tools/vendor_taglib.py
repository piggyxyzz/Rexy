#!/usr/bin/env python3
"""Recreate the sources in third_party/taglib from the pinned Git objects."""

import argparse
from pathlib import Path
import re
import subprocess
import tempfile

WRAPPER = "957fd7c2794457a14c1484fa3e3b58382aca4202"
TAGLIB = "78298769de7485850613b0589d70503b8a8fc81c"
UTFCPP = "df857efc5bbc2aa84012d865f7d7e9cccdc08562"
MODULE = Path(__file__).resolve().parents[1] / "third_party/taglib"


def export(repository, revision, destination, *paths):
    destination.mkdir(parents=True, exist_ok=True)
    archive = subprocess.check_output(["git", "-C", repository, "archive", revision, *paths])
    subprocess.run(["tar", "-xf", "-", "-C", destination], input=archive, check=True)


def elect_gpl(files):
    replacements = {
        "under the terms of the GNU Lesser General Public License version":
            "under the terms of the GNU General Public License version",
        "2.1 as published by the Free Software Foundation.":
            "3 as published by the Free Software Foundation.",
        "Lesser General Public License for more details.":
            "General Public License for more details.",
        "You should have received a copy of the GNU Lesser General Public":
            "You should have received a copy of the GNU General Public",
    }
    for file in files:
        original = file.read_bytes()
        if b"GNU Lesser General Public License version" not in original:
            continue
        revised = original
        for old, new in replacements.items():
            pattern = rb"(?m)^( \* +[^\n]*?)" + re.escape(old.encode()) + rb"( +)\*$"
            revised, count = re.subn(
                pattern,
                lambda match: match[1] + new.encode() + match[2] + b" " * (len(old) - len(new)) + b"*",
                revised,
            )
            if count != 1:
                raise ValueError(f"Unexpected LGPL notice in {file}")
        file.write_bytes(revised)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository", help="Git repository containing all three pinned commits")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--output", type=Path, help="export into an empty directory")
    mode.add_argument("--check", action="store_true", help="compare the checked-in sources with a fresh export")
    arguments = parser.parse_args()
    if arguments.output and arguments.output.exists() and any(arguments.output.iterdir()):
        parser.error("--output must be an empty directory")

    with tempfile.TemporaryDirectory() as temp:
        output = arguments.output if arguments.output else Path(temp)
        export(arguments.repository, WRAPPER, output, "LICENSE", "consumer-rules.pro",
               "src/main/AndroidManifest.xml", "src/main/java", "src/main/cpp/CMakeLists.txt",
               "src/main/cpp/fileref_ext.cpp", "src/main/cpp/fileref_ext.h",
               "src/main/cpp/taglib.cpp", "src/main/cpp/utils.h")
        native = output / "src/main/cpp"
        taglib = native / "taglib"
        export(arguments.repository, TAGLIB, taglib, "AUTHORS", "README.md", "COPYING.LGPL", "COPYING.MPL",
               "CMakeLists.txt", "ConfigureChecks.cmake", "Doxyfile.cmake", "cmake", "cmake_uninstall.cmake.in",
               "config.h.cmake", "taglib-config.cmake", "taglib-config.cmake.in", "taglib-config.cmd.cmake",
               "taglib.pc.cmake", "taglib",
               # The standalone specification has no verified redistribution grant.
               ":(exclude)taglib/ape/ape-tag-format.txt")
        export(arguments.repository, UTFCPP, taglib / "3rdparty/utfcpp", "LICENSE", "source")
        elect_gpl([*native.glob("fileref_ext.*"), *(p for p in (taglib / "taglib").rglob("*") if p.is_file())])
        subprocess.run(["patch", "--batch", "-p1", "-i", MODULE / "android-build.patch"], cwd=output, check=True)
        if arguments.check:
            for path in ("src", "LICENSE", "consumer-rules.pro"):
                subprocess.run(["diff", "-qr", output / path, MODULE / path], check=True)


if __name__ == "__main__":
    main()
