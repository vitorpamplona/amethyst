# Icon fonts

Every icon in the shared UI is a font glyph, from one of two fonts in
`core/commonsUI/src/commonMain/composeResources/font/`. Both are generated, both are committed,
and `tools/agent-hooks/icon_font_check.py` (pre-push hooks and CI) fails when either is
out of step with the Kotlin that draws from it.

## Material Symbols: a subset font

`material_symbols_outlined.ttf` holds only the glyphs referenced from
`core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/icons/symbols/MaterialSymbols.kt`.

A new icon there, a `MaterialSymbol("\uXXXX")` codepoint no line of `MaterialSymbols.kt`
used before, renders as tofu (□) until you regenerate the subset and commit it with the
`.kt` change:

```bash
./tools/material-symbols-subset/subset.sh
```

Setup, axes and sizes: `tools/material-symbols-subset/README.md`.

## Amethyst's own icons: a font built from the ImageVectors

The icons in `core/commonsUI/.../commons/icons/*.kt` (Like, Reply, Reposted, …) are compiled into
`amethyst_icons.ttf` and drawn as glyphs through `AmethystIconGlyph`, with the codepoint
table in `icons/symbols/AmethystIcons.kt`. Drawing an `ImageVector` rasterises its paths
into a per-instance cached layer, so a feed re-rasterised the same glyph once per card; a
glyph is a blit from the shared text atlas. Measured: frame P90 **-10.7%**, overrun P90
**-17.4%** on the feed scroll benchmark (`tools/icon-font/README.md`).

After adding or changing an icon under `icons/`, regenerate the font and its codepoint
table together (needs `pip install fonttools`):

```bash
python3 tools/icon-font/build_icon_font.py \
  core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/icons \
  core/commonsUI/src/commonMain/composeResources/font/amethyst_icons.ttf \
  core/commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/icons/symbols/AmethystIcons.kt
```

Commit both outputs together: codepoints follow filename order, so adding an icon renumbers
the ones after it, and a stale `AmethystIcons.kt` points at the wrong glyph. The script
prints the icons it skips (a stroked icon, like Zap, can't be a filled glyph); a skipped icon
keeps drawing its `ImageVector`.
