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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.claudecode.ApprovalCard
import com.vitorpamplona.amethyst.commons.claudecode.CardCountKey
import com.vitorpamplona.amethyst.commons.claudecode.CardKey
import com.vitorpamplona.amethyst.commons.claudecode.CardText
import java.text.NumberFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The approval cards worded from string resources: every sentence resolves, and a card reads as one. */
class ApprovalCardTextTest {
    private fun render(cards: List<ApprovalCard>): List<String> {
        val out = mutableListOf<String>()
        val scene = ImageComposeScene(10, 10, Density(1f)) { cards.forEach { out += approvalCardText(it) } }
        try {
            scene.render()
        } finally {
            scene.close()
        }
        return out
    }

    private val filler = listOf("A1", "A2", "A3", "A4").map { CardText.Verbatim(it) }

    @Test
    fun everySentenceResolvesWithNoPlaceholderLeft() {
        val keys = CardKey.entries.map { ApprovalCard(listOf(CardText.Text(it, filler))) }
        val counts = CardCountKey.entries.flatMap { key -> listOf(1L, 5L).map { ApprovalCard(listOf(CardText.Count(key, it, filler))) } }
        val texts = render(keys + counts)
        assertEquals(keys.size + counts.size, texts.size)
        texts.forEachIndexed { i, text ->
            assertTrue(text.isNotBlank(), "card $i is empty")
            assertFalse(Regex("%\\d+\\$[ds]").containsMatchIn(text), "card $i keeps a placeholder: $text")
        }
    }

    @Test
    fun aCardReadsAsItsSentencesWithTheDataInThem() {
        val zap =
            ApprovalCard(
                listOf(
                    CardText.Text(
                        CardKey.ZAP_NOTE,
                        listOf(
                            CardText.Count(CardCountKey.SATS, 21_000),
                            CardText.Text(CardKey.NOTE_BY, listOf(CardText.Verbatim("Alice"), CardText.Verbatim("gm"))),
                        ),
                    ),
                    CardText.Text(CardKey.COMMENT, listOf(CardText.Verbatim("great post"))),
                ),
            )
        val setting =
            ApprovalCard(
                listOf(
                    CardText.Text(
                        CardKey.SETTING_CHANGE,
                        listOf(
                            CardText.Verbatim("Theme"),
                            CardText.Text(CardKey.SETTING_OFF),
                            CardText.Text(CardKey.SETTING_CHOICE, listOf(CardText.Verbatim("DARK"), CardText.Verbatim("always dark"))),
                        ),
                    ),
                ),
            )
        val lists =
            ApprovalCard(
                listOf(
                    CardText.Text(CardKey.BEFORE, listOf(CardText.Items(emptyList()))),
                    CardText.Text(CardKey.AFTER, listOf(CardText.Items(listOf(CardText.Verbatim("wss://a.com"), CardText.Verbatim("wss://b.com"))))),
                ),
            )
        val one = ApprovalCard(listOf(CardText.Count(CardCountKey.SATS, 1)))
        val (zapText, settingText, listsText, oneText) = render(listOf(zap, setting, lists, one))
        assertEquals("Zap ${NumberFormat.getIntegerInstance().format(21_000)} sats for Alice's note “gm”\nComment: great post", zapText)
        assertEquals("Theme: off → DARK (always dark)", settingText)
        assertEquals("Before: (none)\nAfter: wss://a.com, wss://b.com", listsText)
        assertEquals("1 sat", oneText)
    }
}
