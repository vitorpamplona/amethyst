#!/usr/bin/env python3
"""Fail if a module split out of `commons` / `commonsUI` is missing from the test and lint gates.

The leaves below the core (`:commonsBase`, `:avatarsUI`) and the feature pairs
(`:features:<x>`, `:features:<x>UI`) hold code and tests that used to run as part of
`:commons:jvmTest` and `:commonsUI:jvmTest`. Each new module is its own
Gradle project, so nothing runs its tests or its iOS purity scan until a task list names it. This
check reads the modules from `settings.gradle.kts` and requires, for each one:

- `<module>:jvmTest` and `<module>:verifyKmpPurity` in `.git-hooks/pre-push`, and
  `<module>:compileCommonMainKotlinMetadata` in its `PREPUSH_KMP_METADATA` list;
- the same three in `.github/workflows/build.yml` (the Linux leg's `jvm-tests` and the lint job).

`:features:all` only aggregates the others and has no code of its own, so it is skipped, and the
assistant and coding-agent modules under `features/` have gates of their own (`codingAgents` is
JVM only), so they are skipped too. A module
with no tests still gets listed: Gradle reports NO-SOURCE, and its tests run once it has some.

Fix a hit by adding the named task next to the other modules' in that file
(core/commons/plans/2026-12-12-split-commons-into-repos.md). Run by hand, or from the agents' push hooks
and CI. Exits 0 when every module is listed, 2 when not.
"""

import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SKIPPED = {
    ":features:all",
    ":features:assistant",
    ":features:assistantUI",
    ":features:codingAgents",
    ":features:codingAgentsUI",
}
# The modules below the core.
LEAVES = (":commonsBase", ":avatarsUI")
GATES = {
    ".git-hooks/pre-push": ("jvmTest", "verifyKmpPurity", "compileCommonMainKotlinMetadata"),
    ".github/workflows/build.yml": ("jvmTest", "verifyKmpPurity", "compileCommonMainKotlinMetadata"),
}


def split_modules(root):
    with open(os.path.join(root, "settings.gradle.kts"), encoding="utf-8") as f:
        settings = f.read()
    included = re.findall(r'include\(\s*"(:[^"]+)"\s*\)', settings)
    return [m for m in included if (m in LEAVES or m.startswith(":features:")) and m not in SKIPPED]


def missing(root):
    problems = []
    modules = split_modules(root)
    for path, tasks in GATES.items():
        with open(os.path.join(root, path), encoding="utf-8") as f:
            # Comments do not run anything: a task named only in one does not count.
            text = "\n".join(line for line in f.read().splitlines() if not line.lstrip().startswith("#"))
        for module in modules:
            for task in tasks:
                name = f"{module}:{task}"
                if not re.search(re.escape(name) + r"(?![\w:])", text):
                    problems.append(f"{path}: {name} is not listed")
    return problems


def main():
    problems = missing(ROOT)
    if problems:
        print("Split modules missing from the test and lint gates:")
        for p in problems:
            print("  " + p)
        print("Add each task beside the other modules' in that file (see this script's docstring).")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
