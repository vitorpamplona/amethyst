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
package com.vitorpamplona.amethyst.commons.model.concord

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConcordInboxStatesTest {
    @Test
    fun startsEmpty() {
        val states = ConcordInboxStates()
        assertFalse(states.isHidden("c1"))
        assertFalse(states.isMuted("c1"))
        assertFalse(states.isBlocked("c1"))
    }

    @Test
    fun setsAndUnsetsIndependently() {
        val states = ConcordInboxStates()
        states.setHidden("c1", true)
        states.setMuted("c1", true)
        states.setBlocked("c1", true)
        assertTrue(states.isHidden("c1"))
        assertTrue(states.isMuted("c1"))
        assertTrue(states.isBlocked("c1"))

        // Unhiding must not lift the mute or the block: they answer different questions.
        states.setHidden("c1", false)
        assertFalse(states.isHidden("c1"))
        assertTrue(states.isMuted("c1"))
        assertTrue(states.isBlocked("c1"))

        states.setBlocked("c1", false)
        assertFalse(states.isBlocked("c1"))
        assertTrue(states.isMuted("c1"))
    }

    @Test
    fun flowsEmitTheSameAnswer() {
        val states = ConcordInboxStates()
        states.setMuted("c1", true)
        assertEquals(setOf("c1"), states.muted.value)
        states.setMuted("c1", false)
        assertEquals(emptySet(), states.muted.value)
    }

    @Test
    fun restoreReplacesAllThreeSets() {
        val states = ConcordInboxStates()
        states.setHidden("old", true)
        states.restore(hiddenIds = setOf("c1"), mutedIds = setOf("c2"), blockedIds = setOf("c3"))
        assertTrue(states.isHidden("c1"))
        assertFalse(states.isHidden("old"))
        assertTrue(states.isMuted("c2"))
        assertTrue(states.isBlocked("c3"))
    }
}
