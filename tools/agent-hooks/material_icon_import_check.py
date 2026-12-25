#!/usr/bin/env python3
"""Fail if shared or desktop UI imports Material's IconButton or Icon directly.

Material fixes an icon button at a 40 dp circle in a 48 dp touch target, with no
app-wide setting. The shared UI calls commonsUI's wrappers instead:
`commons.ui.components.IconButton` takes the platform's button size
(`LocalIconButtonSize`, 32 dp on desktop), and `commons.icons.symbols.Icon` fits
its icon to that button. A direct Material import skips both, so on desktop that
button is back to 48 dp and its icon to 24 dp.

Scans commonsUI and desktopApp sources. The wrappers themselves import Material's
under an alias and are exempt. Android-only (`apps/amethyst/`) and iOS code keep
Material's sizes and are not scanned.

Run by hand, or from the git pre-push hook and CI. Exits 0 when clean, 2 with a
report when not.
"""

import glob
import re
import sys

ROOTS = ("core/commonsUI/src/**/*.kt", "apps/desktopApp/src/**/*.kt")
IMPORT = re.compile(r"^import androidx\.compose\.material3\.(IconButton|Icon)(?:\s+as\s+\w+)?\s*$", re.M)
WRAPPERS = {
    "IconButton": "core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/ui/components/IconButton.kt",
    "Icon": (
        "core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/icons/symbols/Icon.kt",
        "core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/icons/symbols/AmethystIconsFont.kt",
    ),
}
REPLACEMENT = {
    "IconButton": "com.vitorpamplona.amethyst.commons.ui.components.IconButton",
    "Icon": "com.vitorpamplona.amethyst.commons.icons.symbols.Icon",
}


def main():
    hits = []
    for pattern in ROOTS:
        for path in sorted(glob.glob(pattern, recursive=True)):
            if "/build/" in path:
                continue
            with open(path, encoding="utf-8") as handle:
                text = handle.read()
            for match in IMPORT.finditer(text):
                name = match.group(1)
                allowed = WRAPPERS[name]
                if path == allowed or path in allowed:
                    continue
                line = text.count("\n", 0, match.start()) + 1
                hits.append(f"  {path}:{line}: import {REPLACEMENT[name]} instead")
    if hits:
        print("Material's IconButton/Icon imported directly; on desktop it skips the platform's button size:")
        print("\n".join(hits))
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
