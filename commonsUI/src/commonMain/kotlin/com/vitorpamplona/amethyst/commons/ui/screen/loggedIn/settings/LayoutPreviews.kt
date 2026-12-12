/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.ChatLayoutType
import com.vitorpamplona.amethyst.commons.model.NavigationLayoutType
import com.vitorpamplona.amethyst.commons.model.NoteLayoutType
import com.vitorpamplona.amethyst.commons.ui.layouts.NoteComposeLayout
import com.vitorpamplona.amethyst.commons.ui.layouts.NoteHorizontalPadding
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText

private val PreviewShape = RoundedCornerShape(12.dp)

/** A grey text line of a wireframe; [fraction] of the row it may take. */
@Composable
internal fun WireLine(
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp = 6.dp,
    color: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
) {
    Box(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(color),
    )
}

@Composable
internal fun WireAvatar(
    size: Dp,
    color: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

/** Lets a child reach [bleed] past each side of the column it is measured in, as edge-to-edge media does. */
private fun Modifier.bleed(bleed: Dp): Modifier =
    if (bleed == 0.dp) {
        this
    } else {
        layout { measurable, constraints ->
            val extra = bleed.roundToPx()
            val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
            layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
        }
    }

/**
 * A feed note drawn with the real [NoteComposeLayout] in the chosen [layout], text and picture as
 * wireframes, so picking an option shows where the picture, the text and the media go instead of
 * describing it.
 */
@Composable
fun NoteLayoutPreview(
    layout: NoteLayoutType,
    modifier: Modifier = Modifier,
) {
    val fullWidth = layout != NoteLayoutType.AUTHOR_COLUMN
    val mediaBleed = if (layout == NoteLayoutType.EDGE_TO_EDGE) NoteHorizontalPadding else 0.dp
    val avatar = if (fullWidth) 35.dp else 55.dp
    Box(
        modifier
            .fillMaxWidth()
            .clip(PreviewShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, PreviewShape)
            .background(MaterialTheme.colorScheme.surface)
            .animateContentSize(),
    ) {
        NoteComposeLayout(
            modifier = Modifier.fillMaxWidth(),
            fullWidth = fullWidth,
            mediaBleed = mediaBleed,
            authorPicture = { WireAvatar(avatar) },
            firstRow = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WireLine(width = 64.dp, height = 8.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
                    WireLine(width = 40.dp)
                    WireLine(width = 18.dp)
                }
            },
            secondRow = {},
            noteContent = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 2.dp)) {
                    WireLine()
                    WireLine()
                    WireLine(width = 120.dp)
                }
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .bleed(mediaBleed)
                        .fillMaxWidth()
                        .height(84.dp)
                        .clip(if (mediaBleed > 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        symbol = MaterialSymbols.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            },
            reactionsRow = {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (fullWidth) NoteHorizontalPadding else NoteHorizontalPadding + 65.dp,
                                end = NoteHorizontalPadding,
                                top = 8.dp,
                                bottom = 10.dp,
                            ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf(
                        MaterialSymbols.ChatBubble,
                        MaterialSymbols.Repeat,
                        MaterialSymbols.FavoriteBorder,
                        MaterialSymbols.Bolt,
                    ).forEach {
                        Icon(symbol = it, contentDescription = null, tint = MaterialTheme.colorScheme.placeholderText, modifier = Modifier.size(16.dp))
                    }
                }
            },
        )
    }
}

/** A chat bubble wireframe: [lines] grey bars in a bubble, own messages in the accent. */
@Composable
private fun WireBubble(
    mine: Boolean,
    widths: List<Dp>,
    modifier: Modifier = Modifier,
) {
    val bg = if (mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.32f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        widths.forEach { WireLine(width = it, height = 4.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)) }
    }
}

