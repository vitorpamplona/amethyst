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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.cordnGroup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * The zone a timed cordn event carries. java.time names a zone with no region by its offset
 * (`GMT+05:30`), which no cordn client accepts as a zone id, so the event went unbuilt.
 */
class CordnCalendarZoneTest {
    @Test
    fun `an IANA zone is sent as it is`() {
        assertEquals("Asia/Kolkata", cordnEventZone("Asia/Kolkata"))
        assertEquals("UTC", cordnEventZone("UTC"))
    }

    @Test
    fun `an offset zone is sent as no zone, and the event is still built`() {
        assertEquals("", cordnEventZone("GMT+05:30"))
        assertEquals("", cordnEventZone("+05:30"))
        assertNotNull(buildCordnCalendarEvent("Standup", allDay = false, start = 1_767_000_000L, end = 0L, location = "", description = "", zoneId = "GMT+05:30"))
    }
}
