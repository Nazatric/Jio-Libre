#!/usr/bin/env python3
"""Validate the upstream `stb-enhance` assets against the hashes pinned in the app.

The JioEnhance Mobile app downloads these binaries at run time (they are not bundled, because the
upstream project does not grant redistribution rights). This script runs in CI so that a change of
an upstream binary is noticed early instead of surprising a user at download time.

The script never fails the build because of a single hash mismatch - it reports the mismatch so a
maintainer can review it - but it does fail when no asset could be downloaded at all, which means
the upstream layout or the network path changed.
"""

from __future__ import annotations

import hashlib
import json
import os
import sys
import urllib.error
import urllib.request

BASE_URL = "https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main"

# path -> (sha256, expected size in bytes or None)
ASSETS = {
    "apks/MonetLauncher.apk": (
        "afc34a7002fd8a2e79078b84fbe8b3c73b9f19753cdded27b2401c9ea8819214",
        18836494,
    ),
    "apks/SmartRemoteService.apk": (
        "ff84f11af3161a4ab491e1055a1e0d22e57ada01f4814be6ec49bde8b8173df0",
        42551184,
    ),
    "apks/jio_sso_base.apk": (
        "c109e457d479c89fd1914c6ed484c383dd08f3bfc270efa127269fdb1f4d89fa",
        16914499,
    ),
    "apks/voiceassist_base.apk": (
        "448c98f097904e2fc3929b4fb2bc371f8dc837b995772d9b00b79f7920f340e7",
        46701593,
    ),
    "apks/CastDiscoverySwitch.apk": (
        "7fa78666858d6eb96155c97226dde33063e52d11cc2d12eaa728ecc53ba9da3a",
        129325,
    ),
    "apks/AdGuardDNS.apk": (
        "dc4e9532c07628b35dc883cf38d9f5d2e232bf074b3b8408bae904c82205e029",
        95737,
    ),
    "apks/smarttube.apk": (
        "f90eea37b474f848ba37e8bfc37df5ab31517aa41e12d0d38e185e62378488b8",
        25569109,
    ),
    "apks/JTV-v2.0-beta.34.apk": (
        "39ac7997ac79b5fc4e5b2e93c049a9302b2cee0600656cccbecac8a683f9de9c",
        3583315,
    ),
    "apks/castle.apk": (
        "ec212a549ead5d5c2071febec9b02bfb605c42e2be3d3efa46d6a9a2455e1fa4",
        15236949,
    ),
    "apks/Shizuku.apk": (
        "6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f",
        2571773,
    ),
    "apks/AuroraStore.apk": (
        "fd9c75d90d0f4a7c132b9b4a5a2cf1992a45e03b8d8ff988b7dcfbc0db2c4d11",
        9360088,
    ),
    "apks/AnExplorer.apk": (
        "3b16bb964b4e177132ac6ec68d2c85ec7a9a335da641ecf83e71e6d4072e8bba",
        2751345,
    ),
    "apks/MyJio.apk": (
        "39be4497af5de11a556162e26c3f72ddd1ff641a1f18fdfa05744f28ad627c24",
        12361332,
    ),
    "apks/JioTVPlus.apk": (
        "ba275f6fc519e9de83cec56d24d26088598ab5c58efba5509fed07855a7ac896",
        35451887,
    ),
    "apks/JioHotstar.apk": (
        "fa719b38078ab81df5ce075b5590211d9814702de56bd7b57cba78f95ed78202",
        62078136,
    ),
    "apks/JioSaavn.apk": (
        "9beac515637b51dc1862c498d09cbb8e8105bd3f2451c504c892493f5809889e",
        13479645,
    ),
    "input_helper.dex": (
        "10e44ad452864d85bb2ea60b2870e91afc405744d24b4a6d2f3283290c00e43c",
        5204,
    ),
    "monet_backup.ab": (
        "23e17ccdaea6db75196eac57687b2eea75e45750c5e92b85205dd2a693efe982",
        4067,
    ),
}

LFS_POINTER_PREFIX = b"version https://git-lfs.github.com/spec/v1"


def download(url: str, timeout: int = 120) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "JioEnhance-Mobile-CI"})
    with urllib.request.urlopen(request, timeout=timeout) as response:  # noqa: S310
        return response.read()


def main() -> int:
    results = []
    downloaded = 0
    mismatches = []

    for path, (expected_sha, expected_size) in ASSETS.items():
        url = f"{BASE_URL}/{path}"
        entry = {"path": path, "url": url, "status": "unknown"}
        try:
            payload = download(url)
        except (urllib.error.URLError, OSError, TimeoutError) as error:
            entry["status"] = "unreachable"
            entry["detail"] = str(error)
            results.append(entry)
            print(f"::warning::{path} could not be downloaded: {error}")
            continue

        if payload.startswith(LFS_POINTER_PREFIX):
            entry["status"] = "git-lfs-pointer"
            results.append(entry)
            print(f"::warning::{path} is served as a Git LFS pointer, not as a binary")
            continue

        downloaded += 1
        actual_sha = hashlib.sha256(payload).hexdigest()
        entry["sha256"] = actual_sha
        entry["size"] = len(payload)
        if actual_sha == expected_sha:
            entry["status"] = "ok"
            print(f"{path}: SHA-256 matches ({actual_sha[:16]}…, {len(payload)} bytes)")
        else:
            entry["status"] = "hash-mismatch"
            entry["expected_sha256"] = expected_sha
            mismatches.append(path)
            print(
                f"::warning::{path} changed upstream "
                f"(expected {expected_sha}, got {actual_sha}). "
                "Update the pinned hash in StbModels.kt after reviewing the new binary."
            )
        if expected_size is not None and len(payload) != expected_size:
            entry["size_mismatch"] = expected_size
            print(f"::warning::{path} size differs from the pinned size ({len(payload)} vs {expected_size})")
        results.append(entry)

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as summary:
            summary.write("### Upstream asset validation\n\n")
            summary.write("| Asset | Status | SHA-256 (first 16) | Size |\n")
            summary.write("| --- | --- | --- | --- |\n")
            for entry in results:
                sha = entry.get("sha256", "-")[:16]
                size = entry.get("size", "-")
                summary.write(f"| {entry['path']} | {entry['status']} | {sha} | {size} |\n")
            summary.write("\n")

    with open("upstream-asset-report.json", "w", encoding="utf-8") as report:
        json.dump(results, report, indent=2)

    if downloaded == 0:
        print("::error::None of the upstream assets could be downloaded.")
        return 1
    if mismatches:
        print(f"::notice::{len(mismatches)} upstream asset(s) differ from the pinned hashes.")
    print(f"Validated {downloaded} upstream asset(s).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
