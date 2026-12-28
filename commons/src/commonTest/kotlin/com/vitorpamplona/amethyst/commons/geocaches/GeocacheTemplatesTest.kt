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

import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheHuntTemplates
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheTemplates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationListEvent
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

    private fun full(vararg extra: Array<String>) = listing(arrayOf("g", "ezs42e44y"), arrayOf("D", "2"), arrayOf("T", "3"), arrayOf("S", "small"), arrayOf("t", "traditional"), arrayOf("x-other", "kept"), *extra)

    @Test
    fun anEditKeepsTheArchiveMarkAndForeignTags() {
        val cache = full(arrayOf("t", "archived"))
        val template = GeocacheTemplates.listing(GeocacheTemplates.detailsOf(cache).copy(name = "Elm", difficulty = 5), cache, now = 1)
        assertEquals(101, template.createdAt)
        assertEquals("Elm", template.tags.single { it[0] == "name" }[1])
        assertEquals("5", template.tags.single { it[0] == "D" }[1])
        assertEquals("3", template.tags.single { it[0] == "T" }[1])
        assertEquals(
            setOf("traditional", "archived"),
            template.tags
                .filter { it[0] == "t" }
                .map { it[1] }
                .toSet(),
        )
        assertTrue(template.tags.any { it[0] == "x-other" })
        assertEquals("Under the oak", template.content)
    }

    @Test
    fun unarchivingTakesOnlyTheMarkOut() {
        assertNull(GeocacheTemplates.unarchive(full()))
        val back = assertNotNull(GeocacheTemplates.unarchive(full(arrayOf("t", "archived"))))
        assertEquals(listOf("traditional"), back.tags.filter { it[0] == "t" }.map { it[1] })
    }

    @Test
    fun aHintIsScrambledOnTheWireAndReadBackPlain() {
        val new = GeocacheTemplates.listing(GeocacheTemplates.Listing(name = "Oak", description = "", geohash = "ezs42e44y", hint = "under the rock"))
        val hint = new.tags.single { it[0] == "hint" }[1]
        assertEquals("haqre gur ebpx", hint)
        assertEquals("under the rock", GeocacheTemplates.detailsOf(full(arrayOf("hint", hint))).hint)
    }

    @Test
    fun aCacheNeedsANameAndAPreciseSpot() {
        val good = GeocacheTemplates.Listing(name = "Oak", description = "", geohash = "ezs42e44y")
        assertNull(GeocacheTemplates.problem(good))
        assertEquals(GeocacheTemplates.Problem.NO_NAME, GeocacheTemplates.problem(good.copy(name = " ")))
        assertEquals(GeocacheTemplates.Problem.LOCATION_TOO_COARSE, GeocacheTemplates.problem(good.copy(geohash = "ez")))
        assertEquals(GeocacheTemplates.Problem.NOT_A_GEOHASH, GeocacheTemplates.problem(good.copy(geohash = "aaaaaaaaa")))
        assertEquals(GeocacheTemplates.Problem.RATING_OUT_OF_RANGE, GeocacheTemplates.problem(good.copy(terrain = 6)))
    }

    @Test
    fun aHuntKeepsItsOrderHintsAndOtherReferences() {
        fun cache(id: String) = Address(37516, owner, id)
        val hunt =
            GeocacheCurationListEvent(
                "b".repeat(64),
                owner,
                100,
                arrayOf(arrayOf("d", "h"), arrayOf("title", "Walk"), arrayOf("a", cache("a").toValue(), "wss://hint.example.com"), arrayOf("a", cache("b").toValue()), arrayOf("a", "30023:$owner:guide")),
                "",
                "0".repeat(128),
            )
        assertNull(GeocacheHuntTemplates.withCache(hunt, cache("a")))
        assertNull(GeocacheHuntTemplates.withoutCache(hunt, cache("z")))
        assertNull(GeocacheHuntTemplates.withCacheAt(hunt, cache("a"), 0))
        val moved = assertNotNull(GeocacheHuntTemplates.withCacheAt(hunt, cache("a"), 5))
        assertEquals(
            listOf(listOf("a", cache("b").toValue()), listOf("a", cache("a").toValue(), "wss://hint.example.com"), listOf("a", "30023:$owner:guide")),
            moved.tags.filter { it[0] == "a" }.map { it.toList() },
        )
        assertEquals(listOf(cache("b").toValue()), assertNotNull(GeocacheHuntTemplates.withoutCache(hunt, cache("a"))).tags.filter { it[0] == "a" && it[1].startsWith("37516") }.map { it[1] })
    }

    @Test
    fun aFoundLogAppendsTheAnswerAndCarriesItsWarningAndExpiration() {
        val cache = listing()
        val template =
            GeocacheTemplates.found(
                listing = cache,
                message = " Found it ",
                missionAnswer = " 42 ",
                images = listOf("https://img.example/a.jpg"),
                contentWarning = "spoiler",
                expiration = 1_900_000_000L,
            )
        assertEquals(GeocacheFoundLogEvent.KIND, template.kind)
        assertEquals("Found it\n\n42", template.content)
        assertTrue(template.tags.any { it[0] == "a" && it[1] == cache.address().toValue() }, template.tags.joinToString { it.toList().toString() })
        assertEquals("spoiler", template.tags.first { it[0] == "content-warning" }[1])
        assertEquals("1900000000", template.tags.first { it[0] == "expiration" }[1])

        val plain = GeocacheTemplates.found(cache, "", missionAnswer = "42")
        assertEquals("42", plain.content)
        assertTrue(plain.tags.none { it[0] == "content-warning" || it[0] == "expiration" })
    }
}
