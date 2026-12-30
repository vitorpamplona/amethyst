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

import com.vitorpamplona.amethyst.commons.actions.EmojiPackActions
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.Kind3FollowListState
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiPackState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.UserAssertionDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.UserAssertionsState
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.OutboxRelayLoader
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.UsingRelayUnwrapper
import com.vitorpamplona.amethyst.commons.relays.health.RelayHealthPersistence
import com.vitorpamplona.amethyst.commons.relays.health.RelayHealthRecord
import com.vitorpamplona.amethyst.commons.relays.health.RelayHealthSnapshot
import com.vitorpamplona.amethyst.commons.relays.health.RelayHealthStore
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/**
 * What these account-state pipelines cost on the CPU, where a cold start or a busy feed hits them:
 *
 * - the outbox map ([OutboxRelayLoader.toAuthorsPerRelayFlow]) of 1,000 follows while their 1,000
 *   relay lists arrive one by one, in [OUTBOX_COPIES] copies as the account keeps them;
 * - who uses each relay ([UsingRelayUnwrapper.toUsersPerRelayFlow]) of 3,000 follows while their
 *   3,000 relay lists arrive;
 * - the hidden users ([HiddenUsersState.flow]) with a 5,000-person mute list while spam detection
 *   flags people one at a time and in one pass;
 * - [RelayHealthStore.recordIncoming] from 100 relays sending every second for ten minutes;
 * - the own emoji packs' private emojis, read again on every emission of the picker's flow;
 * - petname-only versions of a 1,000-follow kind 3 reaching the follow flow and an outbox map on it;
 * - the kind-3 petname index, with 200 users on screen when a new follow list arrives.
 *
 * Opt-in: it takes about a minute and only prints numbers (it asserts only that each pipeline
 * reached its expected end state, never on time).
 *
 * ```
 * ACCOUNT_STATE_BENCH=full ./gradlew :commons:jvmTest --tests "*AccountStateCpuBenchmark*" --rerun
 * ```
 */
class AccountStateCpuBenchmark {
    private val enabled = System.getenv("ACCOUNT_STATE_BENCH") == "full" || System.getProperty("accountStateBench") == "full"

    private val random = Random(42)

    private fun randomHex(): HexKey = random.nextBytes(32).toHexKey()

    private fun processCpuMs(): Long = (ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).processCpuTime / 1_000_000

    private fun relay(i: Int): NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull("wss://relay$i.bench.example.com")!!

    @Test
    fun outboxMapWhileRelayListsArrive() {
        if (!enabled) return
        repeat(3) { round -> outboxRound(round) }
    }

    private fun outboxRound(round: Int) {
        val n = 1_000
        val relays = (0 until 60).map(::relay)
        val authors = (0 until n).map { randomHex() }
        val authorSet = authors.toSet()
        val calls = AtomicInteger()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val latest = Array(OUTBOX_COPIES) { AtomicReference<Map<NormalizedRelayUrl, Set<HexKey>>>(emptyMap()) }
        val benchRelays = relays.toSet()

        // As the account runs them: some on raw outbox lists, some falling back to hints.
        repeat(OUTBOX_COPIES) { copy ->
            val loader = OutboxRelayLoader(rawOutboxRelays = copy % 2 == 0)
            scope.launch {
                loader
                    .toAuthorsPerRelayFlow(authorSet, LocalCache) {
                        calls.incrementAndGet()
                        it
                    }.collect { latest[copy].set(it) }
            }
        }

        fun done() =
            latest.all { ref ->
                val seen = HashSet<HexKey>()
                ref.get().forEach { (relay, who) -> if (relay in benchRelays) seen.addAll(who) }
                seen.size == n
            }

        runBlocking {
            delay(500)
            val baseline = calls.get()
            val cpu0 = processCpuMs()
            val t0 = System.nanoTime()
            authors.forEachIndexed { i, author ->
                val tags = (0 until 3).map { arrayOf("r", relays[(i * 7 + it * 13) % relays.size].url) }.toTypedArray()
                val event = AdvertisedRelayListEvent(randomHex(), author, 1_700_000_000L + i, tags, "", randomHex() + randomHex())
                LocalCache.justConsumeMyOwnEvent(event)
                if (i % 4 == 0) delay(1)
            }
            val fed = System.nanoTime()
            withTimeout(2.minutes) { while (!done()) delay(5) }
            val t1 = System.nanoTime()
            val cpu1 = processCpuMs()
            println(
                "BENCH outbox round=$round follows=$n copies=$OUTBOX_COPIES recomputations=${calls.get() - baseline} " +
                    "feedMs=${(fed - t0) / 1_000_000} settledMs=${(t1 - t0) / 1_000_000} processCpuMs=${cpu1 - cpu0}",
            )
        }
        scope.cancel()
    }

