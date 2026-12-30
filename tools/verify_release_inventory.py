#!/usr/bin/env python3
"""Compare an unsigned release with Rexy's reviewed dependency and notice inventory."""

import argparse
import ast
import csv
import hashlib
import re
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.request import urlopen
from xml.etree import ElementTree
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
INVENTORY = ROOT / "docs/licensing"
CENTRAL = "https://repo.maven.apache.org/maven2/"
GOOGLE = "https://dl.google.com/dl/android/maven2/"
EMPTY_MARKER = "com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava"


def check_digest(data, expected, label):
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError(f"SHA-256 mismatch for {label}")


def maven_root(repository, coordinate):
    group, artifact, version = coordinate.split(":")
    return f"{repository}{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}"


def check_inventory_row(row):
    coordinate = row["coordinate"]
    kind = row["artifact_type"]
    binary = kind in ("aar", "jar")
    if (not binary and kind != "metadata") or binary != bool(row["artifact_sha256"]):
        raise ValueError(f"Inconsistent artifact type or digest for {coordinate}")
    needs_sources = binary and coordinate != EMPTY_MARKER
    source = row["pom_url"].removesuffix(".pom") + "-sources.jar" if needs_sources else ""
    if row["sources_url"] != source or bool(row["sources_sha256"]) != needs_sources:
        raise ValueError(f"Review source archive coverage for {coordinate}")
    if bool(row["license_parent"]) != bool(row["license_parent_sha256"]):
        raise ValueError(f"Incomplete license parent for {coordinate}")
    if row["pom_license"] != "Apache-2.0" or not row["pom_sha256"]:
        raise ValueError(f"Review POM declaration for {coordinate}")
    for field in ("pom_sha256", "artifact_sha256", "license_parent_sha256", "sources_sha256"):
        if row[field] and not re.fullmatch(r"[0-9a-f]{64}", row[field]):
            raise ValueError(f"Invalid {field} for {coordinate}")


def check_resolution(report, rows):
    # AGP writes protobuf text. Binary digest bytes use C-style escapes.
    text = report.read_text()
    direct = set(map(int, re.findall(r"^\s*dependency_index: (\d+)$", text, re.M)))
    repositories = re.findall(r'url: "([^"]+)"', text)
    resolved = {}
    for index, block in enumerate(re.findall(r"^library \{(.*?)^\}", text, re.M | re.S)):
        parts = re.findall(r'(?:groupId|artifactId|version): "([^"]+)"', block)
        digest = re.search(r'sha256: "(.*)"', block)
        coordinate = ":".join(parts)
        if len(parts) != 3 or coordinate in resolved:
            raise ValueError(f"Unrecognized or duplicate SDK entry at index {index}")
        repo_index = re.search(r"value: (\d+)", block)
        repository = repositories[int(repo_index[1]) if repo_index else 0]
        resolved[coordinate] = (
            "direct" if index in direct else "transitive",
            ast.literal_eval('b"' + digest[1] + '"').hex() if digest else "",
            maven_root(repository, coordinate) + ".pom",
        )
    for row in rows:
        check_inventory_row(row)
    expected = {r["coordinate"]: (r["scope"], r["artifact_sha256"], r["pom_url"]) for r in rows}
    if not rows or len(expected) != len(rows):
        raise ValueError("Empty inventory or duplicate coordinates")
    changed = sorted(k for k in resolved.keys() | expected.keys() if resolved.get(k) != expected.get(k))
    if changed:
        raise ValueError(f"Review changed release components: {', '.join(changed)}")
    print(f"Matched {len(rows)} Maven components, scopes and available artifact digests.")


def check_package(path):
    native = {}
    for line in (INVENTORY / "native-1.0.sha256").read_text().splitlines():
        digest, name = line.split()
        if name in native:
            raise ValueError(f"Duplicate native library in inventory: {name}")
        native[name] = digest
    if not native:
        raise ValueError("Empty native inventory")
    with ZipFile(path) as apk:
        if sorted(n for n in apk.namelist() if n.endswith(".so")) != sorted(native):
            raise ValueError("Native library list changed")
        for name, digest in native.items():
            check_digest(apk.read(name), digest, name)
        notices = list((ROOT / "app/src/main/assets/licenses").glob("*.txt"))
        if not notices or sorted(n for n in apk.namelist() if n.startswith("assets/licenses/")) != sorted(
                "assets/licenses/" + notice.name for notice in notices):
            raise ValueError("Packaged license file list differs from source")
        for notice in notices:
            if apk.read("assets/licenses/" + notice.name) != notice.read_bytes():
                raise ValueError(f"Packaged notice differs: {notice.name}")
    print(f"Matched {len(native)} native binaries and {len(notices)} bundled license files.")


def fetch(url, digest):
    if not url.startswith((CENTRAL, GOOGLE)):
        raise ValueError(f"Unexpected Maven repository: {url}")
    with urlopen(url, timeout=45) as response:
        data = response.read()
    check_digest(data, digest, url)
    return data


def check_upstream(row):
    pom_url = row["pom_url"]
    root = pom_url.removesuffix(".pom")
    pom = ElementTree.fromstring(fetch(pom_url, row["pom_sha256"]))
    if row["license_parent"]:
        parent = pom.find("{*}parent")
        inherited = ":".join(parent.findtext("{*}" + tag) for tag in ("groupId", "artifactId", "version"))
        if inherited != row["license_parent"] or pom.find("{*}licenses") is not None:
            raise ValueError(f"License inheritance changed for {pom_url}")
        url = maven_root(CENTRAL, inherited) + ".pom"
        pom = ElementTree.fromstring(fetch(url, row["license_parent_sha256"]))
    licenses = pom.findall("{*}licenses/{*}license")
    # Only the declaration reviewed for 1.0 is recognized. New terms need review.
    if (len(licenses) != 1 or
            licenses[0].findtext("{*}url") not in (
                "http://www.apache.org/licenses/LICENSE-2.0.txt",
                "https://www.apache.org/licenses/LICENSE-2.0.txt")):
        raise ValueError(f"Review the license declaration for {pom_url}")
    if row["artifact_sha256"]:
        fetch(root + "." + row["artifact_type"], row["artifact_sha256"])
    if row["sources_url"]:
        fetch(row["sources_url"], row["sources_sha256"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--build-dir", type=Path, default=ROOT / "app/build")
    parser.add_argument("--upstream", action="store_true", help="Also check Google Maven and Maven Central")
    args = parser.parse_args()
    with (INVENTORY / "release-1.0.csv").open(newline="") as stream:
        rows = list(csv.DictReader(stream))
    outputs = args.build_dir / "outputs"
    check_resolution(outputs / "sdk-dependencies/release/sdkDependencies.txt", rows)
    check_package(outputs / "apk/release/app-release-unsigned.apk")
    if args.upstream:
        with ThreadPoolExecutor(max_workers=4) as pool:
            list(pool.map(check_upstream, rows))
        print("Matched published POM declarations, binaries and listed source archives.")


if __name__ == "__main__":
    main()
