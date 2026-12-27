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
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip02FollowList.tags.ContactTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/** The puller brings mentions and the owner's history from their old relays, through the inbox's rule. */
class PersonalPullerTest {
    private val owner = NostrSignerSync()
    private val friend = NostrSignerSync()
    private val stranger = NostrSignerSync()

    private fun mention(
        from: NostrSignerSync,
        text: String,
        at: Long = TimeUtils.now(),
    ) = from.sign(TextNoteEvent.build(text, createdAt = at) { pTag(PTag(owner.pubKey)) })

    @Test
    fun pullsWhatTheInboxWouldTakeThenKeepsUp() =
        runBlocking {
            // The owner's old relay, which takes anything.
            val oldPort = ServerSocket(0).use { it.localPort }
            val oldUrl = "ws://127.0.0.1:$oldPort/".normalizeRelayUrl()
            val oldEngine = RelayEngine(oldUrl, EventStore(null))
            val old = KtorRelay(oldEngine, host = "127.0.0.1", port = oldPort).start()

            val dir = Files.createTempDirectory("personal-pull").toFile()
            val inboxUrl = "ws://127.0.0.1:${ServerSocket(0).use { it.localPort }}/".normalizeRelayUrl()
            val personal = PersonalServer(StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path)), inboxUrl, verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val client = NostrClient(BasicOkHttpWebSocket.Builder { OkHttpClient() }, scope)
            try {
                val week = TimeUtils.now() - 7 * 86_400
                val history = owner.sign(TextNoteEvent.build("an old post", createdAt = week - 400 * 86_400))
                val fromFriend = mention(friend, "from a friend", week)
                val fromStranger = mention(stranger, "spam", week)
                val tooOld = mention(friend, "older than the backfill", TimeUtils.now() - 200 * 86_400)
                listOf(history, fromFriend, fromStranger, tooOld).forEach { oldEngine.store.insert(it) }

                // The owner follows the friend and lists the old relay for reading and writing.
                personal.inbox.store.insert(owner.sign(ContactListEvent.build(listOf(ContactTag(friend.pubKey)))))
                personal.inbox.store.insert(owner.sign(AdvertisedRelayListEvent.build(listOf(AdvertisedRelayInfo(oldUrl, AdvertisedRelayType.BOTH)))))
                personal.trustWorker.refreshFollows()

                val state = File(dir, "pull.state")
                val puller = PersonalPuller(owner.pubKey, { setOf(inboxUrl) }, personal.inbox.store, client, personal::admit, state, backfillDays = 90, dialable = { true })
                puller.start(scope)

                suspend fun inboxHas(id: String) = personal.inbox.store.count(Filter(ids = listOf(id))) == 1
                withTimeout(15_000) { while (!inboxHas(fromFriend.id) || !inboxHas(history.id)) delay(100) }
                assertTrue(!inboxHas(fromStranger.id), "a stranger's mention meets the same rule")
                assertTrue(!inboxHas(tooOld.id), "mentions are walked back 90 days only")

                // Live: what lands on the old relay now arrives here too, gift wraps on /dm.
                val live = mention(friend, "live")
                assertTrue(oldEngine.ingest(live))
                val wrap = GiftWrapEvent.create(owner.sign(TextNoteEvent.build("a dm")), owner.pubKey)
                assertTrue(oldEngine.ingest(wrap))
                withTimeout(15_000) { while (!inboxHas(live.id) || personal.dm.store.count(Filter(ids = listOf(wrap.id))) == 0) delay(100) }

                puller.save()
                assertTrue(state.readText().startsWith(oldUrl.url), state.readText())
            } finally {
                client.disconnect()
                scope.cancel()
                personal.close()
                old.stop()
                dir.deleteRecursively()
            }
        }

    @Test
    fun aRelayThatWasDownAtFirstIsWalkedBackOnceItAnswers() =
        runBlocking {
            // The old relay is down when the server starts.
            val oldPort = ServerSocket(0).use { it.localPort }
            val oldUrl = "ws://127.0.0.1:$oldPort/".normalizeRelayUrl()
            val oldEngine = RelayEngine(oldUrl, EventStore(null))
            val history = owner.sign(TextNoteEvent.build("an old post", createdAt = TimeUtils.now() - 400 * 86_400))
            oldEngine.store.insert(history)

            val dir = Files.createTempDirectory("personal-pull-down").toFile()
            val inboxUrl = "ws://127.0.0.1:${ServerSocket(0).use { it.localPort }}/".normalizeRelayUrl()
            val personal = PersonalServer(StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path)), inboxUrl, verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val client = NostrClient(BasicOkHttpWebSocket.Builder { OkHttpClient() }, scope)
            var old: KtorRelay? = null
            try {
                personal.inbox.store.insert(owner.sign(AdvertisedRelayListEvent.build(listOf(AdvertisedRelayInfo(oldUrl, AdvertisedRelayType.WRITE)))))
                val puller = PersonalPuller(owner.pubKey, { setOf(inboxUrl) }, personal.inbox.store, client, personal::admit, File(dir, "pull.state"), retryMs = 200, backfillRetryMs = 500, dialable = { true })
                puller.start(scope)
                // The first walk finds nothing to talk to.
                delay(2_000)
                assertTrue(personal.inbox.store.count(Filter(ids = listOf(history.id))) == 0)

                // Up now: the history comes over, not just what is posted from here on.
                old = KtorRelay(oldEngine, host = "127.0.0.1", port = oldPort).start()
                withTimeout(20_000) { while (personal.inbox.store.count(Filter(ids = listOf(history.id))) == 0) delay(100) }
            } finally {
                client.disconnect()
                scope.cancel()
                personal.close()
                old?.stop()
                dir.deleteRecursively()
            }
        }
}
