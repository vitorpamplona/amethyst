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
package com.vitorpamplona.amethyst.commons.geocaches

import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheTemplates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The geocache logs and owner revisions the app's cache screen and `amy geocache` both build. */
class GeocacheTemplatesTest {
    private val owner = "1".repeat(64)

    private fun listing(vararg extra: Array<String>) = GeocacheListingEvent("a".repeat(64), owner, 100, arrayOf(arrayOf("d", "cache1"), arrayOf("name", "Oak")) + extra, "Under the oak", "0".repeat(128))

    @Test
    fun aLogCommentRepliesToTheCache() {
        val template = GeocacheTemplates.log(GeocacheTemplates.LogType.DNF, "  looked everywhere ", listing())
        assertEquals("looked everywhere", template.content)
        assertTrue(template.tags.any { it[0] == "A" && it[1] == "37516:$owner:cache1" }, template.tags.joinToString { it.toList().toString() })
        assertEquals(GeocacheTemplates.LogType.MAINTENANCE, GeocacheTemplates.parseLogType("Maintenance"))
        assertNull(GeocacheTemplates.parseLogType("found"))
    }

    @Test
    fun archivingIsANewRevisionOnce() {
        val archived = assertNotNull(GeocacheTemplates.archive(listing()))
        assertEquals("cache1", archived.tags.first { it[0] == "d" }[1])
        assertTrue(archived.tags.any { it[0] == "t" && it[1] == "archived" })
    }

    @Test
    fun noFirstToFindLockWithoutAFinder() {
        assertNull(GeocacheTemplates.lockFirstToFind(listing(), emptyList()))
    }

    @Test
    fun aFoundLogAppendsTheAnswerAndCarriesItsWarningAndExpiration() {
        val cache = Address(37516, owner, "cache1")
        val template =
            GeocacheTemplates.foundLog(
                message = " Found it ",
                cache = cache,
                missionAnswer = " 42 ",
                images = listOf("https://img.example/a.jpg"),
                contentWarning = "spoiler",
                expiration = 1_900_000_000L,
            )
        assertEquals(GeocacheFoundLogEvent.KIND, template.kind)
        assertEquals("Found it\n\n42", template.content)
        assertTrue(template.tags.any { it[0] == "a" && it[1] == cache.toValue() }, template.tags.joinToString { it.toList().toString() })
        assertEquals("spoiler", template.tags.first { it[0] == "content-warning" }[1])
        assertEquals("1900000000", template.tags.first { it[0] == "expiration" }[1])

        val plain = GeocacheTemplates.foundLog("", cache, missionAnswer = "42")
        assertEquals("42", plain.content)
        assertTrue(plain.tags.none { it[0] == "content-warning" || it[0] == "expiration" })
    }
}
