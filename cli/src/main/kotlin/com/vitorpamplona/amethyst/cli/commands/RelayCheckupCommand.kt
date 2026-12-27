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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.Nip11Answer
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckup
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupSubject
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `amy relay checkup [--roles outbox,inbox,…] [--timeout SECS]`: the app's Relay Checkup over the
 * account's relay lists as the local store holds them. A thin wrapper over commons'
 * [RelayCheckup]; this file only reads the lists and shapes the report.
 */
object RelayCheckupCommand {
    /** How long a stopped run gets to settle before amy reports what it has. */
    private const val STOP_GRACE_MS = 5_000L

    private val ROLE_NAMES =
        mapOf(
            "outbox" to RelayRole.OUTBOX,
            "inbox" to RelayRole.INBOX,
            "dm" to RelayRole.DM_INBOX,
            "key-package" to RelayRole.KEY_PACKAGE,
            "private" to RelayRole.PRIVATE_HOME,
            "indexer" to RelayRole.INDEXER,
            "search" to RelayRole.SEARCH,
            "broadcast" to RelayRole.BROADCAST,
            "proxy" to RelayRole.PROXY,
            "feeds" to RelayRole.FAVORITE,
        )

    /** The flat bucket each role reads (`RelayCommands` nouns); outbox and inbox come from the NIP-65. */
    private val FLAT_OF =
        mapOf(
            RelayRole.DM_INBOX to "dm",
            RelayRole.KEY_PACKAGE to "key-package",
            RelayRole.PRIVATE_HOME to "private",
            RelayRole.INDEXER to "indexer",
            RelayRole.SEARCH to "search",
            RelayRole.BROADCAST to "broadcast",
            RelayRole.PROXY to "proxy",
            RelayRole.FAVORITE to "feeds",
            RelayRole.TRUSTED to "trusted",
        )

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(180)
        val roleArg = args.flag("roles")
        args.rejectUnknown()
        val roles =
            roleArg?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.map {
                ROLE_NAMES[it] ?: return Output.error("bad_args", "unknown role: $it (one of ${ROLE_NAMES.keys.joinToString(", ")})")
            } ?: ROLE_NAMES.values.filter { it in RelayRole.CHECKUP_ORDER }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val self = ctx.identity.pubKeyHex
            val nip65 = ctx.relaysOf(self)
            val lists =
                roles.associateWith { role ->
                    when (role) {
                        RelayRole.OUTBOX -> nip65?.allWriteRelaysNorm().orEmpty()
                        RelayRole.INBOX -> nip65?.allReadRelaysNorm().orEmpty()
                        else -> FLAT_OF[role]?.let { RelayCommands.flatRelays(ctx, self, it) }.orEmpty()
                    }.distinct()
                }
            val blocked = RelayCommands.flatRelays(ctx, self, "blocked").toSet()
            val latest =
                RelayCheckupSubject.KNOWN_KINDS
                    .mapNotNull { kind ->
                        val event =
                            if (kind == KeyPackageEvent.KIND) {
                                ctx.store.query<Event>(Filter(authors = listOf(self), kinds = listOf(kind))).maxByOrNull { it.createdAt }
                            } else {
                                ctx.latestReplaceable(self, kind)
                            }
                        event?.let { kind to it }
                    }.toMap()

            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            try {
                val checkup = RelayCheckup(CliSubject(ctx, self, lists, blocked, latest), scope)
                checkup.start(roles.toSet())
                val done = withTimeoutOrNull(timeoutMs) { checkup.state.first { it.phase == CheckupPhase.DONE } }
                if (done == null) {
                    checkup.stop()
                    System.err.println("[relay-checkup] stopped after ${timeoutMs / 1000} s; reporting what finished")
                }
                // The stopped run settles at once; a check stuck in a blocking call must not hold amy past --timeout.
                val state = done ?: withTimeoutOrNull(STOP_GRACE_MS) { checkup.state.first { it.phase == CheckupPhase.DONE } } ?: checkup.state.value
                Output.emit(report(state))
                // 124: the run timed out (partial report); 1: it could not check (no relays, offline, signer).
                return when {
                    done == null -> 124
                    state.failure != null -> 1
                    else -> 0
                }
            } finally {
                scope.cancel()
            }
        }
    }

    /** The account as `amy` holds it: lists and latest events precomputed from the local store. */
    private class CliSubject(
        private val ctx: Context,
        override val pubKey: HexKey,
        private val lists: Map<RelayRole, List<NormalizedRelayUrl>>,
        private val blocked: Set<NormalizedRelayUrl>,
        private val latest: Map<Int, Event>,
    ) : RelayCheckupSubject {
        override val signer: NostrSigner get() = ctx.signer

        override fun relaysIn(role: RelayRole) = lists[role].orEmpty()

        override fun isBlocked(relay: NormalizedRelayUrl) = relay in blocked

        override fun canDial(relay: NormalizedRelayUrl) = true

        // The run's own client (it logs in as the account); the run must not close it.
        override fun crawlClient(): INostrClient =
            object : INostrClient by ctx.client {
                override fun close() {}
            }

        override fun anonymousClient(): INostrClient = NostrClient(BasicOkHttpWebSocket.Builder { ctx.sockets })

        override suspend fun relayInfo(relay: NormalizedRelayUrl): Nip11Answer {
            val info = ctx.relayInfo(relay)
            return Nip11Answer(info, if (info == null) "no NIP-11 document" else null)
        }

        override fun latestOwn(kind: Int): Event? = latest[kind]

        override suspend fun ownCopy(filter: Filter): List<Event> = ctx.store.query(filter)

        override suspend fun followsSample(n: Int): List<HexKey> {
            val follows =
                (ctx.latestReplaceable(pubKey, ContactListEvent.KIND) as? ContactListEvent)
                    ?.verifiedFollowKeySet()
                    ?.filter { it != pubKey }
                    .orEmpty()
            val (known, unknown) = follows.shuffled().partition { latestKnown(AdvertisedRelayListEvent.KIND, it) != null }
            return (known + unknown).take(n)
        }

        override suspend fun latestKnown(
            kind: Int,
            author: HexKey,
        ): Event? = ctx.latestReplaceable(author, kind)

        override suspend fun knownKindOf(id: HexKey): Int? =
            ctx.store
                .query<Event>(Filter(ids = listOf(id)))
                .firstOrNull()
                ?.kind
    }

    private fun report(state: RelayCheckupState): Map<String, Any?> =
        linkedMapOf(
            "started_at" to state.startedAt,
            "finished_at" to state.finishedAt,
            "failure" to state.failure?.name?.lowercase(),
            "problem_count" to state.problemCount,
            "roles" to
                state.roles.map {
                    linkedMapOf(
                        "role" to it.role.name.lowercase(),
                        "relays" to it.relays.map { r -> r.url },
                        "healthy" to it.healthy,
                        "advice" to it.advice.name.lowercase(),
                        "to_add" to it.toAdd,
                        "status" to it.status.name.lowercase(),
                    )
                },
            "findability" to
                state.findability.map {
                    linkedMapOf(
                        "kind" to it.kind,
                        "up_to_date" to it.upToDate,
                        "total" to it.total,
                        "stale" to it.stale.map { r -> r.url },
                        "missing" to it.missing.map { r -> r.url },
                        "status" to it.status.name.lowercase(),
                    )
                },
            "relays" to state.relays.values.map(::relayReport),
        )

    private fun relayReport(result: RelayResult): Map<String, Any?> =
        linkedMapOf(
            "relay" to result.relay.url,
            "worst" to result.worst.name.lowercase(),
            "connect_ms" to result.connectMs,
            "verdicts" to
                result.perRole.mapKeys { it.key.name.lowercase() }.mapValues {
                    it.value.verdict.name
                        .lowercase()
                },
            "checks" to result.common.map(::checkReport),
            "role_checks" to result.perRole.mapKeys { it.key.name.lowercase() }.mapValues { it.value.checks.map(::checkReport) },
            "evidence" to result.evidence.map { linkedMapOf("sent" to it.sent, "received" to it.received) },
        )

    private fun checkReport(check: RelayCheck): Map<String, Any?> =
        when (check) {
            is RelayCheck.Connects -> linkedMapOf("check" to "connects", "reach" to check.reach.name.lowercase(), "connect_ms" to check.connectMs, "read_ms" to check.readMs, "message" to check.message)
            is RelayCheck.Info -> linkedMapOf("check" to "info", "name" to check.info?.name, "paid" to check.paid, "auth_required" to check.authRequired, "payments_url" to check.paymentsUrl, "error" to check.error)
            is RelayCheck.Write -> linkedMapOf("check" to if (check.asStranger) "stranger_write" else "write", "outcome" to check.outcome.name.lowercase(), "message" to check.message, "elapsed_ms" to check.elapsedMs, "after_login" to check.afterLogin)
            is RelayCheck.Replaceables -> linkedMapOf("check" to "replaceables", "kinds" to check.kinds.mapKeys { it.key.toString() }.mapValues { it.value.name.lowercase() })
            is RelayCheck.Holds -> linkedMapOf("check" to "holds", "found" to check.found, "expected" to check.expected, "missing" to check.missing, "exact" to check.exact, "older_history" to check.olderHistory, "oldest_found" to check.oldestFound)
            is RelayCheck.Anonymous -> linkedMapOf("check" to "anonymous", "should_refuse" to check.shouldRefuse, "served" to check.served, "refused" to check.refusedMessage)
            is RelayCheck.Search -> linkedMapOf("check" to "search", "supports_nip50" to check.supportsNip50, "found_user" to check.foundUser)
            is RelayCheck.Sample -> linkedMapOf("check" to "sample", "events" to check.events, "authors" to check.authors, "from_follows" to check.fromFollows)
            is RelayCheck.Delivered -> linkedMapOf("check" to if (check.live) "delivered_live" else "read_back", "delivered" to check.delivered)
            is RelayCheck.LoggedInStranger -> linkedMapOf("check" to "logged_in_stranger", "served" to check.served, "refused" to check.refusedMessage)
            is RelayCheck.Deletion -> linkedMapOf("check" to "deletion", "deleted" to check.deleted)
            is RelayCheck.OthersVisible -> linkedMapOf("check" to "others_visible", "authors" to check.authors, "events" to check.events)
            is RelayCheck.FollowsLists -> linkedMapOf("check" to "follows_relay_lists", "sampled" to check.sampled, "found" to check.found, "stale" to check.stale, "current" to check.current)
        } + ("status" to check.status.name.lowercase())
}
