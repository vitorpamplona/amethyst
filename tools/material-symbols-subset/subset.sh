#!/usr/bin/env bash
#
# Subset core/commonsUI/.../material_symbols_outlined.ttf to only the codepoints
# referenced from MaterialSymbols.kt, and to only the variation the app draws.
# The full Google variable font is ~11 MB (≈3500 glyphs); the subset is ~125 KB.
#
# The upstream font has four axes. The app sets two of them and fixes the others:
#   FILL  0..1     kept: outlined (0) and solid (1) icons
#   wght  200..400 kept, narrowed: MaterialSymbolsDefaults.WEIGHT (300) and the
#                  desktop's PlatformIconWeight (200 macOS, 300 Linux, 400 Windows)
#   GRAD  0        pinned: MaterialSymbolsDefaults never changes it
#   opsz  24       pinned: MaterialSymbolsDefaults never changes it
# Most of the font is the per-glyph deltas for those axes (`gvar`): pinning two
# and narrowing one takes the subset from ~570 KB to ~125 KB. A weight outside
# 200..400 renders clamped to the range; widen WGHT_RANGE to use one.
#
# Run this whenever MaterialSymbols.kt gains or loses a codepoint, or when
# pulling a newer upstream font release.
#
# Inputs:
#   $1 (optional) — path to a full upstream MaterialSymbolsOutlined-Regular.ttf
#                   to subset. If omitted, the script downloads the variable
#                   font from Google Fonts.
#
# Output:
#   Overwrites core/commonsUI/src/commonMain/composeResources/font/material_symbols_outlined.ttf

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SYMBOLS_KT="$REPO_ROOT/core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/icons/symbols/MaterialSymbols.kt"
TARGET="$REPO_ROOT/core/commonsUI/src/commonMain/composeResources/font/material_symbols_outlined.ttf"

WGHT_RANGE="200:400"
GRAD=0
OPSZ=24

if ! command -v pyftsubset >/dev/null 2>&1 || ! command -v fonttools >/dev/null 2>&1; then
    echo "pyftsubset/fonttools not found. Install with: pip install fonttools brotli" >&2
    exit 1
fi

# Every temp file, removed on exit. (One trap: a second `trap … EXIT` replaces the first.)
TEMP_FILES=()
trap 'rm -f ${TEMP_FILES[@]+"${TEMP_FILES[@]}"}' EXIT

if [ "${1:-}" ]; then
    SOURCE_TTF="$1"
else
    SOURCE_TTF="$(mktemp -t material_symbols.XXXXXX.ttf)"
    TEMP_FILES+=("$SOURCE_TTF")
    echo "Downloading upstream Material Symbols Outlined variable font..."
    curl -fsSL -o "$SOURCE_TTF" \
        "https://github.com/google/material-design-icons/raw/master/variablefont/MaterialSymbolsOutlined%5BFILL%2CGRAD%2Copsz%2Cwght%5D.ttf"
fi

CODEPOINTS_FILE="$(mktemp -t material_symbols_cp.XXXXXX.txt)"
SUBSET_TTF="$(mktemp -t material_symbols_subset.XXXXXX.ttf)"
TEMP_FILES+=("$CODEPOINTS_FILE" "$SUBSET_TTF")

# Pull every \uXXXX literal out of MaterialSymbols.kt as U+XXXX, deduplicated.
grep -oE '\\u[A-Fa-f0-9]{4}' "$SYMBOLS_KT" | sort -u | sed 's/\\u/U+/' > "$CODEPOINTS_FILE"

count=$(wc -l < "$CODEPOINTS_FILE")
echo "Subsetting to $count codepoints from MaterialSymbols.kt"

pyftsubset "$SOURCE_TTF" \
    --unicodes-file="$CODEPOINTS_FILE" \
    --output-file="$SUBSET_TTF" \
    --layout-features='*' \
    --no-hinting \
    --desubroutinize \
    --notdef-outline \
    --recommended-glyphs \
    --name-IDs='*' \
    --name-legacy \
    --name-languages='*' \
    --glyph-names \
    --symbol-cmap

# Drop the variation the app never draws (see the axes at the top). The upstream
# font's ranges are FILL 0..1, GRAD -50..200, opsz 20..48, wght 100..700.
fonttools varLib.instancer -q "$SUBSET_TTF" \
    "wght=$WGHT_RANGE" "GRAD=$GRAD" "opsz=$OPSZ" \
    -o "$TARGET"

# Bake in the custom (non-Material) glyphs from custom/ — third-party logos
# like OpenTimestamps that the upstream font will never carry.
python3 "$REPO_ROOT/tools/material-symbols-subset/add_custom_glyphs.py" "$TARGET"

echo "Wrote $TARGET ($(du -h "$TARGET" | cut -f1))"
