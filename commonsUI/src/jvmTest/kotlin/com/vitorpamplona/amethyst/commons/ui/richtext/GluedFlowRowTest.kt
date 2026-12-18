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
package com.vitorpamplona.amethyst.commons.ui.richtext

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.richtext.GluedSegment
import com.vitorpamplona.amethyst.commons.richtext.RegularTextSegment
import com.vitorpamplona.amethyst.commons.richtext.Segment
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Words are boxes named `<letter><width>`, 10 high; the line is 100 wide and a space is 5. */
@OptIn(ExperimentalTestApi::class)
class GluedFlowRowTest {
    private fun word(name: String) = RegularTextSegment(name)

    private fun glued(vararg names: String) = GluedSegment(names.map(::word).toPersistentList())

    private fun assertPlaced(
        words: List<Segment>,
        expected: Map<String, Pair<Int, Int>>,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalLayoutDirection provides direction) {
                Box(Modifier.width(100.dp)) {
                    GluedFlowRow(GluedWords.of(words)!!, 5.dp, Modifier.width(100.dp)) {
                        Box(
                            Modifier.testTag(it.segmentText).size(
                                it.segmentText
                                    .drop(1)
                                    .toInt()
                                    .dp,
                                10.dp,
                            ),
                        )
                    }
                }
            }
        }
        val placed =
            expected.mapValues { (tag, _) ->
                val bounds = onNodeWithTag(tag).getUnclippedBoundsInRoot()
                bounds.left.value.toInt() to bounds.top.value.toInt()
            }
        assertEquals(expected, placed)
    }

    @Test
    fun onlyGluedPartsTouch() =
        assertPlaced(
            listOf(word("a20"), glued("b30", "c2"), word("d20")),
            mapOf("a20" to (0 to 0), "b30" to (25 to 0), "c2" to (55 to 0), "d20" to (62 to 0)),
        )

    @Test
    fun aGluedWordMovesToTheNextLineWhole() =
        assertPlaced(
            listOf(word("a60"), glued("b34", "c2"), word("d20")),
            mapOf("a60" to (0 to 0), "b34" to (0 to 10), "c2" to (34 to 10), "d20" to (41 to 10)),
        )

    @Test
    fun aPartAsWideAsTheLineLetsItsNeighboursShareTheirs() =
        assertPlaced(
            listOf(word("a20"), glued("b10", "c100", "d2"), word("e20")),
            mapOf("a20" to (0 to 0), "b10" to (25 to 0), "c100" to (0 to 10), "d2" to (0 to 20), "e20" to (7 to 20)),
        )

    @Test
    fun rightToLeftIsMirrored() =
        assertPlaced(
            listOf(glued("b30", "c2"), word("d20")),
            mapOf("b30" to (70 to 0), "c2" to (68 to 0), "d20" to (43 to 0)),
            LayoutDirection.Rtl,
        )

    @Test
    fun aParagraphWithNothingGluedKeepsTheFlowRow() = assertNull(GluedWords.of(listOf(word("a20"), word("b20"))))
}
