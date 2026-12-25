#!/usr/bin/env python3
"""Fail if the import cycle inside `commons` or `commonsUI` takes in more packages than the baseline.

A module can only move out of the core (into a `:features:<name>` module above it, or a module
below it such as `:commonsBase`) once no core package imports it back. Today most packages of
`commons` reach each other: one strongly connected component of the package import graph. This
check keeps that component from growing while it is cut down
(core/commons/plans/2026-12-12-split-commons-into-repos.md).

Packages are the first segment under `com.vitorpamplona.amethyst.commons` (`model`, `cashu`, ...);
in `commonsUI`, `ui.<x>` and `ui.screen.loggedIn.<x>` count as packages of their own, since `ui`
holds nearly everything. Only main source sets (`src/*Main*`) are read; tests may import anything.

The baseline is `package_cycle_baseline.json` next to this script: per module, the number of
packages in its largest component. A change that adds a package to the component fails: break
the new edge (move the shared type down, or have the core call the feature through a registry,
as `AmethystFeature` / `AmethystUiFeature` do). When the component shrinks, the check says so;
lower the baseline with `--update` in the same change, so it cannot grow back.

Run by hand, or from the agents' push hooks and CI. Exits 0 when within the baseline, 2 when not.
"""

import json
import os
import re
import sys
from collections import Counter, defaultdict

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
BASELINE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "package_cycle_baseline.json")
BASE = "com/vitorpamplona/amethyst/commons/"
IMPORT = re.compile(r"^import com\.vitorpamplona\.amethyst\.commons\.([\w.]+)", re.M)
MODULES = ("commons", "commonsUI")


def package_of(segments, split_ui):
    """The package a file or import counts as: see the module docstring."""
    if not segments or segments[0].endswith(".kt"):
        return "<root>"
    if split_ui and segments[0] == "ui" and len(segments) > 1 and not segments[1].endswith(".kt"):
        if segments[1] == "screen" and len(segments) > 3 and segments[2] == "loggedIn" and not segments[3].endswith(".kt"):
            return "ui.screen.loggedIn." + segments[3]
        return "ui." + segments[1]
    return segments[0]


def graph(module):
    split_ui = module == "commonsUI"
    sizes, edges = Counter(), defaultdict(set)
    src = os.path.join(ROOT, "core", module, "src")
    for source_set in sorted(os.listdir(src)):
        if "Main" not in source_set:
            continue
        for dirpath, _, files in os.walk(os.path.join(src, source_set)):
            for name in files:
                if not name.endswith(".kt"):
                    continue
                path = os.path.join(dirpath, name)
                at = path.find(BASE)
                if at < 0:
                    continue
                pkg = package_of(path[at + len(BASE):].split("/"), split_ui)
                text = open(path, encoding="utf-8", errors="replace").read()
                sizes[pkg] += text.count("\n")
                for match in IMPORT.finditer(text):
                    # The last segment is the imported symbol (`ui.stringRes`), not a package:
                    # drop it and count the import as a file in its package's directory.
                    target = package_of(match.group(1).rstrip(".").split(".")[:-1] + ["x.kt"], split_ui)
                    if target != pkg:
                        edges[pkg].add(target)
    return sizes, edges


def largest_component(sizes, edges):
    """Tarjan's algorithm, iterative: the strongly connected component with the most packages."""
    index, low, on_stack, stack, best = {}, {}, set(), [], []
    counter = [0]
    for start in sizes:
        if start in index:
            continue
        work = [(start, iter(sorted(t for t in edges[start] if t in sizes)))]
        index[start] = low[start] = counter[0]
        counter[0] += 1
        stack.append(start)
        on_stack.add(start)
        while work:
            node, children = work[-1]
            advanced = False
            for child in children:
                if child not in index:
                    index[child] = low[child] = counter[0]
                    counter[0] += 1
                    stack.append(child)
                    on_stack.add(child)
                    work.append((child, iter(sorted(t for t in edges[child] if t in sizes))))
                    advanced = True
                    break
                if child in on_stack:
                    low[node] = min(low[node], index[child])
            if advanced:
                continue
            work.pop()
            if work:
                low[work[-1][0]] = min(low[work[-1][0]], low[node])
            if low[node] == index[node]:
                component = []
                while True:
                    member = stack.pop()
                    on_stack.discard(member)
                    component.append(member)
                    if member == node:
                        break
                if len(component) > len(best):
                    best = component
    return sorted(best)


def main():
    update = "--update" in sys.argv
    baseline = json.load(open(BASELINE)) if os.path.exists(BASELINE) else {}
    measured, status = {}, 0
    for module in MODULES:
        sizes, edges = graph(module)
        component = largest_component(sizes, edges)
        lines = sum(sizes[p] for p in component)
        measured[module] = {"packages": len(component), "lines": lines, "members": component}
        allowed = baseline.get(module, {}).get("packages")
        print(f"{module}: largest import cycle holds {len(component)} of {len(sizes)} packages, {lines} of {sum(sizes.values())} lines (baseline {allowed})")
        if allowed is not None and len(component) > allowed and not update:
            added = sorted(set(component) - set(baseline[module].get("members", [])))
            print(f"  FAIL: the cycle grew past {allowed} packages. Newly in it: {', '.join(added) or '(see members)'}", file=sys.stderr)
            print("  Break the new edge: move the shared type down, or reach the feature through a registry.", file=sys.stderr)
            status = 2
        elif allowed is not None and len(component) < allowed and not update:
            print(f"  The cycle shrank below {allowed}: lower the baseline with {os.path.relpath(__file__, ROOT)} --update")
    if update:
        with open(BASELINE, "w") as out:
            json.dump(measured, out, indent=2, sort_keys=True)
            out.write("\n")
        print(f"wrote {os.path.relpath(BASELINE, ROOT)}")
    return status


if __name__ == "__main__":
    sys.exit(main())
