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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.Nip11Answer
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckup
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupSubject
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.geode.InProcessRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OptionalAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Relay Checkup engine against in-process geode relays: each test seeds relays the way a
 * real problem looks (an outbox missing notes, a stale indexer, a DM relay that serves gift wraps
 * to anyone) and checks the verdict the Checkup reaches. The engine lives in `commons`; it is
 * tested here because `cli` is the module that may use `:geode`.
 */
class RelayCheckupEngineTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val hubs = HashMap<NormalizedRelayUrl, InProcessRelays>()
    private val defaultHub = InProcessRelays()
    private val me = KeyPair()
    private val signer = NostrSignerInternal(me)

    /** Routes each relay URL to its own hub, so relays can run different policies. */
    private val router =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = (hubs[url] ?: defaultHub).build(url, out)
        }

    @AfterTest
    fun teardown() {
        scope.cancel()
        hubs.values.forEach { it.close() }
        defaultHub.close()
    }

    private fun url(port: Int) = RelayUrlNormalizer.normalize("ws://127.0.0.1:$port/")

    /** A relay that serves gift wraps only to a logged-in reader, and takes anyone's events. */
    private class DmReadsNeedAuth(
        relay: NormalizedRelayUrl,
    ) : OptionalAuthPolicy(relay) {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> =
            if (!isAuthenticated() && cmd.filters.any { it.kinds?.contains(GiftWrapEvent.KIND) == true }) {
                PolicyResult.Rejected("auth-required: gift wraps are for their recipient")
            } else {
                PolicyResult.Accepted(cmd)
            }
    }

    private fun gatedRelay(relay: NormalizedRelayUrl) {
        hubs[relay] = InProcessRelays(defaultPolicy = { DmReadsNeedAuth(relay) })
    }

    private suspend fun seed(
        relay: NormalizedRelayUrl,
        vararg events: Event,
    ) {
        val engine = (hubs[relay] ?: defaultHub).getOrCreate(relay)
        events.forEach { engine.store.insert(it) }
    }

    private suspend fun note(
        text: String,
        at: Long,
    ): Event = signer.sign(eventTemplate<Event>(1, text, at))

    private inner class Subject(
        private val lists: Map<RelayRole, List<NormalizedRelayUrl>>,
        private val latest: Map<Int, Event> = emptyMap(),
        private val nips: Map<NormalizedRelayUrl, List<String>> = emptyMap(),
    ) : RelayCheckupSubject {
        override val pubKey: HexKey = this@RelayCheckupEngineTest.signer.pubKey
        override val signer = this@RelayCheckupEngineTest.signer

        override fun relaysIn(role: RelayRole) = lists[role].orEmpty()

        override fun isBlocked(relay: NormalizedRelayUrl) = false

        override fun canDial(relay: NormalizedRelayUrl) = true

        override fun crawlClient(): INostrClient {
            val client = NostrClient(router, scope)
            RelayAuthenticator(client, scope) { _, template, _ -> listOf(signer.sign(template)) }
            return client
        }

        override fun anonymousClient(): INostrClient = NostrClient(router, scope)

        override suspend fun relayInfo(relay: NormalizedRelayUrl) = Nip11Answer(Nip11RelayInformation(supported_nips = nips[relay]), null)

        override fun latestOwn(kind: Int): Event? = latest[kind]

        override suspend fun ownCopy(filter: Filter): List<Event> = emptyList()

        override suspend fun knownKindOf(id: HexKey): Int? = null
    }

    private suspend fun runCheckup(
        subject: RelayCheckupSubject,
        roles: Set<RelayRole>,
    ): Pair<RelayCheckup, RelayCheckupState> {
        val checkup = RelayCheckup(subject, scope)
        checkup.start(roles)
        val done = withTimeout(90_000) { checkup.state.first { it.phase == CheckupPhase.DONE } }
        return checkup to done
    }

    @Test
    fun outboxMissingEventsIsMissingData() =
        runBlocking {
            val full = url(7801)
            val partial = url(7802)
            val now = TimeUtils.now()
            val notes = (1..5).map { note("note $it", now - it * 60) }
            seed(full, *notes.toTypedArray())
            seed(partial, *notes.take(3).toTypedArray())

            // NIP-77 on the full relay: one side compares by negentropy, the other by paged REQ.
            val subject = Subject(mapOf(RelayRole.OUTBOX to listOf(full, partial)), nips = mapOf(full to listOf("1", "77")))
            val (_, state) = runCheckup(subject, setOf(RelayRole.OUTBOX))

            val partialOutbox =
                state.relays
                    .getValue(partial)
                    .perRole
                    .getValue(RelayRole.OUTBOX)
            assertEquals(RelayVerdict.MISSING_DATA, partialOutbox.verdict, partialOutbox.toString())
            val holds = assertNotNull(partialOutbox.holds)
            assertEquals(3, holds.found)
            assertEquals(5, holds.expected)
            assertEquals(2, holds.missing)
            assertTrue(holds.exact)

            val fullOutbox =
                state.relays
                    .getValue(full)
                    .perRole
                    .getValue(RelayRole.OUTBOX)
            assertEquals(RelayVerdict.GOOD, fullOutbox.verdict, fullOutbox.toString())
            assertEquals(5, fullOutbox.holds?.found)

            // The user's own write landed, and the outbox serves strangers.
            val write =
                state.relays
                    .getValue(full)
                    .common
                    .firstNotNullOf { it as? RelayCheck.Write }
            assertEquals(WriteOutcome.ACCEPTED, write.outcome)
            assertTrue(fullOutbox.checks.any { it is RelayCheck.Anonymous && it.status == CheckStatus.GOOD })
            assertTrue(
                state.relays
                    .getValue(full)
                    .evidence
                    .isNotEmpty(),
            )

            // Two outboxes of the three the role wants: one more is advised, and the missing data is a problem.
            val summary = state.roles.single { it.role == RelayRole.OUTBOX }
            assertEquals(1, summary.healthy)
            assertEquals(2, summary.toAdd)
            assertTrue(state.problemCount >= 2)
        }

    @Test
    fun staleIndexerIsAStaleFindabilityRowUntilRepublished() =
        runBlocking {
            val current = url(7811)
            val stale = url(7812)
            val now = TimeUtils.now()
            val old = signer.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 3_600))
            val latest = signer.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 60))
            seed(current, latest)
            seed(stale, old)

            val subject = Subject(mapOf(RelayRole.INDEXER to listOf(current, stale)), latest = mapOf(AdvertisedRelayListEvent.KIND to latest))
            val (checkup, state) = runCheckup(subject, setOf(RelayRole.INDEXER))

            assertEquals(
                RelayVerdict.STALE,
                state.relays
                    .getValue(stale)
                    .perRole
                    .getValue(RelayRole.INDEXER)
                    .verdict,
            )
            assertEquals(
                RelayVerdict.GOOD,
                state.relays
                    .getValue(current)
                    .perRole
                    .getValue(RelayRole.INDEXER)
                    .verdict,
            )
            val row = state.findability.single { it.kind == AdvertisedRelayListEvent.KIND }
            assertEquals(1, row.upToDate)
            assertEquals(2, row.total)
            assertEquals(listOf(stale), row.stale)
            assertEquals(CheckStatus.WARN, row.status)

            assertEquals(1, checkup.republishLatestLists())
            val fixed =
                checkup.state.value.findability
                    .single { it.kind == AdvertisedRelayListEvent.KIND }
            assertEquals(2, fixed.upToDate, fixed.toString())
            assertEquals(CheckStatus.GOOD, fixed.status)
            assertEquals(
                RelayVerdict.GOOD,
                checkup.state.value.relays
                    .getValue(stale)
                    .perRole
                    .getValue(RelayRole.INDEXER)
                    .verdict,
            )
        }

    @Test
    fun dmRelayServingGiftWrapsToAnyoneIsLeaky() =
        runBlocking {
            val leaky = url(7821)
            val gated = url(7822)
            gatedRelay(gated)
            val sender = NostrSignerInternal(KeyPair())
            val wrap = sender.sign(eventTemplate<Event>(GiftWrapEvent.KIND, "not really encrypted", TimeUtils.now() - 600) { add(PTag.assemble(signer.pubKey, null)) })
            seed(leaky, wrap)
            seed(gated, wrap)

            val subject = Subject(mapOf(RelayRole.DM_INBOX to listOf(leaky, gated)))
            val (_, state) = runCheckup(subject, setOf(RelayRole.DM_INBOX))

            val leakyDm =
                state.relays
                    .getValue(leaky)
                    .perRole
                    .getValue(RelayRole.DM_INBOX)
            assertEquals(RelayVerdict.LEAKY, leakyDm.verdict, leakyDm.toString())
            val leak = leakyDm.checks.firstNotNullOf { it as? RelayCheck.Anonymous }
            assertTrue(leak.served > 0)
            assertEquals(CheckStatus.BAD, leak.status)

            val gatedDm =
                state.relays
                    .getValue(gated)
                    .perRole
                    .getValue(RelayRole.DM_INBOX)
            assertEquals(RelayVerdict.GOOD, gatedDm.verdict, gatedDm.toString())
            val refusal = gatedDm.checks.firstNotNullOf { it as? RelayCheck.Anonymous }
            assertEquals(0, refusal.served)
            assertTrue(refusal.refusedMessage?.contains("auth-required") == true, refusal.toString())
            // Logged in, the gated relay serves the user's wrap: it holds what the leaky one holds.
            assertEquals(1, gatedDm.holds?.found)
            assertEquals(0, gatedDm.holds?.missing)
            // A stranger can still drop a gift wrap there.
            assertEquals(WriteOutcome.ACCEPTED, gatedDm.checks.firstNotNullOf { it as? RelayCheck.Write }.outcome)
        }

    @Test
    fun inboxAcceptsTheStrangersWrite() =
        runBlocking {
            val inbox = url(7831)
            val subject = Subject(mapOf(RelayRole.INBOX to listOf(inbox)))
            val (_, state) = runCheckup(subject, setOf(RelayRole.INBOX))

            val result = state.relays.getValue(inbox)
            val write =
                result.perRole
                    .getValue(RelayRole.INBOX)
                    .checks
                    .firstNotNullOf { it as? RelayCheck.Write }
            assertTrue(write.asStranger)
            assertEquals(WriteOutcome.ACCEPTED, write.outcome)
            // An inbox is not where the user writes: no own write probe.
            assertTrue(result.common.none { it is RelayCheck.Write })
            assertEquals(RelayVerdict.GOOD, result.perRole.getValue(RelayRole.INBOX).verdict)
            assertTrue(result.evidence.any { it.sent.startsWith("stranger") && it.received.startsWith("OK true") }, result.evidence.toString())
        }

    @Test
    fun checkingACandidateComparesItWithTheRolesRelays() =
        runBlocking {
            val outbox = url(7841)
            val candidate = url(7842)
            val notes = (1..4).map { note("note $it", TimeUtils.now() - it * 60) }
            seed(outbox, *notes.toTypedArray())
            val profile = signer.sign(MetadataEvent.newUser(name = "alice", createdAt = TimeUtils.now() - 30))
            seed(outbox, profile)

            val checkup = RelayCheckup(Subject(mapOf(RelayRole.OUTBOX to listOf(outbox)), latest = mapOf(MetadataEvent.KIND to profile)), scope)
            val phases = mutableListOf<RelayCheckPhase>()
            val last =
                withTimeout(60_000) {
                    checkup.check(candidate, setOf(RelayRole.OUTBOX)).let { flow ->
                        var final: RelayResult? = null
                        flow.collect {
                            phases += it.phase
                            final = it
                        }
                        final!!
                    }
                }
            assertEquals(RelayCheckPhase.DONE, last.phase)
            assertTrue(RelayCheckPhase.COMPARING_EVENTS in phases, phases.toString())
            val outboxRole = last.perRole.getValue(RelayRole.OUTBOX)
            assertEquals(RelayVerdict.MISSING_DATA, outboxRole.verdict)
            assertEquals(0, outboxRole.holds?.found)
            assertEquals(4, outboxRole.holds?.expected)
        }
}
