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
package com.vitorpamplona.amethyst.commons.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.node.DelegatableNode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/**
 * [inner] (Material's ripple), with its hover layer shown only while [hoverAllowed] is true.
 *
 * The desktop hides hover while the wheel scrolls (so cards do not light up one after another as
 * they slide under a still pointer) and while its window is in the background. It used to do that
 * by swapping the theme's ripple configuration, but Material replaces every ripple when that
 * changes and the new ones never learn the pointer is already over a card: after a scroll the
 * card under the pointer drew no hover, or a stale one, until the pointer crossed into another.
 *
 * Here each ripple stays put and sees a filtered stream instead: hover enters and exits pass
 * through while allowed; when hover turns off, the card under the pointer gets an exit, and when
 * it turns back on, a fresh enter, so the drawn hover always matches the pointer.
 */
class HoverGatedIndication(
    private val inner: IndicationNodeFactory,
    private val hoverAllowed: State<Boolean>,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = inner.create(HoverGatedSource(interactionSource, hoverAllowed))

    override fun equals(other: Any?): Boolean = other is HoverGatedIndication && other.inner == inner && other.hoverAllowed === hoverAllowed

    override fun hashCode(): Int = 31 * inner.hashCode() + hoverAllowed.hashCode()
}

private class HoverGatedSource(
    private val upstream: InteractionSource,
    private val hoverAllowed: State<Boolean>,
) : InteractionSource {
    override val interactions: Flow<Interaction> =
        channelFlow {
            // Both coroutines run on the node's single UI dispatcher, so these need no locking.
            var pointerOver = false
            var shown: HoverInteraction.Enter? = null

            suspend fun show() {
                if (shown == null) {
                    val enter = HoverInteraction.Enter()
                    shown = enter
                    send(enter)
                }
            }

            suspend fun hide() {
                shown?.let {
                    shown = null
                    send(HoverInteraction.Exit(it))
                }
            }

            launch {
                snapshotFlow { hoverAllowed.value }.collect { allowed ->
                    if (!allowed) {
                        hide()
                    } else if (pointerOver) {
                        show()
                    }
                }
            }

            upstream.interactions.collect { interaction ->
                when (interaction) {
                    is HoverInteraction.Enter -> {
                        pointerOver = true
                        if (hoverAllowed.value) show()
                    }

                    is HoverInteraction.Exit -> {
                        pointerOver = false
                        hide()
                    }

                    else -> {
                        send(interaction)
                    }
                }
            }
        }
}
