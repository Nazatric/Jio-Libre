#!/usr/bin/env python3
"""Turn a Gradle log into GitHub Actions annotations.

GitHub only exposes the workflow log through a signed URL that the build environment cannot
reach, but the annotations are returned by the public REST API. This script therefore converts
the compiler errors and the failing test cases of a Gradle log into `::error::` annotations so
that they can be read back without downloading the log. The tail of the log is always emitted as
well, because resource and manifest failures are not covered by the compiler error format.
"""

from __future__ import annotations

import re
import sys

MAX_ANNOTATIONS = 50
MAX_MESSAGE_LENGTH = 880
REPO_MARKERS = ("/home/runner/work/", "/Users/runner/work/")

COMPILER_ERROR = re.compile(r"^e:\s+(?:file://)?(.+?):(\d+):(\d+)\s+(.*)$")
COMPILER_ERROR_NO_POS = re.compile(r"^e:\s+(?:file://)?(.+?)\s*[-:]?\s+(.*)$")
TEST_FAILURE = re.compile(r"^(.*?)\s+>\s+(.*?)\s+FAILED\s*$")
TASK_FAILED = re.compile(r"^> Task :(.*?) FAILED\s*$")
AAPT_ERROR = re.compile(r"^(AAPT|error:)\s*(.*)$")
GRADLE_FAILURE = re.compile(r"^>\s+(.*)$")


def relative_path(path: str) -> str:
    for marker in REPO_MARKERS:
        index = path.find(marker)
        if index >= 0:
            remainder = path[index + len(marker):]
            return remainder.split("/", 1)[1] if "/" in remainder else remainder
    return path


def emit(message: str, path: str | None = None, line: int | None = None) -> bool:
    message = message.replace("\r", " ").replace("\n", " ").strip()
    if not message:
        return True
    if len(message) > MAX_MESSAGE_LENGTH:
        message = message[:MAX_MESSAGE_LENGTH] + "…"
    if path and line:
        print(f"::error file={path},line={line}::{message}")
    else:
        print(f"::error::{message}")
    return True


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: emit_gradle_annotations.py <log-file> [...]")
        return 2

    annotations: list[tuple[str, str | None, int | None]] = []
    tail: list[str] = []

    for log_file in sys.argv[1:]:
        try:
            with open(log_file, "r", encoding="utf-8", errors="replace") as handle:
                lines = handle.readlines()
        except OSError:
            continue

        tail = [line.rstrip("\n") for line in lines[-160:]]

        for index, raw in enumerate(lines):
            line = raw.rstrip("\n")
            if not line:
                continue
            stripped = line.strip()

            match = COMPILER_ERROR.match(stripped)
            if match:
                path, row, column, message = match.groups()
                annotations.append((f"{message} (column {column})", relative_path(path), int(row)))
                continue

            match = COMPILER_ERROR_NO_POS.match(stripped)
            if match:
                path, message = match.groups()
                if path.endswith(".kt") or path.endswith(".kts"):
                    annotations.append((message, relative_path(path), None))
                continue

            match = TEST_FAILURE.match(stripped)
            if match:
                suite, test = match.groups()
                details = []
                for follow in lines[index + 1: index + 8]:
                    follow_text = follow.strip()
                    if not follow_text:
                        continue
                    if TEST_FAILURE.match(follow_text) or follow_text.startswith("> Task"):
                        break
                    details.append(follow_text)
                    if len(details) >= 4:
                        break
                message = f"Test failed: {test.strip()} [{suite.strip()}]"
                if details:
                    message += " | " + " / ".join(details)
                annotations.append((message, None, None))
                continue

            match = TASK_FAILED.match(stripped)
            if match:
                annotations.append((f"Gradle task failed: :{match.group(1)}", None, None))
                continue

            match = AAPT_ERROR.match(stripped)
            if match:
                annotations.append((f"{match.group(1)} {match.group(2)}", None, None))
                continue

            if stripped.startswith("* What went wrong") or stripped.startswith("* Try"):
                annotations.append((stripped, None, None))
                continue

            match = GRADLE_FAILURE.match(stripped)
            if match and not stripped.startswith("> Task"):
                detail = match.group(1)
                if detail.strip() and not detail.startswith("A problem occurred"):
                    annotations.append((detail, None, None))

    # Emit the tail of the log in chunks so that nothing is lost.
    chunk_lines: list[str] = []
    chunks: list[str] = []
    for line in tail:
        chunk_lines.append(line)
        if len("\n".join(chunk_lines)) > MAX_MESSAGE_LENGTH:
            chunks.append("\n".join(chunk_lines[:-1]))
            chunk_lines = [chunk_lines[-1]]
    if chunk_lines:
        chunks.append("\n".join(chunk_lines))

    if not annotations:
        annotations.append(("The Gradle build failed but no compiler error could be extracted.", None, None))

    for message, path, line in annotations[:MAX_ANNOTATIONS]:
        emit(message, path, line)

    for chunk in chunks[-12:]:
        emit("Log tail:\n" + chunk)

    return 0


if __name__ == "__main__":
    sys.exit(main())
