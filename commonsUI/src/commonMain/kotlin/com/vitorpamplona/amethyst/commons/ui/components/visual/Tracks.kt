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
package com.vitorpamplona.amethyst.commons.ui.components.visual

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText

/** One stage of a process, or one hop of a path: a glyph and a word or two. */
@Immutable
data class TrackStep(
    val symbol: MaterialSymbol,
    val label: String,
)

/** Where a track stands: every step before [current] is done; [failed] marks [current] as the one that broke. */
enum class StepState { DONE, CURRENT, FAILED, TODO }

private fun stateOf(
    index: Int,
    current: Int,
    failed: Boolean,
): StepState =
    when {
        index < current -> StepState.DONE
        index == current -> if (failed) StepState.FAILED else StepState.CURRENT
        else -> StepState.TODO
    }

/**
 * A horizontal stepper: each stage a glyph in a circle with its word under it, joined by a line.
 * Replaces the spinner-plus-sentence ("Waiting for the other device to confirm…") of multi-stage
 * flows: the user sees how far along it is, and when it fails, which stage broke (red, with the
 * stages after it greyed). Pass `current = steps.size` when everything is done.
 */
@Composable
fun StepTrack(
    steps: List<TrackStep>,
    current: Int,
    modifier: Modifier = Modifier,
    failed: Boolean = false,
) {
    val done = MaterialTheme.colorScheme.primary
    val bad = MaterialTheme.colorScheme.error
    val todo = MaterialTheme.colorScheme.placeholderText

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        steps.forEachIndexed { index, step ->
            val state = stateOf(index, current, failed)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Left half of the connector (blank for the first step), the node, right half.
                    Connector(
                        color =
                            if (index == 0) {
                                Color.Transparent
                            } else if (state == StepState.TODO) {
                                todo
                            } else {
                                done
                            },
                        modifier = Modifier.weight(1f),
                    )
                    StepNode(step.symbol, state, done, bad, todo)
                    Connector(
                        color =
                            if (index == steps.lastIndex) {
                                Color.Transparent
                            } else if (index < current) {
                                done
                            } else {
                                todo
                            },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = step.label,
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        when (state) {
                            StepState.FAILED -> bad
                            StepState.TODO -> todo
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun Connector(
    color: Color,
    modifier: Modifier,
) {
    Box(modifier.height(2.dp).background(color))
}

@Composable
private fun StepNode(
    symbol: MaterialSymbol,
    state: StepState,
    done: Color,
    bad: Color,
    todo: Color,
) {
    val (fill, border, tint) =
        when (state) {
            StepState.DONE -> Triple(done, done, MaterialTheme.colorScheme.onPrimary)
            StepState.CURRENT -> Triple(done.copy(alpha = 0.14f), done, done)
            StepState.FAILED -> Triple(bad, bad, MaterialTheme.colorScheme.onError)
            StepState.TODO -> Triple(Color.Transparent, todo, todo)
        }
    Box(
        modifier =
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(fill)
                .border(1.5.dp, border, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol =
                when (state) {
                    StepState.DONE -> MaterialSymbols.Check
                    StepState.FAILED -> MaterialSymbols.Close
                    else -> symbol
                },
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
    }
}

/**
 * The path a request travels, drawn as tiles joined by links: you → (Tor) → internet → server.
 * With [brokenAfter] set, the link after that hop is drawn broken in red and the hops past it are
 * greyed, so a failure shows *where* it happened ("your connection" vs "their server") instead of
 * a sentence listing every possible cause.
 */
@Composable
fun HopChain(
    hops: List<TrackStep>,
    modifier: Modifier = Modifier,
    brokenAfter: Int? = null,
) {
    val ok = MaterialTheme.colorScheme.onSurface
    val bad = MaterialTheme.colorScheme.error
    val unreached = MaterialTheme.colorScheme.placeholderText

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        hops.forEachIndexed { index, hop ->
            val reached = brokenAfter == null || index <= brokenAfter
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HopLink(
                        visible = index > 0,
                        broken = false,
                        color =
                            if (brokenAfter != null && index - 1 == brokenAfter) {
                                bad
                            } else if (reached) {
                                ok
                            } else {
                                unreached
                            },
                        bad = bad,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background((if (reached) ok else unreached).copy(alpha = 0.08f))
                                .border(1.dp, if (reached) ok.copy(alpha = 0.4f) else unreached, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(hop.symbol, contentDescription = null, tint = if (reached) ok else unreached, modifier = Modifier.size(20.dp))
                    }
                    HopLink(
                        visible = index < hops.lastIndex,
                        broken = brokenAfter != null && index == brokenAfter,
                        color = if (reached && (brokenAfter == null || index < brokenAfter)) ok else unreached,
                        bad = bad,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = hop.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (reached) MaterialTheme.colorScheme.onSurface else unreached,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun HopLink(
    visible: Boolean,
    broken: Boolean,
    color: Color,
    bad: Color,
    modifier: Modifier,
) {
    if (!visible) {
        Box(modifier.height(2.dp))
        return
    }
    if (broken) {
        // The right half of the hop where the path stopped carries the broken-link glyph; the next
        // hop's left half continues it as a red stub.
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Box(Modifier.width(4.dp).height(2.dp).background(bad))
            Icon(MaterialSymbols.LinkOff, contentDescription = null, tint = bad, modifier = Modifier.size(14.dp))
            Box(Modifier.width(4.dp).height(2.dp).background(bad))
        }
    } else {
        Box(modifier.height(2.dp).background(color.copy(alpha = 0.5f)))
    }
}
