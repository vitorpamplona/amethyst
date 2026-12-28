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
package com.vitorpamplona.amethyst.commons.podcasts

import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FakeRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.relay
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nipF4Podcasts.authored.AuthoredPodcastsEvent
import com.vitorpamplona.quartz.nipF4Podcasts.episode.PodcastEpisodeEvent
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.PodcastMetadataEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PodcastDirectoryTest {
    private val home = relay("home")
    private val access = FakeRelayAccess()
    private val directory = PodcastDirectory(access, 1_000)
    private val host = NostrSignerInternal(KeyPair())
    private val show = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())

    private suspend fun NostrSignerInternal.post(
        kind: Int,
        at: Long,
        vararg tags: Array<String>,
        content: String = "",
    ): Event = sign<Event>(at, kind, arrayOf(*tags), content).also { access.publish(home, it) }

    private suspend fun NostrSignerInternal.livesAtHome() = access.publish(relay("bootstrap"), sign<Event>(1, AdvertisedRelayListEvent.KIND, arrayOf(arrayOf("r", home.url)), ""))

    private suspend fun NostrSignerInternal.show(
        title: String,
        vararg authors: NostrSignerInternal,
    ) = post(PodcastMetadataEvent.KIND, 10, arrayOf("title", title), *authors.map { arrayOf("p", it.pubKey, "host") }.toTypedArray())

    private suspend fun NostrSignerInternal.episode(at: Long) = post(PodcastEpisodeEvent.KIND, at, arrayOf("title", "ep $at"), arrayOf("audio", "https://a.example/$at.mp3"))

    @Test
    fun manyEpisodesDontHideTheOlderShow() =
        runTest {
            show.livesAtHome()
            show.show("Show")
            (100L..110L).forEach { show.episode(it) }
            val own = directory.ownShow(PodcastPerson(show.pubKey), episodes = 3)!!
            assertEquals("Show", own.show?.title())
            assertEquals(listOf(110L, 109L, 108L), own.episodes.map { it.createdAt })
        }

    @Test
    fun aPersonsShowsAreThoseThatNameThemBack() =
        runTest {
            listOf(host, show, stranger).forEach { it.livesAtHome() }
            show.show("Theirs", host)
            show.episode(50)
            stranger.show("Not theirs")
            // The two kinds the NIP gives the list, one show in each.
            host.post(AuthoredPodcastsEvent.KIND, 5, arrayOf("p", show.pubKey))
            host.post(PodcastDirectory.AUTHORED_KIND_IN_TEXT, 5, arrayOf("p", stranger.pubKey))

            val shows = directory.showsOf(PodcastPerson(host.pubKey), episodes = 5)
            assertEquals(listOf("Theirs"), shows.map { it.show?.title() })
            assertEquals(listOf(PodcastAuthorClaim(host.pubKey, "host", verified = true)), shows.first().authors)
        }

    @Test
    fun anAuthorWhoDoesNotListTheShowIsUnverified() =
        runTest {
            listOf(host, show).forEach { it.livesAtHome() }
            show.show("Claims a host", host)
            assertEquals(
                false,
                directory
                    .ownShow(PodcastPerson(show.pubKey), 1)!!
                    .authors
                    .single()
                    .verified,
            )
        }

    @Test
    fun relaysAskedAreTheShowsOwnAndTheHints() =
        runTest {
            show.livesAtHome()
            val hint = relay("hint")
            assertEquals(setOf(home, hint), directory.relaysOf(PodcastPerson(show.pubKey, setOf(hint))))
            assertEquals(setOf(relay("bootstrap")), directory.relaysOf(PodcastPerson(stranger.pubKey)))
            assertEquals(setOf(hint), PodcastDirectory(access, 1_000, onlyRelays = setOf(hint)).relaysOf(PodcastPerson(show.pubKey)))
            assertEquals(setOf(home, hint), PodcastDirectory(access, 1_000, alsoRelays = setOf(hint)).relaysOf(PodcastPerson(show.pubKey)))
            assertNull(directory.ownShow(PodcastPerson(stranger.pubKey), 5))
        }

    @Test
    fun choosingWhatToPlay() =
        runTest {
            val first = show.episode(1) as PodcastEpisodeEvent
            val second = show.episode(2) as PodcastEpisodeEvent
            val other = stranger.episode(3) as PodcastEpisodeEvent
            val one = PodcastListing(show.pubKey, null, emptyList(), listOf(second, first))
            val two = PodcastListing(stranger.pubKey, null, emptyList(), listOf(other))

            assertEquals(second.id, assertIs<PodcastEpisodeChoice.Episode>(PodcastEpisodeChoice.of(listOf(one))).episode.id)
            assertIs<PodcastEpisodeChoice.SeveralShows>(PodcastEpisodeChoice.of(listOf(one, two)))
            assertEquals(first.id, assertIs<PodcastEpisodeChoice.Episode>(PodcastEpisodeChoice.of(listOf(one, two), first.id.take(16).uppercase())).episode.id)
            assertIs<PodcastEpisodeChoice.None>(PodcastEpisodeChoice.of(listOf(one), "zzzz"))
            assertIs<PodcastEpisodeChoice.None>(PodcastEpisodeChoice.of(emptyList()))
        }

    @Test
    fun onlyWebAudioReachesAPlayer() =
        runTest {
            val bad = show.post(PodcastEpisodeEvent.KIND, 1, arrayOf("audio", "file:///etc/passwd"), arrayOf("audio", "--script=/tmp/x"), arrayOf("audio", "https://a.example/b c")) as PodcastEpisodeEvent
            assertNull(PodcastEpisodeChoice.audioUrl(bad))
            val good = show.post(PodcastEpisodeEvent.KIND, 1, arrayOf("audio", "ipfs://x"), arrayOf("audio", "HTTPS://a.example/b.mp3")) as PodcastEpisodeEvent
            assertEquals("HTTPS://a.example/b.mp3", PodcastEpisodeChoice.audioUrl(good))
            assertTrue(good.audios().size == 2)
        }

    /** Every read slow, as with one relay that never answers: what doesn't depend on another read must not wait for it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun manyShowsAreReadTogether() =
        runTest {
            host.livesAtHome()
            val shows = List(12) { NostrSignerInternal(KeyPair()) }
            shows.forEach {
                it.livesAtHome()
                it.show("Show", host)
            }
            host.post(AuthoredPodcastsEvent.KIND, 5, *shows.map { arrayOf("p", it.pubKey) }.toTypedArray())
            val slow =
                object : OneShotRelayAccess by access {
                    override suspend fun fetch(
                        filters: Map<NormalizedRelayUrl, List<Filter>>,
                        timeoutMs: Long,
                    ): List<Pair<NormalizedRelayUrl, Event>> {
                        delay(timeoutMs)
                        return access.fetch(filters, timeoutMs)
                    }
                }

            val found = PodcastDirectory(slow, 1_000).showsOf(PodcastPerson(host.pubKey), episodes = 5)
            assertEquals(12, found.size)
            assertTrue(found.all { listing -> listing.authors.single().verified })
            // Relay lists, own show, list, the shows' relay lists, 12 shows five at a time, the host's list.
            assertTrue(testScheduler.currentTime <= 9_000, "took ${testScheduler.currentTime} ms")
            assertTrue(access.requests.size <= 18, "${access.requests.size} requests")
        }

    @Test
    fun severalPeoplesShowsKeepTheirOrder() =
        runTest {
            listOf(host, show, stranger).forEach { it.livesAtHome() }
            show.show("Theirs", host)
            stranger.show("A stranger's")
            host.post(AuthoredPodcastsEvent.KIND, 5, arrayOf("p", show.pubKey))
            val found = directory.showsOf(listOf(stranger, host).map { PodcastPerson(it.pubKey) }, episodes = 1)
            assertEquals(listOf(listOf("A stranger's"), listOf("Theirs")), found.map { shows -> shows.map { it.show?.title() } })
        }
}
