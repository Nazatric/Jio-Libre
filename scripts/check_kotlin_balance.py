#!/usr/bin/env python3
"""A quick balance check for the Kotlin sources.

The build is the real compiler, but every round trip through the continuous
integration costs minutes. This script strips the strings and the comments of
every Kotlin file and checks that the parentheses and the braces are balanced.
It catches the kind of editing mistake that would otherwise only show up as a
syntax error in the build log.

    python3 scripts/check_kotlin_balance.py app/src
"""

from __future__ import annotations

import sys
from pathlib import Path


def strip_code(source: str) -> str:
    """Removes the strings, the character literals and the comments."""
    out: list[str] = []
    index = 0
    size = len(source)
    while index < size:
        char = source[index]
        if char == '"':
            if source.startswith('"""', index):
                end = source.find('"""', index + 3)
                index = (end + 3) if end != -1 else size
                continue
            index += 1
            while index < size and source[index] != '"':
                if source[index] == "\\":
                    index += 1
                index += 1
            index += 1
            continue
        if char == "'":
            index += 1
            while index < size and source[index] != "'":
                if source[index] == "\\":
                    index += 1
                index += 1
            index += 1
            continue
        if source.startswith("//", index):
            end = source.find("\n", index)
            index = end if end != -1 else size
            continue
        if source.startswith("/*", index):
            end = source.find("*/", index + 2)
            index = (end + 2) if end != -1 else size
            continue
        out.append(char)
        index += 1
    return "".join(out)


def balance(source: str) -> tuple[int, int]:
    code = strip_code(source)
    parentheses = 0
    braces = 0
    for char in code:
        if char == "(":
            parentheses += 1
        elif char == ")":
            parentheses -= 1
        elif char == "{":
            braces += 1
        elif char == "}":
            braces -= 1
    return parentheses, braces


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "app/src")
    problems = 0
    for path in sorted(root.rglob("*.kt")):
        parentheses, braces = balance(path.read_text(encoding="utf-8", errors="replace"))
        if parentheses != 0 or braces != 0:
            problems += 1
            print(
                f"{path}: unbalanced (parentheses {parentheses:+d}, braces {braces:+d})",
            )
    if problems:
        print(f"\n{problems} file(s) are not balanced.")
        return 1
    print("Every Kotlin file has balanced parentheses and braces.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
