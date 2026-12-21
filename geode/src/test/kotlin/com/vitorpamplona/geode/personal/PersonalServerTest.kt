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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip02FollowList.tags.ContactTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * One person's server over real sockets: the inbox at `/`, the DM relay at `/dm` and the private
 * relay at `/private`, all on one port, each its own store, with the owner and a stranger as
 * separate clients signing in over NIP-42.
 */
class PersonalServerTest {
    private val owner = NostrSignerSync()
    private val friend = NostrSignerSync()
    private val stranger = NostrSignerSync()

    private val port = ServerSocket(0).use { it.localPort }
    private val inboxUrl = "ws://127.0.0.1:$port/".normalizeRelayUrl()

    private val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey))
    private val personal = PersonalServer(config, inboxUrl, verify = true, parallelVerify = true, fullTextSearch = true, Nip11RelayInformation(), NegentropySettings.Default)
    private val server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts).start()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val http = OkHttpClient()

    /** A client that answers AUTH challenges as [signer]. */
    private fun clientAs(signer: NostrSignerSync): NostrClient {
        val client = NostrClient(BasicOkHttpWebSocket.Builder { http }, scope)
        RelayAuthenticator(client = client, scope = scope) { _, template, _ -> listOf(signer.sign(template)) }
        return client
    }

    private val ownerClient = clientAs(owner)
    private val strangerClient = clientAs(stranger)

    @AfterTest
    fun teardown() {
        ownerClient.disconnect()
        strangerClient.disconnect()
        scope.cancel()
        server.stop()
        personal.close()
    }

    /** Publishes [event], retrying while the client signs in; false if it never lands. */
    private suspend fun NostrClient.lands(
        event: Event,
        relay: NormalizedRelayUrl,
        tries: Int = 5,
    ): Boolean {
        repeat(tries) {
            if (publishAndConfirm(event, setOf(relay), timeoutInSeconds = 3)) return true
            delay(200)
        }
        return false
    }

    private suspend fun NostrClient.read(
        relay: NormalizedRelayUrl,
        filter: Filter,
    ) = fetchAll(relay.url, filter, idleTimeoutMs = 2_000)

    /** Reads until [expected] events come back, for a reader that must sign in first. */
    private suspend fun NostrClient.readSignedIn(
        relay: NormalizedRelayUrl,
        filter: Filter,
        expected: Int,
    ): List<Event> =
        withTimeout(15_000) {
            while (true) {
                val got = read(relay, filter)
                if (got.size >= expected) return@withTimeout got
                delay(200)
            }
            @Suppress("UNREACHABLE_CODE")
            emptyList()
        }

    private fun mention(from: NostrSignerSync) = from.sign(TextNoteEvent.build("hi") { pTag(PTag(owner.pubKey)) })

    @Test
    fun theInboxTakesTheOwnerAndTheirFollowsOnly() =
        runBlocking {
            assertTrue(ownerClient.lands(owner.sign(TextNoteEvent.build("my post")), inboxUrl))
            assertFalse(strangerClient.lands(mention(friend), inboxUrl, tries = 1), "not followed yet")

            assertTrue(ownerClient.lands(ContactListEvent.createFromScratch(listOf(ContactTag(friend.pubKey)), signer = owner), inboxUrl))
            personal.trustWorker.refreshFollows()

            assertTrue(strangerClient.lands(mention(friend), inboxUrl), "the owner follows the author now")
            assertFalse(strangerClient.lands(mention(stranger), inboxUrl, tries = 1), "outside the web of trust")
            assertFalse(strangerClient.lands(GiftWrapEvent.create(mention(friend), owner.pubKey), inboxUrl, tries = 1), "wraps go to /dm")
            assertEquals(3, strangerClient.read(inboxUrl, Filter()).size, "anyone reads the inbox")
        }

    @Test
    fun dmsComeFromAnyoneAndOnlyTheOwnerReadsThem() =
        runBlocking {
            val wrap = GiftWrapEvent.create(mention(stranger), owner.pubKey)
            assertTrue(strangerClient.lands(wrap, personal.dmUrl))
            assertFalse(strangerClient.lands(GiftWrapEvent.create(mention(stranger), friend.pubKey), personal.dmUrl, tries = 1), "a wrap for someone else")

            assertEquals(0, strangerClient.read(personal.dmUrl, Filter()).size, "the stranger signed in as themselves")
            assertEquals(listOf(wrap.id), ownerClient.readSignedIn(personal.dmUrl, Filter(), expected = 1).map { it.id })
            assertEquals(0, ownerClient.read(inboxUrl, Filter(kinds = listOf(GiftWrapEvent.KIND))).size, "nothing leaked to the inbox")
        }

    @Test
    fun thePrivateRelayIsTheOwnersAlone() =
        runBlocking {
            val note = owner.sign(TextNoteEvent.build("private"))
            assertTrue(ownerClient.lands(note, personal.privateUrl))
            assertFalse(strangerClient.lands(stranger.sign(TextNoteEvent.build("let me in")), personal.privateUrl, tries = 2))
            assertEquals(0, strangerClient.read(personal.privateUrl, Filter()).size)
            assertEquals(listOf(note.id), ownerClient.readSignedIn(personal.privateUrl, Filter(), expected = 1).map { it.id })
            assertEquals(0, strangerClient.read(inboxUrl, Filter()).size, "the private note is not on the public inbox")
        }
}
