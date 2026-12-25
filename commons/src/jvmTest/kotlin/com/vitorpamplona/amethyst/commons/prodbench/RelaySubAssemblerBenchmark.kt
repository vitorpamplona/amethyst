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
package com.vitorpamplona.amethyst.commons.prodbench

import com.sun.management.ThreadMXBean
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.event.loaders.AddressableAuthorRelayLoaderSubAssembler
import com.vitorpamplona.amethyst.commons.relayClient.event.watchers.EventWatcherSubAssembler
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderAccount
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.user.watchers.UserMetadataForKeyKinds
import com.vitorpamplona.amethyst.commons.relayClient.user.watchers.UserWatcherSubAssembler
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip38UserStatus.UserStatusEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the screen-scoped relay sub-assemblers cost on the paths a busy feed runs hundreds of times
 * a second: a live event reaching the user watcher (2,000 watched authors) and the event watcher
 * (300 notes on screen), the subscribe calls an unchanged re-plan makes, and how many
 * [UserFinderQueryState]s the addressable-author loader replaces on a pass that changed nothing.
 *
 * The normal test run takes one short sample of each. The full measurement runs when asked:
 *
 * ```
 * RELAY_CLIENT_BENCH=full ./gradlew :commons:jvmTest --tests "*RelaySubAssemblerBenchmark*" --rerun
 * ```
 *
 * Deterministic and offline; prints medians, asserts nothing about time.
 */
class RelaySubAssemblerBenchmark {
    private val full = System.getProperty("relayClientBench") == "full" || System.getenv("RELAY_CLIENT_BENCH") == "full"
    private val relay = NormalizedRelayUrl("wss://relay.test/")

    private fun hex(
        prefix: Int,
        i: Int,
    ) = prefix.toString(16).padStart(8, '0') + i.toString(16).padStart(56, '0')

    private fun medianNanos(
        repeats: Int,
        ops: Int,
        body: () -> Unit,
    ): Double {
        val samples =
            (0 until repeats).map {
                val start = System.nanoTime()
                repeat(ops) { body() }
                (System.nanoTime() - start).toDouble() / ops
            }
        return samples.sorted()[samples.size / 2]
    }

    /** Bytes the calling thread allocates per run of [body], averaged over [ops] runs. */
    private fun bytesPerOp(
        ops: Int,
        body: () -> Unit,
    ): Long {
        val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
        val thread = Thread.currentThread().threadId()
        val before = bean.getThreadAllocatedBytes(thread)
        repeat(ops) { body() }
        return (bean.getThreadAllocatedBytes(thread) - before) / ops
    }

    private fun report(
        name: String,
        value: String,
    ) = println("RelaySubAssemblerBenchmark | $name | $value")

    /** A live event reaching the user watcher while it watches 2,000 authors on one relay. */
    @Test
    fun userWatcherLiveEvent() {
        val cache = EventCache()
        val authors = (0 until 2000).map { hex(1, it) }
        authors.forEach { cache.getOrCreateUser(it) }
        val replans = AtomicInteger()
        val client = EmptyNostrClient()
        val watcher =
            UserWatcherSubAssembler(client, cache, RelayOfflineTracker(client)) {
                replans.incrementAndGet()
                emptySet()
            }
        val filters = authors.chunked(100).map { Filter(kinds = UserMetadataForKeyKinds, authors = it) }
        watcher.sub.listener.onEose(relay, filters)

        // A status update (most of what streams here) and a profile update, which re-plans by design.
        listOf(UserStatusEvent.KIND, MetadataEvent.KIND).forEach { kind ->
            val event = Event(hex(9, kind), authors[1234], 1000L, kind, emptyArray(), "{}", "f".repeat(128))
            val ops = if (full) 2_000 else 50
            val repeats = if (full) 9 else 1
            // Let earlier re-plans go by before counting.
            Thread.sleep(700)
            replans.set(0)
            val start = System.nanoTime()
            val perEvent = medianNanos(repeats, ops) { runBlocking { watcher.sub.listener.onEvent(event, true, relay, filters) } }
            // Any re-plan the burst asked for runs at most 500 ms after it.
            Thread.sleep(700)
            val elapsedMs = (System.nanoTime() - start) / 1_000_000
            val bytes = bytesPerOp(ops) { runBlocking { watcher.sub.listener.onEvent(event, true, relay, filters) } }
            report("userWatcher live kind $kind, 2000 authors", "%.1f us/event, %d B/event; %d re-plans in %d ms".format(perEvent / 1000, bytes, replans.get(), elapsedMs))
        }
        watcher.destroy()
    }

