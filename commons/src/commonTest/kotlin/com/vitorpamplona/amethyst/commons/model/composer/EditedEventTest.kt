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
package com.vitorpamplona.amethyst.commons.model.composer

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditedEventTest {
    private val author = "a".repeat(64)
    private val address = Address(31923, author, "party")
    private val cache = mutableMapOf<Address, Event>()
    private val edited = EditedEvent({ it }, cache::get)

    private fun version(createdAt: Long) = Event("$createdAt".padStart(64, '0'), author, createdAt, 31923, arrayOf(arrayOf("d", "party")), "", "")

    @Test
    fun theOriginalOutlivesTheCache() {
        cache[address] = version(1)
        assertEquals(1, edited.open(address)?.createdAt)
        cache.clear()
        assertEquals(1, edited.newest()?.createdAt)
        assertFalse(edited.isMissing)
    }

    @Test
    fun aNewerVersionThatArrivedMeanwhileIsTheOneEdited() {
        cache[address] = version(1)
        edited.open(address)
        cache[address] = version(2)
        assertNull(edited.open(address), "the form is filled once")
        assertEquals(2, edited.newest()?.createdAt)
    }

    @Test
    fun anEditWithoutItsOriginalIsNotANewEvent() {
        assertNull(edited.open(address))
        assertTrue(edited.isEditing)
        assertTrue(edited.isMissing)
        cache[address] = version(1)
        assertEquals(1, edited.open(address)?.createdAt)
        assertFalse(edited.isMissing)
    }

    @Test
    fun aNewEventIsNotAnEdit() {
        assertFalse(edited.isEditing)
        assertFalse(edited.isMissing)
        assertNull(edited.newest())
    }
}
