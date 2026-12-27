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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.search.SearchQuery
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchRankingTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://search.example.com")!!
    private var ids = 0

    private fun id() = (++ids).toString(16).padStart(64, '0')

    private fun profile(
        person: Int,
        content: String,
        createdAt: Long = 100,
    ) = MetadataEvent(id(), key(person), createdAt, emptyArray(), content, "")

    private fun key(person: Int): HexKey = person.toString(16).padStart(64, 'a')

    private fun note(
        text: String,
        createdAt: Long,
    ): Event = TextNoteEvent(id(), key(1), createdAt, emptyArray(), text, "")

    @Test
    fun theNameItselfComesBeforeWhoMerelyMentionsIt() {
        val events =
            listOf(
                profile(1, """{"name":"someone","about":"friend of jack"}"""),
                profile(2, """{"name":"blackjack"}"""),
                profile(3, """{"name":"uncle jack"}"""),
                profile(4, """{"name":"jackson"}"""),
                profile(5, """{"name":"bob","nip05":"jack@example.com"}"""),
                profile(6, """{"name":"Jack"}"""),
                profile(7, "not json"),
            )

        assertEquals(listOf(6, 4, 3, 2, 5, 1, 7).map(::key), SearchRanking.profiles(events.map { relay to it }, "jack").map { it.pubKey })
    }

    @Test
    fun onlyTheNewestProfileOfAPersonCounts() {
        val events = listOf(profile(1, """{"name":"jack"}""", 100), profile(1, """{"name":"renamed"}""", 200), profile(2, """{"name":"jackie"}"""))

        assertEquals(listOf(2, 1).map(::key), SearchRanking.profiles(events.map { relay to it }, "jack").map { it.pubKey })
    }

    @Test
    fun whoMostRelaysReturnComesBeforeWhoCopiedTheName() {
        val real = profile(1, """{"name":"jack"}""")
        val copies = (2..5).map { profile(it, """{"name":"jack"}""") }
        val other = RelayUrlNormalizer.normalizeOrNull("wss://other.example.com")!!

        val received = copies.map { relay to it } + listOf(relay to real, other to real, other to profile(6, """{"name":"jack"}"""))

        assertEquals(key(1), SearchRanking.profiles(received, "jack").first().pubKey)
    }

    @Test
    fun notesWithoutWordsAreNewestFirst() {
        val events = listOf(note("a", 1), note("b", 3), note("c", 2))

        assertEquals(listOf(3L, 2L, 1L), SearchRanking.notes(events, SearchQuery()).map { it.createdAt })
    }

    @Test
    fun aNoteWithTheWordsBeatsANewerOneWithout() {
        val events = listOf(note("nothing of the sort", 300), note("bitcoin and bitcoin", 100))

        assertEquals("bitcoin and bitcoin", SearchRanking.notes(events, SearchQuery(text = "bitcoin")).first().content)
    }

    @Test
    fun anAuthorsRelaysCountOnlyWhenTheySaySearchWorks() =
        runTest {
            val (search, plain, mute) = listOf("search", "plain", "mute").map { RelayUrlNormalizer.normalizeOrNull("wss://$it.example.com")!! }

            val picked =
                SearchRanking.relaysOfAuthors(
                    authors = listOf(key(1)),
                    writeRelaysOf = { authors -> authors.associateWith { listOf(search, plain, mute) } },
                    infoOf = { relay ->
                        when (relay) {
                            search -> Nip11RelayInformation(supported_nips = listOf("1", "50"))
                            plain -> Nip11RelayInformation(supported_nips = listOf("1"))
                            else -> awaitCancellation()
                        }
                    },
                )

            assertEquals(setOf(search), picked.relays)
            assertTrue(picked.coverAll)
        }

    @Test
    fun authorsWhoseRelaysCantSearchNeedTheUsualOnesToo() =
        runTest {
            val (search, plain) = listOf("search", "plain").map { RelayUrlNormalizer.normalizeOrNull("wss://$it.example.com")!! }
            var lookups = 0

            suspend fun relaysOf(vararg people: Int) =
                SearchRanking.relaysOfAuthors(
                    authors = people.map(::key),
                    writeRelaysOf = { authors -> authors.associateWith { if (it == key(1)) listOf(plain) else listOf(search) }.also { lookups++ } },
                    infoOf = { Nip11RelayInformation(supported_nips = if (it == search) listOf("50") else listOf("1")) },
                )

            val mixed = relaysOf(1, 2)
            assertEquals(setOf(search), mixed.relays)
            assertFalse(mixed.coverAll, "nobody would look for what the first one wrote")
            assertEquals(1, lookups, "all authors are looked up at once")

            assertTrue(relaysOf(2, 3).coverAll)
            assertFalse(relaysOf(*(2..12).toList().toIntArray()).coverAll, "the eleventh author is not looked up")
        }
}
