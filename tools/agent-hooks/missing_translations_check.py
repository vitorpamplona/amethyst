#!/usr/bin/env python3
"""Fail if a language lacks a string that the default (English) catalog has.

Every full language carries every translatable <string>, <plurals> and <string-array> of
every catalog: Compose resources and each module's Android res. A gap shows English in the
middle of a translated screen, and nothing else reports it (lint's MissingTranslation is off).

The languages are the base folders found in any catalog (`values-de`, `values-in`, ...) plus
zh-rTW and zh-rHK, so a language added to one catalog is expected in all of them. Skipped:
other regional folders, which hold only that region's differences (locale_layout_check.py),
`translatable="false"` entries, and test source sets.

iOS permission prompts are checked too: every `NS...UsageDescription` of iosApp/xcode/project.yml
must be in the <language>.lproj/InfoPlist.strings of every language the iOS app lists, regional
ones included (iOS picks one listed language, and a prompt that one lacks shows in English).
en.lproj must repeat the English of project.yml word for word.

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

IOS_SPEC = "iosApp/xcode/project.yml"
IOS_FOLDERS = "iosApp/xcode/Amethyst"
IOS_LANGUAGES = "commonsUI/src/commonMain/composeResources/values-*"
PROMPT = re.compile(r"^\s+(NS\w+UsageDescription): (.+)$", re.M)
# Resource folder -> Apple language ID, as project.yml's "List the app's languages" script maps them.
APPLE_IDS = {"in": "id", "zh": "zh-Hans", "zh-TW": "zh-Hant", "zh-HK": "zh-Hant-HK", "zh-SG": "zh-Hans-SG"}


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


def prompts_in(language, expected=None):
    """The prompts a language's InfoPlist.strings has; with `expected`, only those that match it."""
    path = os.path.join(IOS_FOLDERS, f"{language}.lproj", "InfoPlist.strings")
    if not os.path.exists(path):
        return set()
    with open(path, encoding="utf-8") as handle:
        found = dict(re.findall(r'^(\w+) = "(.+)";$', handle.read(), re.M))
    return {k for k, v in found.items() if expected is None or v.replace('\\"', '"') == expected.get(k)}


def find_missing_ios():
    """The same rows for the iOS permission prompts."""
    if not os.path.exists(IOS_SPEC):
        return []
    with open(IOS_SPEC, encoding="utf-8") as handle:
        prompts = dict(PROMPT.findall(handle.read()))
    have = {"en": prompts_in("en", prompts)}
    for folder in glob.glob(IOS_LANGUAGES):
        tag = os.path.basename(folder)[len("values-") :].replace("-r", "-")
        if tag.startswith("en-"):
            continue
        language = APPLE_IDS.get(tag, tag)
        have[language] = prompts_in(language)
    missing = []
    for prompt in sorted(prompts):
        lacking = sorted(lang for lang, found in have.items() if prompt not in found)
        if lacking:
            missing.append((IOS_FOLDERS, prompt, lacking, len(have)))
    return missing


def main():
    missing = find_missing() + find_missing_ios()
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
