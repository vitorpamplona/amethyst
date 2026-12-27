#!/usr/bin/env python3
"""Fail if a language lacks a string that the default (English) catalog has.

Every full language carries every translatable <string>, <plurals> and <string-array> of
every catalog: Compose resources and each module's Android res. A gap shows English in the
middle of a translated screen, and nothing else reports it (lint's MissingTranslation is off).

The languages are the base folders found in any catalog (`values-de`, `values-in`, ...) plus
zh-rTW and zh-rHK, so a language added to one catalog is expected in all of them. Skipped:
other regional folders, which hold only that region's differences (locale_layout_check.py),
`translatable="false"` entries, and test source sets.

Fix a hit by translating the key into the languages listed, in the same change: the
find-missing-translations skill has the house terms, the plural categories and
tools/strings-translate/batch.py for a large batch.

Run by hand, or from the git pre-push hook, the agents' push hooks and CI. Exits 0 when
clean, 2 with a report when not.
"""

import glob
import os
import re
import sys

ROOTS = ("*/src/*/res", "*/src/*/composeResources")
LANGUAGE = re.compile(r"^values-([a-z]{2,3}|zh-rTW|zh-rHK)$")
# Qualifiers that look like a language folder but are not one.
NOT_LANGUAGES = {"car"}
ENTRY = re.compile(r"<(?:string|plurals|string-array)\s+([^>]*)>")
NAME = re.compile(r'\bname="([^"]+)"')
COMMENT = re.compile(r"<!--.*?-->", re.S)
MAX_KEYS = 12


def keys(folder):
    found = set()
    for path in glob.glob(os.path.join(folder, "*.xml")):
        with open(path, encoding="utf-8") as handle:
            text = COMMENT.sub("", handle.read())
        for attributes in ENTRY.findall(text):
            name = NAME.search(attributes)
            if name and 'translatable="false"' not in attributes:
                found.add(name.group(1))
    return found


def catalogs():
    """Resource roots whose default folder declares something to translate -> its keys."""
    found = {}
    for root in sorted(r for pattern in ROOTS for r in glob.glob(pattern)):
        if "test" in root.split(os.sep)[2].lower():
            continue
        default = keys(os.path.join(root, "values"))
        if default:
            found[root] = default
    return found


def languages(roots):
    found = set()
    for root in roots:
        for folder in glob.glob(os.path.join(root, "values-*")):
            match = LANGUAGE.match(os.path.basename(folder))
            if match and match.group(1) not in NOT_LANGUAGES and keys(folder):
                found.add(match.group(1))
    return sorted(found)


def find_missing():
    """[(root, key, [language, ...])]"""
    roots = catalogs()
    wanted = languages(roots)
    missing = []
    for root, default in roots.items():
        have = {lang: keys(os.path.join(root, f"values-{lang}")) for lang in wanted}
        for key in sorted(default):
            lacking = [lang for lang in wanted if key not in have[lang]]
            if lacking:
                missing.append((root, key, lacking, len(wanted)))
    return missing


def main():
    missing = find_missing()
    if not missing:
        return 0
    out = sys.stderr
    total = sum(len(lacking) for _, _, lacking, _ in missing)
    print(f"BLOCKED: {total} missing translation(s) of {len(missing)} string(s).", file=out)
    shown_root = None
    shown = 0
    for root, key, lacking, count in missing:
        if root != shown_root:
            shown_root, shown = root, 0
            in_root = sum(1 for r, *_ in missing if r == root)
            print(f"\n  {root}: {in_root} string(s)", file=out)
        shown += 1
        if shown <= MAX_KEYS:
            print(f"    {key}: {'every language' if len(lacking) == count else ' '.join(lacking)}", file=out)
        elif shown == MAX_KEYS + 1:
            print("    ...", file=out)
    print(
        "\nTranslate each key into the languages listed, in the same change (AGENTS.md \"Strings\");\n"
        "the find-missing-translations skill has the terms and plural rules. A string that must stay\n"
        "as it is (a brand name, a format-only value) is copied verbatim into each language, or\n"
        "marked translatable=\"false\" in the default catalog.",
        file=out,
    )
    return 2


if __name__ == "__main__":
    sys.exit(main())
