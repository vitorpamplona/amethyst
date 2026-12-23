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
package com.vitorpamplona.amethyst.commons.viewmodels

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CordnGroupDraftTest {
    private val one = "1".repeat(64)
    private val two = "2".repeat(64)

    @Test
    fun theOnlyCoordinatorIsPreselected() {
        val draft = CordnGroupDraft()
        draft.preselectOnly(listOf(one))
        assertEquals(one, draft.selected)
    }

    @Test
    fun severalCoordinatorsLeaveTheChoiceOpen() {
        val draft = CordnGroupDraft()
        draft.preselectOnly(listOf(one, two))
        assertNull(draft.selected)
    }

    @Test
    fun aChoiceTheUserMadeIsNotOverruled() {
        val draft = CordnGroupDraft()
        // "Use a different one": the manual fields, picked by hand.
        draft.userPicked = true
        draft.preselectOnly(listOf(one))
        assertNull(draft.selected)

        val typing = CordnGroupDraft()
        typing.pubKeyInput = "npub1..."
        typing.preselectOnly(listOf(one))
        assertNull(typing.selected)
    }

    @Test
    fun clearingTheDraftPreselectsAgainNextTime() {
        val draft = CordnGroupDraft()
        draft.preselectOnly(listOf(one))
        draft.clear()
        assertNull(draft.selected)
        draft.preselectOnly(listOf(one))
        assertEquals(one, draft.selected)
    }
}
