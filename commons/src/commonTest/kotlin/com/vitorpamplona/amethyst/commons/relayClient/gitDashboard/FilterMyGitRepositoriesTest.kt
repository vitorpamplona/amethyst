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
package com.vitorpamplona.amethyst.commons.relayClient.gitDashboard

import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Your repositories" must reach the GRASP servers an announcement is hosted on: an account
 * whose outbox relays are only the app's defaults has a repository on relay.ngit.dev that the
 * dashboard otherwise never lists.
 */
class FilterMyGitRepositoriesTest {
    private val me = "a".repeat(64)
    private val outbox = RelayUrlNormalizer.normalizeOrNull("wss://outbox.example/")!!
    private val inbox = RelayUrlNormalizer.normalizeOrNull("wss://inbox.example/")!!

    @Test
    fun asksTheDefaultGraspRelaysForTheReadersOwnAnnouncements() {
        val filters = filterMyGitRepositories(me, setOf(outbox), emptySet(), null)

        val byAuthor = filters.filter { it.filter.authors == listOf(me) }
        assertEquals(setOf(outbox) + DEFAULT_GRASP_RELAYS, byAuthor.map { it.relay }.toSet())
        byAuthor.forEach {
            assertEquals(listOf(GitRepositoryEvent.KIND), it.filter.kinds, "kinds")
            assertNull(it.filter.since, "a relay without a cursor is asked for the whole history")
        }
    }

    @Test
    fun looksForRoleTagsOnTheGraspRelaysOnTopOfTheInboxAndOutboxOnes() {
        val filters = filterMyGitRepositories(me, setOf(outbox), setOf(inbox), null)

        val roleFilters = filters.filter { it.filter.tags != null }
        assertEquals(setOf(outbox, inbox) + DEFAULT_GRASP_RELAYS, roleFilters.map { it.relay }.toSet())
        roleFilters
            .groupBy { it.relay }
            .forEach { (relay, perRelay) ->
                assertEquals(
                    listOf("M", "m", "o"),
                    perRelay.map {
                        it.filter.tags!!
                            .keys
                            .single()
                    },
                    "one filter per role tag on every relay",
                )
            }
    }

    @Test
    fun aGraspRelayAlreadyAmongTheOutboxRelaysIsAskedOnce() {
        val relay = DEFAULT_GRASP_RELAYS.first()

        val filters = filterMyGitRepositories(me, setOf(relay), emptySet(), null)

        assertEquals(4, filters.count { it.relay == relay }, "one announcement filter and one per role tag")
    }

    @Test
    fun aCursorHeldForAGraspRelayBoundsItsRequest() {
        val relay = DEFAULT_GRASP_RELAYS.first()

        val filters = filterMyGitRepositories(me, emptySet(), emptySet(), mutableMapOf(relay to MutableTime(456L)))

        assertEquals(456L, filters.first { it.relay == relay }.filter.since)
    }

    @Test
    fun anEmptyPubkeyMakesNoFilters() {
        assertTrue(filterMyGitRepositories("", setOf(outbox), emptySet(), null).isEmpty())
    }
}