/** The chat as each [ChatLayoutType] draws it: bubbles both ways, one-line rows, or open replies with only yours in a bubble. */
@Composable
fun ChatLayoutPictogram(
    layout: ChatLayoutType,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        when (layout) {
            ChatLayoutType.BUBBLES -> {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    WireAvatar(10.dp)
                    WireBubble(mine = false, widths = listOf(34.dp, 22.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    WireBubble(mine = true, widths = listOf(30.dp))
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    WireAvatar(10.dp)
                    WireBubble(mine = false, widths = listOf(26.dp))
                }
            }

            ChatLayoutType.COMPACT -> {
                listOf(false, true, false, false, true).forEach { mine ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        WireAvatar(8.dp, if (mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                        WireLine(width = 12.dp, height = 4.dp, color = if (mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
                        WireLine(height = 4.dp)
                    }
                }
            }

            ChatLayoutType.OPEN -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    WireAvatar(10.dp)
                    WireLine(width = 16.dp, height = 4.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    WireLine(height = 4.dp)
                    WireLine(height = 4.dp)
                    WireLine(width = 30.dp, height = 4.dp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    WireBubble(mine = true, widths = listOf(30.dp))
                }
            }
        }
    }
}

/** A window outline for the navigation pictograms, with a title strip. */
@Composable
private fun WireWindow(
    modifier: Modifier,
    raised: Boolean,
    strip: @Composable () -> Unit = {},
    body: @Composable BoxScope.() -> Unit = {},
) {
    val outline = if (raised) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    Column(
        modifier
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, outline, RoundedCornerShape(5.dp)),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .background(outline.copy(alpha = 0.16f)),
        ) { strip() }
        Box(Modifier.fillMaxWidth().padding(4.dp), content = body)
    }
}

/** Screens opening on one stack, as tabs, or as windows, drawn small. */
@Composable
fun NavigationLayoutPictogram(
    layout: NavigationLayoutType,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().height(56.dp)) {
        when (layout) {
            NavigationLayoutType.STACK, NavigationLayoutType.DECK -> {
                WireWindow(
                    Modifier
                        .width(56.dp)
                        .height(40.dp)
                        .align(Alignment.Center)
                        .offset(x = 8.dp, y = (-6).dp),
                    raised = false,
                )
                WireWindow(
                    Modifier
                        .width(56.dp)
                        .height(40.dp)
                        .align(Alignment.Center)
                        .offset(x = 4.dp, y = (-3).dp),
                    raised = false,
                )
                WireWindow(
                    Modifier.width(56.dp).height(40.dp).align(Alignment.Center),
                    raised = true,
                    strip = {
                        Icon(
                            symbol = MaterialSymbols.AutoMirrored.ArrowBack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(9.dp).align(Alignment.CenterStart).padding(start = 1.dp),
                        )
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        WireLine(height = 3.dp)
                        WireLine(width = 24.dp, height = 3.dp)
                    }
                }
            }

            NavigationLayoutType.TABS -> {
                WireWindow(
                    Modifier.width(68.dp).height(44.dp).align(Alignment.Center),
                    raised = true,
                    strip = {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(
                                Modifier
                                    .width(18.dp)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Box(
                                Modifier
                                    .width(14.dp)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)),
                            )
                            Box(
                                Modifier
                                    .width(14.dp)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)),
                            )
                        }
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        WireLine(height = 3.dp)
                        WireLine(width = 30.dp, height = 3.dp)
                    }
                }
            }

            NavigationLayoutType.WINDOWS -> {
                WireWindow(
                    Modifier
                        .width(44.dp)
                        .height(32.dp)
                        .align(Alignment.TopStart)
                        .offset(x = 6.dp, y = 4.dp),
                    raised = false,
                )
                WireWindow(
                    Modifier
                        .width(44.dp)
                        .height(32.dp)
                        .align(Alignment.BottomEnd)
                        .offset(x = (-6).dp, y = (-2).dp),
                    raised = true,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        WireLine(height = 3.dp)
                        WireLine(width = 18.dp, height = 3.dp)
                    }
                }
            }
        }
    }
}

/**
 * A row of option cards, each drawing what it does above its name: the picker for settings whose
 * options differ in how something looks. Replaces a segmented row plus a sentence per option.
 */
@Composable
fun <T> PictogramChoiceRow(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    pictogram: @Composable (T) -> Unit,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val isSelected = option == selected
            val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .clip(PreviewShape)
                        .border(if (isSelected) 2.dp else 1.dp, borderColor, PreviewShape)
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
                        ).selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(option) })
                        .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                pictogram(option)
                Text(
                    text = label(option),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A glyph as a pictogram, for option cards whose choice is best named by an icon. */
@Composable
fun GlyphPictogram(
    symbol: MaterialSymbol,
    active: Boolean,
) {
    Icon(
        symbol = symbol,
        contentDescription = null,
        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
        modifier = Modifier.size(28.dp),
        filled = active,
    )
}
