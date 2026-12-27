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
package com.vitorpamplona.amethyst.commons.nip34Git.health

import com.vitorpamplona.amethyst.commons.nip34Git.health.GitRepositoryHealth.Advertised
import com.vitorpamplona.amethyst.commons.nip34Git.health.GitRepositoryHealth.Copy
import com.vitorpamplona.amethyst.commons.nip34Git.health.GitRepositoryHealth.RefState
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.utils.Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitRepositoryHealthTest {
    private val owner = "a".repeat(64)
    private val npub = Hex.decode(owner).toNpub()
    private val c1 = "1".repeat(40)
    private val c2 = "2".repeat(40)
    private val hosts = listOf("one.example", "two.example", "three.example")

    private fun url(host: String) = "https://$host/$npub/app.git"

    private fun relay(host: String) = RelayUrlNormalizer.normalize("wss://$host")

    private fun announcement(
        id: String,
        at: Long,
    ) = GitRepositoryEvent(id.repeat(64), owner, at, arrayOf(arrayOf("d", "app"), arrayOf("clone", *hosts.map(::url).toTypedArray()), arrayOf("relays", *hosts.map { "wss://$it" }.toTypedArray())), "", "")

    private fun state(
        id: String,
        at: Long,
        vararg refs: Array<String>,
    ) = GitRepositoryStateEvent(id.repeat(64), owner, at, arrayOf(arrayOf("d", "app"), *refs), "", "")

    @Test
    fun eachServerIsJudgedByItsOwnCopies() {
        val old = announcement("1", 10)
        val now = announcement("2", 20)
        val signed = state("3", 20, arrayOf("refs/heads/main", c2), arrayOf("refs/tags/v1", c1), arrayOf("refs/tags/v1^{}", c2), arrayOf("refs/heads/new", c1))
        val servers =
            GitRepositoryHealth.of(
                announcements = listOf(now),
                state = signed,
                seen = listOf(relay("one.example") to now, relay("one.example") to signed, relay("two.example") to old),
                answered = setOf(relay("one.example"), relay("two.example")),
                advertised =
                    mapOf(
                        url("one.example") to Advertised(mapOf("HEAD" to c2, "refs/heads/main" to c2, "refs/tags/v1" to c1, "refs/heads/new" to c1)),
                        url("two.example") to Advertised(mapOf("refs/heads/main" to c1, "refs/tags/v1" to c1, "refs/heads/extra" to c1, "refs/nostr/abc" to c1)),
                        url("three.example") to Advertised(null, "connection refused"),
                    ),
            )
        val (one, two, three) = servers
        assertTrue(one.isHealthy)
        assertFalse(one.lacksEvents)

        assertEquals(Copy.OUTDATED, two.announcement)
        assertEquals(Copy.MISSING, two.state)
        assertTrue(two.lacksEvents)
        // The peeled entry of a tag is no ref of its own.
        assertEquals(listOf("refs/heads/main" to RefState.BEHIND, "refs/tags/v1" to RefState.SYNCED, "refs/heads/new" to RefState.NOT_PUSHED), two.refs?.map { it.name to it.state })
        assertEquals(listOf("refs/heads/extra"), two.unsigned)

        // Nothing is known about a relay that is down, so nothing is re-sent to it.
        assertEquals(Copy.UNREACHABLE, three.announcement)
        assertFalse(three.lacksEvents)
        assertFalse(three.isHealthy)
        assertNull(three.refs)
        assertEquals("connection refused", three.error)
    }

    @Test
    fun aRepositoryWithoutAStateHasNoneToLack() {
        val now = announcement("2", 20)
        val server = GitRepositoryHealth.of(listOf(now), null, listOf(relay("one.example") to now), emptySet(), mapOf(url("one.example") to Advertised(emptyMap()))).first()
        assertNull(server.state)
        assertTrue(server.isHealthy)
    }
}