    /** A live reaction reaching the event watcher while 300 notes are on screen, all on one relay. */
    @Test
    fun eventWatcherLiveEvent() {
        val notes = (0 until 300).map { Note(hex(2, it)).also { note -> note.addRelaySync(relay) } }
        val keys = notes.mapTo(mutableSetOf()) { EventFinderQueryState(it, StubAccount()) }
        val watcher = EventWatcherSubAssembler(EmptyNostrClient()) { keys }
        watcher.updateSubscriptions(keys)
        val sent =
            watcher.sub
                .filters()
                ?.get(relay)
                .orEmpty()
        watcher.sub.listener.onEose(relay, sent)

        val event = Event(hex(9, 2), hex(3, 1), 1000L, 7, arrayOf(arrayOf("e", notes[17].idHex)), "+", "f".repeat(128))
        val ops = if (full) 2_000 else 50
        val repeats = if (full) 9 else 1
        val perEvent = medianNanos(repeats, ops) { runBlocking { watcher.sub.listener.onEvent(event, true, relay, sent) } }
        val bytes = bytesPerOp(ops) { runBlocking { watcher.sub.listener.onEvent(event, true, relay, sent) } }
        report("eventWatcher live event, 300 notes, ${sent.size} filters", "%.1f us/event, %d B/event".format(perEvent / 1000, bytes))
        assertTrue(notes.all { it.childCursorsOrNull()?.since(relay) != null }, "every note stays caught up")
        watcher.destroy()
    }

    /** How many times a re-plan that changed nothing calls the client's subscribe. */
    @Test
    fun unchangedReplanSubscribeCalls() {
        val subscribes = AtomicInteger()
        val base = EmptyNostrClient()
        val client =
            object : INostrClient by base {
                override fun subscribe(
                    subId: String,
                    filters: Map<NormalizedRelayUrl, List<Filter>>,
                    listener: SubscriptionListener?,
                ) {
                    subscribes.incrementAndGet()
                    base.subscribe(subId, filters, listener)
                }

                override fun getReqFiltersOrNull(subId: String): Map<NormalizedRelayUrl, List<Filter>>? = lastSent[subId]

                val lastSent = HashMap<String, Map<NormalizedRelayUrl, List<Filter>>>()
            }
        val notes = (0 until 300).map { Note(hex(4, it)).also { note -> note.addRelaySync(relay) } }
        val keys = notes.mapTo(mutableSetOf()) { EventFinderQueryState(it, StubAccount()) }
        val watcher = EventWatcherSubAssembler(client) { keys }
        val passes = if (full) 200 else 10
        val perPass =
            medianNanos(1, passes) {
                watcher.forceInvalidate()
                watcher.sub.filters()?.let { client.lastSent[watcher.sub.id] = it }
            }
        report("eventWatcher unchanged re-plan, 300 notes", "%d subscribe calls in %d passes; %.1f us/pass".format(subscribes.get(), passes, perPass / 1000))
        watcher.destroy()
    }

    /** How many user-finder keys the addressable-author loader replaces on a pass that changed nothing. */
    @Test
    fun addressableAuthorLoaderChurn() {
        val cache = EventCache()
        val client = EmptyNostrClient()
        val userFinder = UserFinderFilterAssembler(client, cache, RelayOfflineTracker(client))
        val account = StubAccount()
        // 200 stubs by 50 authors with no relay list.
        val keys =
            (0 until 200).mapTo(mutableSetOf()) {
                val address = Address(ClassifiedsEvent.KIND, hex(5, it % 50), "d$it")
                EventFinderQueryState(cache.getOrCreateAddressableNote(address), account)
            }
        val loader = AddressableAuthorRelayLoaderSubAssembler(cache, { keys }, userFinder)
        val pass = AddressableAuthorRelayLoaderSubAssembler::class.java.getDeclaredMethod("forceInvalidate").apply { isAccessible = true }

        pass.invoke(loader)
        val first = userFinder.allKeys()
        pass.invoke(loader)
        val second = userFinder.allKeys()
        val replaced = second.count { key -> first.none { it === key } }
        report("addressableAuthorLoader unchanged pass, 200 stubs / 50 authors", "${second.size} user-finder keys, $replaced replaced")
        assertEquals(50, second.size, "one key per author")
        assertEquals(0, replaced, "a pass that changed nothing keeps every key")

        val passes = if (full) 500 else 10
        val perPass = medianNanos(1, passes) { pass.invoke(loader) }
        report("addressableAuthorLoader pass", "%.1f us/pass".format(perPass / 1000))
        loader.destroy()
        userFinder.destroy()
    }

    /**
     * What each `LifecycleAwareKeyDataSourceSubscription` effect paid on mount and dispose before it
     * made its grace scope lazily: a scope on the IO dispatcher with its own job, cancelled again.
     */
    @Test
    fun graceScopePerEffect() {
        val ops = if (full) 200_000 else 1_000
        val repeats = if (full) 9 else 1
        val perEffect = medianNanos(repeats, ops) { CoroutineScope(Dispatchers.IO + SupervisorJob()).cancel() }
        val bytes = bytesPerOp(ops) { CoroutineScope(Dispatchers.IO + SupervisorJob()).cancel() }
        report("lifecycle effect grace scope, made and cancelled", "%.0f ns/effect, %d B/effect".format(perEffect, bytes))
    }

    private class StubAccount : UserFinderAccount {
        override val userFinderPubkeyHex: HexKey = "00".repeat(32)

        override fun indexRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun outboxHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchOnlyRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun followPlusAllMineWithSearchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun commonRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun cardHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun trustProvider(): ServiceProviderTag? = null

        override fun followerCountProvider(): ServiceProviderTag? = null

        override fun declaredFollowsByOutboxRelay(): Map<NormalizedRelayUrl, Set<HexKey>> = emptyMap()
    }
}
