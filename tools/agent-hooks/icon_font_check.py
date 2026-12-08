#!/usr/bin/env python3
"""Fail if Amethyst's icon font is out of step with the icons it is built from.

The ImageVector icons in commonsUI's `commons/icons/*.kt` are also compiled into
`amethyst_icons.ttf` and drawn as glyphs through `AmethystIcons.kt`, by
tools/icon-font/build_icon_font.py. Codepoints follow filename order, so adding an icon
renumbers the ones after it: a stale `AmethystIcons.kt` points at the wrong glyph, and a
stale font draws the old artwork. Nothing in the Gradle build notices either.

Checks, against what the builder would produce from the current icons:
  1. `AmethystIcons.kt` lists the same names at the same codepoints (always);
  2. the font maps the same codepoints, each to the same outline (when fontTools is
     installed; without it this part is skipped with a note, and CI installs it).

Fix by regenerating both outputs and committing them together:
  pip install fonttools
  python3 tools/icon-font/build_icon_font.py <icons-dir> <font.ttf> <AmethystIcons.kt>
(the three paths are ICONS_DIR, FONT and TABLE below).

Run by hand, or from the git pre-push hook, the agents' push hooks and CI. Exits 0 when
in step, 2 with a report when not.
"""

import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
ICONS_DIR = "commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/icons"
FONT = "commonsUI/src/commonMain/composeResources/font/amethyst_icons.ttf"
TABLE = ICONS_DIR + "/symbols/AmethystIcons.kt"
ENTRY = re.compile(r'val (\w+) = MaterialSymbol\("\\u([0-9A-Fa-f]{4})"\)')

sys.path.insert(0, os.path.join(ROOT, "tools", "icon-font"))
import build_icon_font as builder  # noqa: E402


def main():
    os.chdir(ROOT)
    kept, _ = builder.font_icon_files(ICONS_DIR)
    expected = [(builder.FIRST_CODEPOINT + i, name) for i, (name, _, _) in enumerate(kept)]
    with open(TABLE, encoding="utf-8") as handle:
        table = [(int(code, 16), name) for name, code in ENTRY.findall(handle.read())]

    problems = []
    if table != expected:
        want = ", ".join(f"{name} U+{code:04X}" for code, name in expected)
        have = ", ".join(f"{name} U+{code:04X}" for code, name in table)
        problems.append(f"{TABLE} does not match the icons.\n    expected: {want}\n    found:    {have}")

    try:
        from fontTools.ttLib import TTFont
    except ImportError:
        print(f"icon_font_check: fontTools not installed, {FONT} itself not compared (pip install fonttools)")
        TTFont = None

    if TTFont is not None:
        font = TTFont(FONT)
        cmap = font.getBestCmap()
        if sorted(cmap) != [code for code, _ in expected]:
            problems.append(f"{FONT} maps {len(cmap)} codepoints, the icons make {len(expected)}.")
        else:
            glyf = font["glyf"]
            for (code, name), (_, viewport, d) in zip(expected, kept):
                try:
                    built = builder.build_glyph(d, viewport)
                except Exception as error:  # noqa: BLE001 - the builder skips such an icon
                    problems.append(f"{name}.kt no longer draws as a glyph ({type(error).__name__}: {error}).")
                    continue
                stored = glyf[cmap[code]]
                same = (
                    list(built.coordinates) == list(stored.coordinates)
                    and list(built.endPtsOfContours) == list(stored.endPtsOfContours)
                    and list(built.flags) == list(stored.flags)
                )
                if not same:
                    problems.append(f"{FONT}: the glyph at U+{code:04X} is not {name}.kt's current outline.")

    if problems:
        print("Amethyst's icon font is out of step with commons/icons:")
        for problem in problems:
            print("  " + problem)
        print(f"Regenerate both and commit them together:\n  python3 tools/icon-font/build_icon_font.py {ICONS_DIR} {FONT} {TABLE}")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
