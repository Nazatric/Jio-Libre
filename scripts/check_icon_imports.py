#!/usr/bin/env python3
"""Static check for Compose icon usages without the matching import.

`Icons.Filled.Info` only resolves when `androidx.compose.material.icons.filled.Info` is
imported. This script reports every icon that is used but not imported, which saves one
CI round trip per missing import.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ICON_USAGE = re.compile(r"\bIcons\.(?:Filled|Outlined|Rounded|Sharp|TwoTone|AutoMirrored\.Filled|AutoMirrored\.Outlined)\.([A-Za-z][A-Za-z0-9_]*)")
IMPORT = re.compile(
    r"^import\s+androidx\.compose\.material\.icons\.(?:automirrored\.)?"
    r"(?:filled|outlined|rounded|sharp|twotone)\.([A-Za-z][A-Za-z0-9_]*)\s*$",
    re.MULTILINE,
)


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "app/src")
    problems = 0
    for path in sorted(root.rglob("*.kt")):
        text = path.read_text(encoding="utf-8", errors="replace")
        imported = set(IMPORT.findall(text))
        used = set(ICON_USAGE.findall(text))
        missing = sorted(name for name in used if name not in imported)
        if missing:
            problems += len(missing)
            print(f"{path}: missing icon imports: {', '.join(missing)}")
    if problems:
        print(f"\n{problems} icon(s) are used without an import.")
        return 1
    print("All Compose icon usages have a matching import.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
