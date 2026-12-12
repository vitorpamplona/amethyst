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
package com.vitorpamplona.amethyst.commons.ui.navigation.dock

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bars that claim a panel's header at once: the header shows the newest, and gets the others back. */
class PanelHeaderSlotTest {
    private val first: @Composable RowScope.() -> Unit = {}
    private val second: @Composable RowScope.() -> Unit = {}
    private val ownerA = Any()
    private val ownerB = Any()

    @Test
    fun theNewestClaimShows() {
        val slot = PanelHeaderSlot()
        slot.claim(ownerA, first, {}, null)
        slot.claim(ownerB, second, {}, null)
        assertSame(second, slot.title)
    }

    @Test
    fun theOneLeavingHandsTheHeaderBack() {
        // A pinned screen opened B, then went back: B leaves while A stays.
        val slot = PanelHeaderSlot()
        slot.claim(ownerA, first, {}, null)
        slot.claim(ownerB, second, {}, null)
        slot.release(ownerB)
        assertSame(first, slot.title)
    }

    @Test
    fun anOlderClaimLeavingKeepsTheNewest() {
        // A pinned screen opened B, and A, animating out, recomposed once more before it left.
        val slot = PanelHeaderSlot()
        slot.claim(ownerA, first, {}, null)
        slot.claim(ownerB, second, {}, null)
        slot.claim(ownerA, first, {}, null)
        slot.release(ownerA)
        assertSame(second, slot.title)
        assertTrue(slot.claimed)
    }

    @Test
    fun theLastOneLeavingClearsIt() {
        val slot = PanelHeaderSlot()
        slot.claim(ownerA, first, {}, null)
        slot.release(ownerA)
        assertNull(slot.title)
        assertFalse(slot.claimed)
    }
}
