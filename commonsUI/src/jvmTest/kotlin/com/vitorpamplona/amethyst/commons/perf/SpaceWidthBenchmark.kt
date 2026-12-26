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
package com.vitorpamplona.amethyst.commons.perf

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.model.ImmutableListOfLists
import com.vitorpamplona.amethyst.commons.richtext.RichTextParser
import kotlin.test.Test

/**
 * What the first perf commit moved off the per-paragraph / main-thread path, measured.
 *
 * Opt-in: `SMALL_FIXES_BENCH=1 ./gradlew :commonsUI:jvmTest --tests "*.SpaceWidthBenchmark" -i`
 */
class SpaceWidthBenchmark {
    private val enabled = System.getenv("SMALL_FIXES_BENCH") != null
    private var sink: Any? = null

    private inline fun measure(
        label: String,
        reps: Int,
        block: () -> Any?,
    ) {
        repeat(reps) { sink = block() }
        val samples = DoubleArray(7)
        for (s in samples.indices) {
            val t0 = System.nanoTime()
            repeat(reps) { sink = block() }
            samples[s] = (System.nanoTime() - t0).toDouble() / reps
        }
        samples.sort()
        println("  %-60s %10.0f ns/op".format(label, samples[3]))
    }

    @Test
    fun spaceWidthPerParagraph() {
        if (!enabled) return
        // A scene registers the desktop text implementation the resolver needs.
        val scene = ImageComposeScene(width = 10, height = 10) {}
        val resolver = createFontFamilyResolver()
        val density = Density(2.75f)
        val style = TextStyle(fontSize = 16.sp)
        val locale = LocaleList("en-US")
        println("== space width, what each paragraph of each card paid before the memo")
        measure("new TextMeasurer + measure(\" \")", 5_000) {
            TextMeasurer(resolver, locale, density, LayoutDirection.Ltr, 1).measure(" ", style).size.width
        }
        scene.close()
    }

    @Test
    fun uncitedHashtagsParse() {
        if (!enabled) return
        val content =
            "Spent the morning hiking near the lake with friends, the weather was perfect and the views were " +
                "amazing. Took a lot of pictures https://example.com/a.jpg and a short video " +
                "https://example.com/b.mp4 #hiking #outdoors\n\nnostr:npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z " +
                "thanks for the tip! Next week we go again, who is in? #nostr #weekend"
        val tags = ImmutableListOfLists(arrayOf(arrayOf("t", "hiking"), arrayOf("t", "outdoors"), arrayOf("t", "nostr"), arrayOf("t", "photography")))
        println("== uncited-hashtags parse (a cache miss), now off the main thread")
        measure("RichTextParser().parseText(typical 400-char note)", 5_000) {
            RichTextParser().parseText(content, tags, null)
        }
    }
}