    @Test
    fun usersPerRelayWhileRelayListsArrive() {
        if (!enabled) return
        repeat(3) { round -> usersPerRelayRound(round) }
    }

    private fun usersPerRelayRound(round: Int) {
        val n = 3_000
        val relays = (0 until 60).map(::relay)
        val authors = (0 until n).map { randomHex() }
        val authorSet = authors.toSet()
        val calls = AtomicInteger()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val latest = AtomicReference<Map<NormalizedRelayUrl, Set<HexKey>>>(emptyMap())
        scope.launch {
            UsingRelayUnwrapper()
                .toUsersPerRelayFlow(authorSet, LocalCache) {
                    calls.incrementAndGet()
                    it
                }.collect { latest.set(it) }
        }

        runBlocking {
            delay(500)
            val baseline = calls.get()
            val cpu0 = processCpuMs()
            val t0 = System.nanoTime()
            authors.forEachIndexed { i, author ->
                val tags = (0 until 3).map { arrayOf("r", relays[(i * 7 + it * 13) % relays.size].url) }.toTypedArray()
                LocalCache.justConsumeMyOwnEvent(AdvertisedRelayListEvent(randomHex(), author, 1_700_000_000L + i, tags, "", randomHex() + randomHex()))
                if (i % 4 == 0) delay(1)
            }
            val fed = System.nanoTime()
            withTimeout(2.minutes) {
                while (latest
                        .get()
                        .values
                        .flatten()
                        .toHashSet()
                        .size != n
                ) {
                    delay(5)
                }
            }
            println(
                "BENCH usersPerRelay round=$round follows=$n maps=${calls.get() - baseline} feedMs=${(fed - t0) / 1_000_000} " +
                    "settledMs=${(System.nanoTime() - t0) / 1_000_000} processCpuMs=${processCpuMs() - cpu0}",
            )
        }
        scope.cancel()
    }

    @Test
    fun hiddenUsersWhileSpamIsFlagged() {
        if (!enabled) return
        repeat(3) { round -> hiddenUsersRound(round) }
    }

    private fun hiddenUsersRound(round: Int) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val mutes = MutableStateFlow<List<MuteTag>>((0 until 5_000).map { UserTag(randomHex()) })
        val state = HiddenUsersState(mutes, MutableStateFlow(emptyList()), MutableStateFlow<List<SubscribedMuteSet>>(emptyList()), scope, AccountSettings(KeyPair()))
        val emissions = AtomicInteger()

