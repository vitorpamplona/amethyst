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
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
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
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OptionalAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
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
import kotlin.test.assertFalse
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

    /**
     * A NIP-17 relay: serves gift wraps (and the user's drafts and app data) only to the logged-in
     * user they are for: the `#p` of a gift wrap REQ, the `authors` of a private REQ, must all be
     * logged in. With [anyLogin] it serves them to anyone who logged in at all, the leak the
     * authenticated stranger's probe catches. Takes anyone's events.
     */
    private open class DmReadsNeedAuth(
        relay: NormalizedRelayUrl,
        private val anyLogin: Boolean = false,
    ) : OptionalAuthPolicy(relay) {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> {
            val wraps = cmd.filters.filter { it.kinds?.contains(GiftWrapEvent.KIND) == true }
            val private = cmd.filters.filter { it.kinds?.any { k -> k == AppSpecificDataEvent.KIND || k == DraftWrapEvent.KIND } == true }
            if (wraps.isEmpty() && private.isEmpty()) return PolicyResult.Accepted(cmd)
            if (!isAuthenticated()) return PolicyResult.Rejected("auth-required: gift wraps are for their recipient")
            if (anyLogin) return PolicyResult.Accepted(cmd)
            val forMe =
                wraps.all { f -> f.tags?.get("p")?.let { it.isNotEmpty() && authenticatedUsers.containsAll(it) } == true } &&
                    private.all { f -> f.authors?.let { it.isNotEmpty() && authenticatedUsers.containsAll(it) } == true }
            return if (forMe) PolicyResult.Accepted(cmd) else PolicyResult.Rejected("restricted: only for the logged-in recipient")
        }
    }

    private fun gatedRelay(
        relay: NormalizedRelayUrl,
        anyLogin: Boolean = false,
    ) {
        hubs[relay] = InProcessRelays(defaultPolicy = { DmReadsNeedAuth(relay, anyLogin) })
    }

    /** A relay that takes every event but never hands out those of [kinds], stored or live. */
    private class BlackHole(
        relay: NormalizedRelayUrl,
        private val kinds: Set<Int>,
    ) : OptionalAuthPolicy(relay) {
        override fun canSendToSession(event: Event): Boolean = event.kind !in kinds

        override val filtersOutgoingEvents: Boolean get() = true
    }

    /** A relay that refuses events from anyone but [trusted] with [message] (a web-of-trust or paid relay). */
    private class OnlyFrom(
        relay: NormalizedRelayUrl,
        private val trusted: Set<HexKey>,
        private val message: String,
    ) : OptionalAuthPolicy(relay) {
        override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = if (cmd.event.pubKey in trusted) PolicyResult.Accepted(cmd) else PolicyResult.Rejected(message)
    }

    /** A NIP-17 relay that refuses deletion requests. */
    private class NoDeletes(
        relay: NormalizedRelayUrl,
    ) : DmReadsNeedAuth(relay) {
        override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = if (cmd.event.kind == DeletionRequestEvent.KIND) PolicyResult.Rejected("blocked: deletions are not allowed here") else PolicyResult.Accepted(cmd)
    }

    private fun policy(
        relay: NormalizedRelayUrl,
        build: () -> IRelayPolicy,
    ) {
        hubs[relay] = InProcessRelays(defaultPolicy = build)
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
        private val follows: List<HexKey> = emptyList(),
        private val knownLists: Map<HexKey, Event> = emptyMap(),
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

        override suspend fun followsSample(n: Int): List<HexKey> = follows.take(n)

        override suspend fun latestKnown(
            kind: Int,
            author: HexKey,
        ): Event? = if (kind == AdvertisedRelayListEvent.KIND) knownLists[author] else null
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
            assertTrue(
                holds.exact,
                state.relays
                    .getValue(partial)
                    .evidence
                    .toString() + " | " +
                    state.relays
                        .getValue(full)
                        .evidence
                        .toString(),
            )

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

            // Two outboxes of the three the role wants: room for one more is advised, the one missing data
            // needs replacing on its own, and only that missing data is a problem.
            val summary = state.roles.single { it.role == RelayRole.OUTBOX }
            assertEquals(1, summary.healthy)
            assertEquals(1, summary.toAdd)
            assertEquals(1, state.problemCount)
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

            assertEquals(1, checkup.republishLatestLists().took)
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
    fun dmRelayServingGiftWrapsToAnyoneGetsANote() =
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
            assertEquals(RelayVerdict.NOT_PRIVATE, leakyDm.verdict, leakyDm.toString())
            val leak = leakyDm.checks.firstNotNullOf { it as? RelayCheck.Anonymous }
            assertTrue(leak.served > 0)
            assertEquals(CheckStatus.NOT_TESTED, leak.status)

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
            // Accepted is not enough: the mention reached the user's own live subscription.
            val delivered =
                result.perRole
                    .getValue(RelayRole.INBOX)
                    .checks
                    .firstNotNullOf { it as? RelayCheck.Delivered }
            assertTrue(delivered.delivered, delivered.toString())
            assertEquals(CheckStatus.GOOD, delivered.status)
            // The stranger's probe is a real reaction (kind 7), and the stranger takes it back.
            assertTrue(result.evidence.any { it.sent.startsWith("stranger") && "\"kind\":7" in it.sent }, result.evidence.toString())
            assertTrue(result.evidence.any { it.sent.startsWith("stranger deletes") && it.received.startsWith("OK true") }, result.evidence.toString())
        }

    /** A relay that answers no REQ until the reader logs in (NIP-42), then serves everything. */
    private class ReadsNeedAnyLogin(
        relay: NormalizedRelayUrl,
    ) : OptionalAuthPolicy(relay) {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (isAuthenticated()) PolicyResult.Accepted(cmd) else PolicyResult.Rejected("auth-required: log in to read")
    }

    /** A relay that serves the user's events to nobody but the user, logged in or not. */
    private class OnlyOwnerReads(
        relay: NormalizedRelayUrl,
        private val owner: HexKey,
    ) : OptionalAuthPolicy(relay) {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> =
            when {
                !isAuthenticated() -> PolicyResult.Rejected("auth-required: log in to read")
                owner in authenticatedUsers -> PolicyResult.Accepted(cmd)
                else -> PolicyResult.Rejected("restricted: members only")
            }
    }

    @Test
    fun outboxThatAsksReadersToLogInStillServesThem() =
        runBlocking {
            val walled = url(7835)
            policy(walled) { ReadsNeedAnyLogin(walled) }
            seed(walled, note("hello", TimeUtils.now() - 60))
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.OUTBOX to listOf(walled))), setOf(RelayRole.OUTBOX))

            val outbox = state.role(walled, RelayRole.OUTBOX)
            val read = outbox.checks.firstNotNullOf { it as? RelayCheck.Anonymous }
            assertTrue(read.loggedIn)
            assertTrue(read.served > 0, read.toString())
            assertEquals(CheckStatus.GOOD, read.status)
            assertEquals(RelayVerdict.GOOD, outbox.verdict, outbox.toString())
        }

    @Test
    fun relaysThatOnlyAskTheAppToLogInAreFine() =
        runBlocking {
            val walled = url(7837)
            policy(walled) { ReadsNeedAnyLogin(walled) }
            val roles = setOf(RelayRole.PRIVATE_HOME, RelayRole.INDEXER, RelayRole.BROADCAST)
            val (_, state) = runCheckup(Subject(roles.associateWith { listOf(walled) }), roles)

            val connects =
                state.relays
                    .getValue(walled)
                    .common
                    .firstNotNullOf { it as? RelayCheck.Connects }
            assertEquals(
                RelayReach.CONNECTED,
                connects.reach,
                state.relays
                    .getValue(walled)
                    .evidence
                    .toString(),
            )
            roles.forEach { role -> assertTrue(state.role(walled, role).verdict != RelayVerdict.NEEDS_LOGIN, state.role(walled, role).toString()) }
        }

    /** A login-walled DM relay: nothing is written or read before a login; any login may write. */
    private class LoginForEverything(
        relay: NormalizedRelayUrl,
    ) : DmReadsNeedAuth(relay) {
        override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = if (isAuthenticated()) PolicyResult.Accepted(cmd) else PolicyResult.Rejected("auth-required: you must auth")
    }

    @Test
    fun dmRelayThatTakesWrapsFromAnyoneLoggedInIsGood() =
        runBlocking {
            val walled = url(7838)
            policy(walled) { LoginForEverything(walled) }
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.DM_INBOX to listOf(walled))), setOf(RelayRole.DM_INBOX))

            val dm = state.role(walled, RelayRole.DM_INBOX)
            val write = dm.checks.firstNotNullOf { it as? RelayCheck.Write }
            assertEquals(WriteOutcome.ACCEPTED, write.outcome, write.toString())
            assertTrue(write.afterLogin)
            assertTrue(dm.verdict != RelayVerdict.TRUSTED_ONLY, dm.toString())
        }

    @Test
    fun outboxThatTurnsLoggedInReadersAwayNeedsLogin() =
        runBlocking {
            val members = url(7836)
            policy(members) { OnlyOwnerReads(members, signer.pubKey) }
            seed(members, note("hello", TimeUtils.now() - 60))
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.OUTBOX to listOf(members))), setOf(RelayRole.OUTBOX))

            val outbox = state.role(members, RelayRole.OUTBOX)
            val read = outbox.checks.firstNotNullOf { it as? RelayCheck.Anonymous }
            assertTrue(read.loggedIn)
            assertEquals(0, read.served)
            assertEquals(RelayVerdict.NEEDS_LOGIN, outbox.verdict, outbox.toString())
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

    private fun RelayCheckupState.role(
        relay: NormalizedRelayUrl,
        role: RelayRole,
    ) = relays.getValue(relay).perRole.getValue(role)

    @Test
    fun inboxThatAcceptsButNeverDeliversIsNotDelivered() =
        runBlocking {
            val hole = url(7851)
            policy(hole) { BlackHole(hole, setOf(ReactionEvent.KIND)) }
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.INBOX to listOf(hole))), setOf(RelayRole.INBOX))

            val inbox = state.role(hole, RelayRole.INBOX)
            assertEquals(WriteOutcome.ACCEPTED, inbox.checks.firstNotNullOf { it as? RelayCheck.Write }.outcome)
            val delivered = inbox.checks.firstNotNullOf { it as? RelayCheck.Delivered }
            assertFalse(delivered.delivered)
            assertEquals(CheckStatus.BAD, delivered.status)
            assertEquals(RelayVerdict.NOT_DELIVERED, inbox.verdict, inbox.toString())
        }

    @Test
    fun webOfTrustInboxOnlyLetsTrustedPeopleReachYou() =
        runBlocking {
            val wot = url(7852)
            policy(wot) { OnlyFrom(wot, setOf(signer.pubKey), "restricted: not in web of trust") }
            val roles = setOf(RelayRole.INBOX, RelayRole.DM_INBOX)
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.INBOX to listOf(wot), RelayRole.DM_INBOX to listOf(wot))), roles)

            assertEquals(RelayVerdict.TRUSTED_ONLY, state.role(wot, RelayRole.INBOX).verdict, state.role(wot, RelayRole.INBOX).toString())
            assertEquals(RelayVerdict.TRUSTED_ONLY, state.role(wot, RelayRole.DM_INBOX).verdict, state.role(wot, RelayRole.DM_INBOX).toString())
            assertTrue(RelayVerdict.TRUSTED_ONLY.note)
        }

    @Test
    fun paidInboxMakesStrangersPay() =
        runBlocking {
            val paid = url(7853)
            policy(paid) { OnlyFrom(paid, setOf(signer.pubKey), "restricted: payment required to post here") }
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.INBOX to listOf(paid))), setOf(RelayRole.INBOX))

            val inbox = state.role(paid, RelayRole.INBOX)
            assertEquals(RelayVerdict.STRANGERS_PAY, inbox.verdict, inbox.toString())
            assertTrue(RelayVerdict.STRANGERS_PAY.note)
        }

    @Test
    fun dmInboxDeliversHidesAndDeletesTheStrangersWrap() =
        runBlocking {
            val dm = url(7854)
            gatedRelay(dm)
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.DM_INBOX to listOf(dm))), setOf(RelayRole.DM_INBOX))

            val role = state.role(dm, RelayRole.DM_INBOX)
            assertEquals(RelayVerdict.GOOD, role.verdict, role.toString())
            assertTrue(role.checks.firstNotNullOf { it as? RelayCheck.Delivered }.delivered)
            val stranger = role.checks.firstNotNullOf { it as? RelayCheck.LoggedInStranger }
            assertEquals(0, stranger.served)
            assertEquals(CheckStatus.GOOD, stranger.status)
            val deletion = role.checks.firstNotNullOf { it as? RelayCheck.Deletion }
            assertTrue(deletion.deleted, deletion.toString())
            // The deletion also cleaned up the probe: the relay holds no gift wrap any more.
            val left = (hubs.getValue(dm)).getOrCreate(dm).store.query<Event>(Filter(kinds = listOf(GiftWrapEvent.KIND)))
            assertTrue(left.isEmpty(), left.toString())
        }

    @Test
    fun dmRelayServingAnyLoggedInUserGetsANote() =
        runBlocking {
            val dm = url(7855)
            gatedRelay(dm, anyLogin = true)
            // Someone's real DM to the user: the stranger's own probe wrap would not prove a leak.
            val sender = NostrSignerInternal(KeyPair())
            seed(dm, sender.sign(eventTemplate<Event>(GiftWrapEvent.KIND, "sealed", TimeUtils.now() - 600) { add(PTag.assemble(signer.pubKey, null)) }))
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.DM_INBOX to listOf(dm))), setOf(RelayRole.DM_INBOX))

            val role = state.role(dm, RelayRole.DM_INBOX)
            // Anonymous readers are refused, but the stranger who logged in with its own key gets the wrap.
            assertEquals(0, role.checks.firstNotNullOf { it as? RelayCheck.Anonymous }.served)
            val stranger = role.checks.firstNotNullOf { it as? RelayCheck.LoggedInStranger }
            assertTrue(stranger.served > 0, stranger.toString())
            assertEquals(CheckStatus.NOT_TESTED, stranger.status)
            assertEquals(RelayVerdict.NOT_PRIVATE, role.verdict, role.toString())
        }

    @Test
    fun dmRelayThatRefusesDeletionsIsNoDelete() =
        runBlocking {
            val dm = url(7856)
            policy(dm) { NoDeletes(dm) }
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.DM_INBOX to listOf(dm))), setOf(RelayRole.DM_INBOX))

            val role = state.role(dm, RelayRole.DM_INBOX)
            assertFalse(role.checks.firstNotNullOf { it as? RelayCheck.Deletion }.deleted)
            assertEquals(RelayVerdict.NO_DELETE, role.verdict, role.toString())
        }

    @Test
    fun dmRelayThatAcceptsButNeverServesIsNotDelivered() =
        runBlocking {
            val dm = url(7857)
            policy(dm) { BlackHole(dm, setOf(GiftWrapEvent.KIND)) }
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.DM_INBOX to listOf(dm))), setOf(RelayRole.DM_INBOX))

            val role = state.role(dm, RelayRole.DM_INBOX)
            assertFalse(role.checks.firstNotNullOf { it as? RelayCheck.Delivered }.delivered)
            assertEquals(RelayVerdict.NOT_DELIVERED, role.verdict, role.toString())
        }

    @Test
    fun privateRelayGivesBackHidesAndDeletesTheProbe() =
        runBlocking {
            val home = url(7858)
            gatedRelay(home)
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.PRIVATE_HOME to listOf(home))), setOf(RelayRole.PRIVATE_HOME))

            val role = state.role(home, RelayRole.PRIVATE_HOME)
            assertEquals(RelayVerdict.GOOD, role.verdict, role.toString())
            assertTrue(role.checks.firstNotNullOf { it as? RelayCheck.Delivered }.delivered)
            assertEquals(0, role.checks.firstNotNullOf { it as? RelayCheck.LoggedInStranger }.served)
            assertTrue(role.checks.firstNotNullOf { it as? RelayCheck.Deletion }.deleted)
            assertEquals(0, role.checks.firstNotNullOf { it as? RelayCheck.OthersVisible }.authors)
            val left = (hubs.getValue(home)).getOrCreate(home).store.query<Event>(Filter(kinds = listOf(AppSpecificDataEvent.KIND)))
            assertTrue(left.isEmpty(), left.toString())
        }

    @Test
    fun privateRelayWithOtherPeoplesPostsIsPublic() =
        runBlocking {
            val home = url(7859)
            gatedRelay(home)
            val others = (1..3).map { NostrSignerInternal(KeyPair()) }
            seed(home, *others.map { it.sign(eventTemplate<Event>(1, "hello", TimeUtils.now() - 120)) }.toTypedArray())
            val (_, state) = runCheckup(Subject(mapOf(RelayRole.PRIVATE_HOME to listOf(home))), setOf(RelayRole.PRIVATE_HOME))

            val role = state.role(home, RelayRole.PRIVATE_HOME)
            assertEquals(3, role.checks.firstNotNullOf { it as? RelayCheck.OthersVisible }.authors)
            assertEquals(RelayVerdict.PUBLIC, role.verdict, role.toString())
            assertEquals(CheckStatus.WARN, RelayVerdict.PUBLIC.status)
        }

    @Test
    fun indexerIsRatedOnYourFollowsRelayLists() =
        runBlocking {
            val full = url(7860)
            val partial = url(7861)
            val poor = url(7862)
            val now = TimeUtils.now()
            val follows = (1..10).map { NostrSignerInternal(KeyPair()) }
            val latest = follows.map { it.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 60)) }
            val older = follows.map { it.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 6_000)) }
            // 9 current and 1 outdated; 6 current; 2 current.
            seed(full, *(latest.take(9) + older[9]).toTypedArray())
            seed(partial, *latest.take(6).toTypedArray())
            seed(poor, *latest.take(2).toTypedArray())

            val subject =
                Subject(
                    mapOf(RelayRole.INDEXER to listOf(full, partial, poor)),
                    follows = follows.map { it.pubKey },
                    knownLists = latest.associateBy { it.pubKey },
                )
            val (_, state) = runCheckup(subject, setOf(RelayRole.INDEXER))

            val fullCheck = state.role(full, RelayRole.INDEXER).checks.firstNotNullOf { it as? RelayCheck.FollowsLists }
            assertEquals(10, fullCheck.sampled)
            assertEquals(10, fullCheck.found)
            assertEquals(1, fullCheck.stale)
            assertEquals(CheckStatus.GOOD, fullCheck.status)
            assertEquals(RelayVerdict.GOOD, state.role(full, RelayRole.INDEXER).verdict, state.role(full, RelayRole.INDEXER).toString())

            assertEquals(
                6,
                state
                    .role(partial, RelayRole.INDEXER)
                    .checks
                    .firstNotNullOf { it as? RelayCheck.FollowsLists }
                    .found,
            )
            assertEquals(RelayVerdict.PARTIAL_INDEX, state.role(partial, RelayRole.INDEXER).verdict)
            assertEquals(RelayVerdict.POOR_INDEX, state.role(poor, RelayRole.INDEXER).verdict)
        }

    @Test
    fun proxyIsRatedOnYourFollowsPosts() =
        runBlocking {
            val proxy = url(7863)
            val empty = url(7864)
            val follows = (1..3).map { NostrSignerInternal(KeyPair()) }
            seed(proxy, *follows.flatMap { f -> (1..2).map { f.sign(eventTemplate<Event>(1, "post $it", TimeUtils.now() - it * 300)) } }.toTypedArray())
            // Only strangers' posts here: the "anyone" sample would call it fine.
            seed(empty, NostrSignerInternal(KeyPair()).sign(eventTemplate<Event>(1, "not a follow", TimeUtils.now() - 60)))

            val subject = Subject(mapOf(RelayRole.PROXY to listOf(proxy, empty)), follows = follows.map { it.pubKey })
            val (_, state) = runCheckup(subject, setOf(RelayRole.PROXY))

            val sample = state.role(proxy, RelayRole.PROXY).checks.firstNotNullOf { it as? RelayCheck.Sample }
            assertTrue(sample.fromFollows)
            assertEquals(6, sample.events)
            assertEquals(3, sample.authors)
            assertEquals(RelayVerdict.GOOD, state.role(proxy, RelayRole.PROXY).verdict)
            assertEquals(RelayVerdict.MISSING_DATA, state.role(empty, RelayRole.PROXY).verdict, state.role(empty, RelayRole.PROXY).toString())
        }
}
