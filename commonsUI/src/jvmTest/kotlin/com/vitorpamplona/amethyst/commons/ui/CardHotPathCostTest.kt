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
package com.vitorpamplona.amethyst.commons.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.content.markdown.MarkdownFootnotes
import com.vitorpamplona.amethyst.commons.model.ImmutableListOfLists
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.chats_history_relays
import com.vitorpamplona.amethyst.commons.resources.show_more
import com.vitorpamplona.amethyst.commons.richtext.CachedRichTextParser
import com.vitorpamplona.amethyst.commons.richtext.ExpandableTextCutOffCalculator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.LocalResourceReader
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Measurements, for the record, of the small per-card costs the feed's cards paid on every bind or
 * frame: each test prints the old pattern's cost beside the new one's. The few assertions pin the
 * behaviour the measurement relies on.
 */
@OptIn(ExperimentalResourceApi::class)
class CardHotPathCostTest {
    private fun median(
        runs: Int,
        block: () -> Unit,
    ): Long {
        repeat(runs) { block() }
        val times =
            LongArray(runs) {
                val start = System.nanoTime()
                block()
                System.nanoTime() - start
            }
        times.sort()
        return times[runs / 2]
    }

    private fun scene(
        frames: Int = 1,
        content: @Composable () -> Unit,
    ) {
        val scene = ImageComposeScene(400, 800, Density(1f), content = content)
        try {
            repeat(frames) { scene.render(it * 16_000_000L) }
        } finally {
            scene.close()
        }
    }

    @Test
    fun stringsThroughTheCacheVersusTheLibrary() {
        val sites = 200
        val library =
            median(21) {
                scene {
                    CompositionLocalProvider(LocalResourceReader provides CachingStringsReader.over(LocalResourceReader.current)) {
                        Column { repeat(sites) { Text(stringResource(Res.string.show_more)) } }
                    }
                }
            }
        val cached =
            median(21) {
                scene {
                    CompositionLocalProvider(LocalResourceReader provides CachingStringsReader.over(LocalResourceReader.current)) {
                        Column { repeat(sites) { Text(stringRes(Res.string.show_more)) } }
                    }
                }
            }
        println("Strings, $sites call sites composed: stringResource median ${library / 1000} us, stringRes median ${cached / 1000} us")
    }

    @Test
    fun pluralsThroughTheCacheVersusTheLibrary() {
        val sites = 200
        val library =
            median(21) {
                scene {
                    CompositionLocalProvider(LocalResourceReader provides CachingStringsReader.over(LocalResourceReader.current)) {
                        Column { repeat(sites) { Text(pluralStringResource(Res.plurals.chats_history_relays, it % 5, it % 5)) } }
                    }
                }
            }
        val cached =
            median(21) {
                scene {
                    CompositionLocalProvider(LocalResourceReader provides CachingStringsReader.over(LocalResourceReader.current)) {
                        Column { repeat(sites) { Text(pluralStringRes(Res.plurals.chats_history_relays, it % 5, it % 5)) } }
                    }
                }
            }
        println("Plurals, $sites call sites composed: pluralStringResource median ${library / 1000} us, pluralStringRes median ${cached / 1000} us")
    }

    // ExpandableTextViewer's crop (collapsedPreviewText), spelled out so this file needs no commit of its own.
    private fun collapsedPreviewText(content: String) = MarkdownFootnotes.crop(content, ExpandableTextCutOffCalculator.indexToCutOff(content))

    @Test
    fun aLongNoteMissedThePrefetchedParse() {
        val longNote = (1..80).joinToString(" ") { "word$it https://example.com/image$it.jpg" }
        val shown = collapsedPreviewText(longNote)
        // The prefetcher parsed `longNote`, the card `shown`: two cache keys.
        assertTrue(shown.length < longNote.length)

        var i = 0
        val parse =
            median(51) {
                // A fresh start each time (the crop keeps the start), so each one misses, as on the card's bind.
                CachedRichTextParser.parseText(collapsedPreviewText("#t${i++} $longNote"), ImmutableListOfLists<String>(emptyArray()), null)
            }
        println("A long note's preview parsed on the UI thread on a cache miss: median ${parse / 1000} us (${shown.length} of ${longNote.length} chars)")
    }

    @Composable
    private fun OldFollowBadge(
        follows: StateFlow<Set<String>>,
        user: String,
        compositions: IntArray,
    ) {
        val all by follows.collectAsState()
        SideEffect { compositions[0]++ }
        Text(if (user in all) "F" else "")
    }

    @Composable
    private fun NewFollowBadge(
        follows: StateFlow<Set<String>>,
        user: String,
        compositions: IntArray,
    ) {
        val isFollowing by
            remember(follows, user) { follows.map { user in it }.distinctUntilChanged() }
                .collectAsState(user in follows.value)
        SideEffect { compositions[0]++ }
        Text(if (isFollowing) "F" else "")
    }

    @Test
    fun aFollowListUpdateRecomposesOnlyTheAvatarsItChanges() {
        val avatars = 50
        val updates = 5
        for (old in listOf(true, false)) {
            val follows = MutableStateFlow(setOf("u0"))
            val compositions = IntArray(1)
            val scene =
                ImageComposeScene(400, 800, Density(1f)) {
                    Column {
                        repeat(avatars) {
                            if (old) OldFollowBadge(follows, "u$it", compositions) else NewFollowBadge(follows, "u$it", compositions)
                        }
                    }
                }
            try {
                scene.render(0)
                val first = compositions[0]
                // The user follows someone not on screen, five times.
                repeat(updates) {
                    follows.value = follows.value + "off-screen-$it"
                    runBlocking { delay(50) }
                    scene.render((it + 1) * 16_000_000L)
                }
                println("Follow badges ($avatars on screen, $updates unrelated follow-list updates): ${if (old) "whole set" else "per-user Boolean"} ${compositions[0] - first} recompositions")
                if (!old) assertEquals(0, compositions[0] - first)
            } finally {
                scene.close()
            }
        }
    }

    @Composable
    private fun OldPulse(compositions: IntArray) {
        val alpha by rememberInfiniteTransition().animateFloat(
            0.35f,
            1f,
            infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        )
        SideEffect { compositions[0]++ }
        Box(Modifier.size(8.dp).background(Color.Red.copy(alpha = alpha)))
    }

    @Composable
    private fun NewPulse(compositions: IntArray) {
        val alpha: State<Float> =
            rememberInfiniteTransition().animateFloat(
                0.35f,
                1f,
                infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
            )
        SideEffect { compositions[0]++ }
        Box(Modifier.size(8.dp).drawBehind { drawCircle(Color.Red, alpha = alpha.value) })
    }

    @Test
    fun pulsesReadInDrawDoNotRecompose() {
        val frames = 60
        val old = IntArray(1)
        val new = IntArray(1)
        scene(frames) { OldPulse(old) }
        scene(frames) { NewPulse(new) }
        println("Pulsing dot over $frames frames: read in composition ${old[0]} compositions, read in draw ${new[0]}")
        assertEquals(1, new[0])
        assertTrue(old[0] > frames / 2)
    }
}