        runBlocking {
            state.flow.first { it.hiddenUsers.size == 5_000 }
            scope.launch { state.flow.collect { emissions.incrementAndGet() } }
            delay(200)

            // One at a time, as a feed trickles spammers in.
            val trickle = (0 until 200).map { randomHex() }
            var e0 = emissions.get()
            var cpu0 = processCpuMs()
            var t0 = System.nanoTime()
            trickle.forEach {
                state.hideUser(it)
                delay(2)
            }
            withTimeout(1.minutes) { state.flow.first { it.spammers.size == 200 } }
            var t1 = System.nanoTime()
            println(
                "BENCH hidden round=$round mode=trickle mutes=5000 flags=200 emissions=${emissions.get() - e0} " +
                    "settledMs=${(t1 - t0) / 1_000_000} processCpuMs=${processCpuMs() - cpu0}",
            )

            // One pass of the spam filter flagging 2,000 at once, one call each.
            val pass = (0 until 2_000).map { randomHex() }
            e0 = emissions.get()
            cpu0 = processCpuMs()
            t0 = System.nanoTime()
            pass.forEach { state.hideUser(it) }
            withTimeout(1.minutes) { state.flow.first { it.spammers.size == 2_200 } }
            t1 = System.nanoTime()
            println(
                "BENCH hidden round=$round mode=pass mutes=5000 flags=2000 emissions=${emissions.get() - e0} " +
                    "settledMs=${(t1 - t0) / 1_000_000} processCpuMs=${processCpuMs() - cpu0}",
            )

            // The same pass as SpamFlagsState runs it now: one batched update.
            val batch = (0 until 2_000).map { randomHex() }
            e0 = emissions.get()
            cpu0 = processCpuMs()
            t0 = System.nanoTime()
            state.hideUsers(batch)
            withTimeout(1.minutes) { state.flow.first { it.spammers.size == 4_200 } }
            t1 = System.nanoTime()
            println(
                "BENCH hidden round=$round mode=batch mutes=5000 flags=2000 emissions=${emissions.get() - e0} " +
                    "settledMs=${(t1 - t0) / 1_000_000} processCpuMs=${processCpuMs() - cpu0}",
            )
            assertEquals(5_000, state.flow.value.hiddenUsers.size)
        }
        scope.cancel()
    }

    private class CountingPersistence(
        private val initial: RelayHealthSnapshot,
    ) : RelayHealthPersistence {
        val saves = AtomicInteger()

        override fun load(): RelayHealthSnapshot = initial

        override fun save(snapshot: RelayHealthSnapshot) {
            saves.incrementAndGet()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun relayHealthRecordIncomingFrom100Relays() {
        if (!enabled) return
        val relays = (0 until 100).map(::relay)
        // A device that has met a few hundred relays over time.
        val history = (100 until 400).associate { relay(it) to RelayHealthRecord(lastIncomingAt = 1_699_000_000L, lastConnectAt = 1_699_000_000L) }
        val start = 1_700_000_000L
        val seconds = 600

        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            val persistence = CountingPersistence(RelayHealthSnapshot(records = history, firstScanAt = 1_690_000_000L, lastSeenAny = 1_699_000_000L))
            val classifications = AtomicInteger()
            val store =
                RelayHealthStore(
                    persistence = persistence,
                    torEnabledProvider = {
                        classifications.incrementAndGet()
                        false
                    },
                    parentScope = scope,
                    ioDispatcher = dispatcher,
                )
            runCurrent()
            val c0 = classifications.get()
            val s0 = persistence.saves.get()
            var callNanos = 0L
            val t0 = System.nanoTime()
            for (s in 0 until seconds) {
                // Several messages per relay per second; only the first moves the clock.
                val c = System.nanoTime()
                repeat(5) { relays.forEach { store.recordIncoming(it, start + s) } }
                callNanos += System.nanoTime() - c
                advanceTimeBy(1_000)
                runCurrent()
            }
            val t1 = System.nanoTime()
            println(
                "BENCH relayHealth relays=100 seconds=$seconds calls=${seconds * 500} classifications=${classifications.get() - c0} " +
                    "persists=${persistence.saves.get() - s0} recordIncomingMs=${callNanos / 1_000_000} totalMs=${(t1 - t0) / 1_000_000}",
            )
            store.close()
            runCurrent()
            scope.cancel()
        }
    }

    @Test
    fun ownEmojiPacksPerEmission() {
        if (!enabled) return
        val signer = NostrSignerInternal(KeyPair())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        runBlocking {
            val state = EmojiPackState(signer, LocalCache, scope)
            // 10 own packs of 30 private emojis each.
            val packs =
                (0 until 10).map { p ->
                    val empty = EmojiPackActions.create(signer, "Pack $p")
                    val emojis = (0 until 30).map { EmojiUrlTag("e${p}_$it", "https://example.com/$p/$it.png") }
                    EmojiPackActions.addEmojis(signer, empty, emojis, isPrivate = true).event!!
                }
            packs.forEach { LocalCache.justConsumeMyOwnEvent(it) }
            val states = packs.map { NoteState(LocalCache.getOrCreateAddressableNote(it.address())) }.toTypedArray()
            assertEquals(10, state.groupPacksWithPrivate(states).size)
            assertEquals(300, state.groupPacksWithPrivate(states).sumOf { it.emojis.size })

            repeat(3) { round ->
                val emissions = 200
                val cpu0 = processCpuMs()
                val t0 = System.nanoTime()
                repeat(emissions) { state.groupPacksWithPrivate(states) }
                val t1 = System.nanoTime()
                println(
                    "BENCH emojiPacks round=$round ownPacks=10 privateEmojis=300 emissions=$emissions " +
                        "totalMs=${(t1 - t0) / 1_000_000} perEmissionUs=${(t1 - t0) / 1_000 / emissions} processCpuMs=${processCpuMs() - cpu0}",
                )
            }
        }
        scope.cancel()
    }

    private fun contactList(
        signer: NostrSignerInternal,
        follows: List<HexKey>,
        version: Int,
        petnamed: Int = 0,
    ): ContactListEvent {
        val tags = follows.mapIndexed { i, pk -> if (i < petnamed) arrayOf("p", pk, "", "friend-$i-v$version") else arrayOf("p", pk) }.toTypedArray()
        return ContactListEvent(randomHex(), signer.pubKey, 1_700_000_000L + version, tags, "", randomHex() + randomHex())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun petnameOnlyFollowListVersions() {
        if (!enabled) return
        val keyPair = KeyPair()
        val signer = NostrSignerInternal(keyPair)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val follows = (0 until 1_000).map { randomHex() }
        runBlocking {
            LocalCache.justConsumeMyOwnEvent(contactList(signer, follows, 0, petnamed = 50))
            val kind3 = Kind3FollowListState(signer, LocalCache, scope, AccountSettings(keyPair))
            withTimeout(1.minutes) { kind3.flow.first { it.authors.size == 1_000 } }
            val emissions = AtomicInteger()
            val maps = AtomicInteger()
            scope.launch { kind3.flow.collect { emissions.incrementAndGet() } }
            // As FollowsPerOutboxRelay and its siblings consume it.
            scope.launch {
                kind3.flow
                    .transformLatest {
                        emitAll(
                            OutboxRelayLoader(true).toAuthorsPerRelayFlow(it.authors, LocalCache) {
                                maps.incrementAndGet()
                                it
                            },
                        )
                    }.collect { }
            }
            delay(1_000)
            val e0 = emissions.get()
            val m0 = maps.get()
            val cpu0 = processCpuMs()
            // 20 renames of a contact: the follows never change.
            for (v in 1..20) {
                LocalCache.justConsumeMyOwnEvent(contactList(signer, follows, v, petnamed = 50))
                delay(50)
            }
            delay(1_000)
            println(
                "BENCH kind3 follows=1000 petnameOnlyVersions=20 followFlowEmissions=${emissions.get() - e0} " +
                    "outboxMapRebuilds=${maps.get() - m0} processCpuMs=${processCpuMs() - cpu0}",
            )
        }
        scope.cancel()
    }

    @Test
    fun petnameIndexWith200UsersOnScreen() {
        if (!enabled) return
        val keyPair = KeyPair()
        val signer = NostrSignerInternal(keyPair)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val follows = (0 until 2_000).map { randomHex() }
        runBlocking {
            val state = UserAssertionsState(signer, LocalCache, UserAssertionDecryptionCache(signer), EmojiPackState(signer, LocalCache, scope))
            val onScreen = follows.take(200).map { LocalCache.getOrCreateUser(it) }
            val seen = Array(onScreen.size) { AtomicReference<String?>(null) }
            onScreen.forEachIndexed { i, user -> scope.launch { state.followListPetnameFlow(user).collect { seen[i].set(it) } } }
            delay(500)

            repeat(5) { round ->
                val version = round + 1
                val cpu0 = processCpuMs()
                val t0 = System.nanoTime()
                LocalCache.justConsumeMyOwnEvent(contactList(signer, follows, version, petnamed = 2_000))
                withTimeout(1.minutes) {
                    while (seen.withIndex().any { (i, ref) -> ref.get() != "friend-$i-v$version" }) delay(1)
                }
                val t1 = System.nanoTime()
                println(
                    "BENCH petnameIndex round=$round follows=2000 onScreen=200 settledMs=${(t1 - t0) / 1_000_000} processCpuMs=${processCpuMs() - cpu0}",
                )
                delay(300)
            }
        }
        scope.cancel()
    }

    companion object {
        /** FollowsPerOutboxRelay, FollowListOutboxOrProxyRelays, the reused one, the declared one, and the AllFollows feeds. */
        const val OUTBOX_COPIES = 8
    }
}
