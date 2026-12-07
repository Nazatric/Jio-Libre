#!/usr/bin/env python3
"""Turn the JUnit XML reports into GitHub Actions annotations.

Gradle's console output only prints `<exception type> at <file>:<line>` for a
failed test, so the failure message is only available in the XML report. This
script reads the XML reports and emits one `::error::` annotation per failed
test with the message and the first stack frames.
"""

from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

MAX_MESSAGE_LENGTH = 880
MAX_FRAMES = 6


def first_text(element: ET.Element | None) -> str:
    if element is None:
        return ""
    return (element.text or "").strip()


def emit(message: str) -> None:
    message = message.replace("\r", " ").replace("\n", " ").strip()
    if not message:
        return
    if len(message) > MAX_MESSAGE_LENGTH:
        message = message[:MAX_MESSAGE_LENGTH] + "…"
    print(f"::error::{message}")


def report_directory() -> Path:
    if len(sys.argv) > 1:
        return Path(sys.argv[1])
    return Path("app/build/test-results/testDebugUnitTest")


def main() -> int:
    directory = report_directory()
    if not directory.is_dir():
        print(f"::error::No test result directory at {directory}.")
        return 0

    failures = 0
    total = 0
    for report in sorted(directory.glob("*.xml")):
        try:
            tree = ET.parse(report)
        except ET.ParseError as error:
            print(f"::warning::Could not parse {report}: {error}")
            continue
        root = tree.getroot()
        total += int(root.get("tests", "0"))
        for case in root.iter("testcase"):
            for kind in ("failure", "error"):
                node = case.find(kind)
                if node is None:
                    continue
                failures += 1
                name = case.get("name", "?")
                suite = case.get("classname", report.stem)
                message = node.get("message") or first_text(node)
                emit(f"Test failed: {name} [{suite}] | {kind}: {message}")
                text = first_text(node)
                frames = [line for line in text.splitlines() if line.strip().startswith("at ")][:MAX_FRAMES]
                for frame in frames:
                    emit(f"    {frame.strip()}")

    print(f"::notice::{total} test(s) ran, {failures} failure(s) reported.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
