#!/usr/bin/env python3
"""Turn a Gradle log into GitHub Actions annotations.

GitHub only exposes the workflow log through a signed URL that the build environment cannot
reach, but the annotations are returned by the public REST API. This script therefore converts
the compiler errors and the failing test cases of a Gradle log into `::error::` annotations so
that they can be read back without downloading the log.
"""

from __future__ import annotations

import re
import sys

MAX_ANNOTATIONS = 60
REPO_MARKERS = ("/home/runner/work/", "/Users/runner/work/")

COMPILER_ERROR = re.compile(r"^e:\s+(?:file://)?(.+?):(\d+):(\d+)\s+(.*)$")
COMPILER_ERROR_NO_POS = re.compile(r"^e:\s+(?:file://)?(.+?)\s*[-:]?\s+(.*)$")
TEST_FAILURE = re.compile(r"^(.*?)\s+>\s+(.*?)\s+FAILED\s*$")
FAILED_MARKER = re.compile(r"(FAILED|BUILD FAILED|There were failing tests|Execution failed for task)")


def relative_path(path: str) -> str:
    for marker in REPO_MARKERS:
        index = path.find(marker)
        if index >= 0:
            remainder = path[index + len(marker):]
            return remainder.split("/", 1)[1] if "/" in remainder else remainder
    return path


def emit(message: str, path: str | None = None, line: int | None = None) -> None:
    message = message.replace("\r", " ").replace("\n", " ").strip()
    if not message:
        return
    if len(message) > 900:
        message = message[:900] + "…"
    if path and line:
        print(f"::error file={path},line={line}::{message}")
    else:
        print(f"::error::{message}")


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: emit_gradle_annotations.py <log-file> [...]")
        return 2

    emitted = 0
    for log_file in sys.argv[1:]:
        try:
            with open(log_file, "r", encoding="utf-8", errors="replace") as handle:
                lines = handle.readlines()
        except OSError:
            continue

        for line in lines:
            line = line.rstrip("\n")
            if not line:
                continue

            match = COMPILER_ERROR.match(line)
            if match:
                path, row, column, message = match.groups()
                emit(f"{message} (column {column})", relative_path(path), int(row))
                emitted += 1
                if emitted >= MAX_ANNOTATIONS:
                    print("::error::More errors were suppressed; see the full build log.")
                    return 0
                continue

            match = TEST_FAILURE.match(line.strip())
            if match:
                suite, test = match.groups()
                emit(f"Test failed: {test} [{suite.strip()}]")
                emitted += 1
                if emitted >= MAX_ANNOTATIONS:
                    print("::error::More errors were suppressed; see the full build log.")
                    return 0
                continue

            if FAILED_MARKER.search(line) and "FAILURE" not in line:
                if line.strip().startswith("*") or line.strip().startswith(">"):
                    emit(line.strip().lstrip("*> ").strip())
                    emitted += 1
                    if emitted >= MAX_ANNOTATIONS:
                        print("::error::More errors were suppressed; see the full build log.")
                        return 0

    if emitted == 0:
        print("::error::The Gradle build failed but no compiler error could be extracted from the log.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
