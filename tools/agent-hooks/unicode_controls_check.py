#!/usr/bin/env python3
"""Fail if a tracked source file holds a raw invisible or bidirectional Unicode character.

A bidi control can make code read differently from how it compiles (Trojan Source,
CVE-2021-42574), and a zero-width character hides in an identifier or a literal. Sonar
flags the bidi family; this catches it before a push. Write them as escapes instead
(`'\\u202E'`, `Regex("[\\u200B-\\u200D\\uFEFF]")`): the escape compiles to the same code
point, and the file reads unambiguously. That holds for intentional data too (sanitizer
strip-lists, adversarial test payloads).

Checked: U+202A-U+202E, U+2066-U+2069, U+200E, U+200F, U+061C (bidi) and U+200B-U+200D,
U+FEFF, U+2060 (zero-width), in tracked Kotlin, Java, Swift, Gradle, Python and shell
files. Allowed: U+200D between two non-ASCII characters, as in an emoji ZWJ sequence
(test data). `strings.xml` is not scanned: translated values may carry LRM/RLM for RTL
typography.

Fix a hit at byte level, since an editor may turn a typed escape back into the character:
  perl -CSD -i -pe 's/\\x{202E}/\\\\u202E/g' <file>

Run by hand, or from the git pre-push hook, the agents' push hooks and CI. Exits 0 when
clean, 2 with a report when not.
"""

import re
import subprocess
import sys

PATTERNS = ("*.kt", "*.kts", "*.java", "*.swift", "*.gradle", "*.py", "*.sh")
CONTROLS = re.compile("[\u202a-\u202e\u2066-\u2069\u200e\u200f\u061c\u200b-\u200d\ufeff\u2060]")
ZWJ = "\u200d"


def is_emoji_joiner(text, index):
    """U+200D joining two non-ASCII characters (👩\u200d👧, 🧘🏻\u200d♀️) is part of an emoji."""
    if text[index] != ZWJ or index == 0 or index + 1 >= len(text):
        return False
    before, after = text[index - 1], text[index + 1]
    return ord(before) > 0x7F and ord(after) > 0x7F and not CONTROLS.match(before) and not CONTROLS.match(after)


def main():
    files = subprocess.run(["git", "ls-files", "-z", *PATTERNS], capture_output=True, text=True, check=True).stdout
    hits = []
    for path in filter(None, files.split("\0")):
        try:
            with open(path, encoding="utf-8") as handle:
                text = handle.read()
        except (OSError, UnicodeDecodeError):
            continue
        for match in CONTROLS.finditer(text):
            if is_emoji_joiner(text, match.start()):
                continue
            line = text.count("\n", 0, match.start()) + 1
            hits.append(f"  {path}:{line}: raw U+{ord(match.group()):04X}, write it as \\u{ord(match.group()):04X}")
    if hits:
        print("Raw invisible or bidirectional Unicode characters in source files:")
        print("\n".join(hits))
        print("Fix at byte level: perl -CSD -i -pe 's/\\x{XXXX}/\\\\uXXXX/g' <file>")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
