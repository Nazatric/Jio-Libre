#!/usr/bin/env python3
"""Static check for Kotlin imports that clash with each other.

Kotlin refuses two imports that share the same simple name, even when only one of them is
used. A file that imports both `android.provider.Settings` and
`androidx.compose.material.icons.rounded.Settings` therefore does not compile, and the
compiler message points at the import, not at the place where the name is used.

This script reports every such clash, which saves one CI round trip per clash.

    python3 scripts/check_import_clashes.py app/src
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

IMPORT = re.compile(
    r"^import\s+([A-Za-z_][\w]*(?:\.[A-Za-z_][\w]*)*)"
    r"(?:\s+as\s+([A-Za-z_][\w]*))?\s*$",
    re.MULTILINE,
)


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "app/src")
    problems = 0
    for path in sorted(root.rglob("*.kt")):
        text = path.read_text(encoding="utf-8", errors="replace")
        names: dict[str, list[str]] = {}
        for match in IMPORT.finditer(text):
            full = match.group(1)
            alias = match.group(2)
            simple = alias or full.rsplit(".", 1)[-1]
            names.setdefault(simple, []).append(full)
        for simple, full_names in sorted(names.items()):
            if len(full_names) > 1:
                problems += 1
                print(f"{path}: '{simple}' is imported more than once: {', '.join(full_names)}")
    if problems:
        print(f"\n{problems} import clash(es) found.")
        return 1
    print("No Kotlin file imports the same simple name twice.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
