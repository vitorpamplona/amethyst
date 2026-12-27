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
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckup
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopySpec
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargets
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.eventsync.FileCopyCheckpoints
import com.vitorpamplona.amethyst.commons.relays.move.MoveStep
import com.vitorpamplona.amethyst.commons.relays.move.RelayMove
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveHost
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveState
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath
import java.io.File

/** The run's own client, which logs in as the account, for a tool that closes the one it is given. */
internal class BorrowedClient(
    private val client: INostrClient,
) : INostrClient by client {
    override fun close() = Unit
}

/**
 * The relay verbs that copy history: `relay gather` (the app's Relay Sync), `relay local` (its local
 * relays) and `relay move` (its Move wizard), over commons' [EventSync] and [RelayMove].
 */
internal object RelayCopyCommands {
    private const val COPY_SECS = 600L

    // ------------------------------------------------------------------
    // relay gather
    // ------------------------------------------------------------------

    suspend fun gather(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(COPY_SECS)
        val from = relays(args.flag("from"))
        val since = args.flag("since")?.let { number("since", it) }
        val until = args.flag("until")?.let { number("until", it) }
        val kinds = args.flag("kind")?.split(',')?.map { number("kind", it.trim()).toInt() }
        val negentropy = args.bool("negentropy")
        val resume = args.bool("resume")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (resume && (from.isNotEmpty() || since != null || until != null || kinds != null || negentropy)) {
            return Output.error("bad_args", "--resume goes on with the copy as it was started; it takes no other option but --timeout")
        }

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val targets =
                CopyTargets(
                    authored = targets(ctx, RelayRole.OUTBOX),
                    mentions = targets(ctx, RelayRole.INBOX),
                    dms = targets(ctx, RelayRole.DM_INBOX),
                )
            val sources = ctx.dialable(from.ifEmpty { ctx.anyRelays() + ctx.nip65ReadRelays() }).toList()
            val spec =
                CopySpec(
                    pubKey = ctx.identity.pubKeyHex,
                    sources = sources,
                    targets = targets,
                    kinds = kinds,
                    since = since,
                    until = until,
                    useNegentropy = negentropy,
                )
            if (targets.isEmpty() && !resume) return Output.error("no_relays", "your outbox, inbox and DM relay lists are empty (`amy relay add URL`)")
            copy(ctx, spec, File(dataDir.appDir, CHECKPOINT_FILE), resume, timeoutMs)
        }
    }

    /**
     * Runs [spec], or with [resume] what the last run left in [checkpoint]. A copy that does not
     * finish in [timeoutMs] keeps how far it got there.
     */
    private suspend fun copy(
        ctx: Context,
        spec: CopySpec,
        checkpoint: File?,
        resume: Boolean,
        timeoutMs: Long,
    ): Int {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val hints = nip77Hints(ctx, spec.sources + spec.targets.authored + spec.targets.mentions + spec.targets.dms)
            val sync =
                EventSync(
                    accountPubKey = spec.pubKey,
                    relayDb = { spec.sources },
                    outboxTargets = { spec.targets.authored },
                    inboxTargets = { spec.targets.mentions },
                    dmTargets = { spec.targets.dms },
                    clientBuilder = { BorrowedClient(ctx.client) },
                    scope = scope,
                    nip77Hint = hints::get,
                    checkpoints = checkpoint?.let { FileCopyCheckpoints(it.toOkioPath()) },
                )
            if (resume && sync.loadCheckpoint() == null) return Output.error("not_found", "no unfinished copy to resume")

            if (resume) sync.resume() else sync.start(spec)
            val ended: (EventSync.SyncState) -> Boolean = { it is EventSync.SyncState.Done || it is EventSync.SyncState.Error }
            val inTime = withTimeoutOrNull(timeoutMs) { sync.syncState.first(ended) }
            if (inTime == null) sync.stop()
            return when (val state = inTime ?: sync.syncState.value) {
                is EventSync.SyncState.Done -> {
                    Output.emit(
                        mapOf(
                            "sources" to spec.sources.map { it.url },
                            "outbox" to spec.targets.authored.map { it.url },
                            "inbox" to spec.targets.mentions.map { it.url },
                            "dm" to spec.targets.dms.map { it.url },
                            "found" to state.totalEventsReceived,
                            "sent" to state.totalEventsSent,
                            "copied" to state.totalEventsAccepted,
                            "complete" to state.isComplete,
                            "offline" to state.isOffline,
                            "missed_targets" to state.missedTargets.map { it.url },
                            "unfinished_sources" to state.unfinishedSources.map { it.url },
                            "resumable" to (checkpoint != null && sync.checkpoint.value != null),
                            "elapsed_ms" to state.durationMs,
                        ),
                    )
                    when {
                        inTime == null -> 124
                        state.isComplete -> 0
                        else -> 1
                    }
                }

                is EventSync.SyncState.Error -> {
                    Output.error("copy_failed", state.message)
                }

                else -> {
                    Output.error("timeout", "the copy did not finish in ${timeoutMs / 1000} s")
                }
            }
        } finally {
            scope.cancel()
        }
    }

    // ------------------------------------------------------------------
    // relay local
    // ------------------------------------------------------------------

    suspend fun local(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val verb = rest.firstOrNull() ?: "list"
        val args = Args(rest.drop(1).toTypedArray())
        if (verb == "sync") return localSync(dataDir, args)
        args.rejectUnknown()
        val urls = args.positional.map { it.normalizeRelayUrlOrNull() ?: return Output.invalidRelayUrl(it) }
        when (verb) {
            "add", "remove", "rm" -> {
                args.positional(0, "url")
                args.rejectExtraPositionals(1)
            }

            "set" -> {
                args.positional(0, "url")
            }

            "clear", "list" -> {
                args.rejectExtraPositionals(0)
            }

            else -> {
                return Output.error("bad_args", "relay local $verb (list|add|remove|set|clear|sync)")
            }
        }

        return Context.open(dataDir).use { ctx ->
            val state = ctx.account().localRelayList
            val held = state.flow.value.toList()
            val next =
                when (verb) {
                    "add" -> (held + urls).distinct()
                    "remove", "rm" -> held - urls.toSet()
                    "set" -> urls.distinct()
                    "clear" -> emptyList()
                    else -> held
                }
            if (next != held) state.saveRelayList(next) {}
            val report = mapOf("noun" to "local", "relays" to next.map { it.url })
            Output.emit(if (verb == "list") report else report + ("changed" to (next != held)))
            0
        }
    }

    private suspend fun localSync(
        dataDir: DataDir,
        args: Args,
    ): Int {
        val timeoutMs = args.timeoutMs(COPY_SECS)
        val negentropy = args.bool("negentropy")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val local = targets(ctx, RelayRole.LOCAL)
            if (local.isEmpty()) return Output.error("no_relays", "no local relay is set (`amy relay local add URL`)")
            val sources = (targets(ctx, RelayRole.OUTBOX) + targets(ctx, RelayRole.PRIVATE_HOME) + targets(ctx, RelayRole.INBOX) + targets(ctx, RelayRole.DM_INBOX)) - local
            if (sources.isEmpty()) return Output.error("no_relays", "your relay lists name no other relay to copy from")
            val spec =
                CopySpec(
                    pubKey = ctx.identity.pubKeyHex,
                    sources = sources.toList(),
                    targets = CopyTargets(authored = local, mentions = local, dms = local),
                    useNegentropy = negentropy,
                )
            copy(ctx, spec, checkpoint = null, resume = false, timeoutMs)
        }
    }

    // ------------------------------------------------------------------
    // relay move
    // ------------------------------------------------------------------

    suspend fun move(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(COPY_SECS)
        val to = relays(args.requireFlag("to")).singleOrNull() ?: return Output.error("bad_args", "--to takes one relay url")
        val from = args.flag("from")?.let { relays(it).singleOrNull() ?: return Output.error("bad_args", "--from takes one relay url") }
        val keepOld = args.bool("keep-old")
        val movable = RelayCheckupCommand.ROLE_NAMES.filterValues { it in RelayMove.MOVABLE_ROLES }
        val roles =
            args.flag("roles")?.split(',')?.mapTo(LinkedHashSet()) {
                movable[it.trim()] ?: return Output.error("bad_args", "relay move takes the roles ${movable.keys.joinToString(", ")}, not ${it.trim()}")
            }
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (from == to) return Output.error("bad_args", "--from and --to are the same relay")
        if (from == null && keepOld) return Output.error("bad_args", "--keep-old needs --from; without it no list changes")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val held = RelayMove.MOVABLE_ROLES.associateWith { RelayCommands.relaysIn(ctx, it) }
            val moving = roles ?: held.filterValues { from != null && from in it }.keys
            if (from != null) {
                val absent = moving.filter { from !in held.getValue(it) }
                if (moving.isEmpty() || absent.isNotEmpty()) {
                    return Output.error("not_found", "${from.url} is not in your ${absent.ifEmpty { RelayMove.MOVABLE_ROLES }.joinToString { roleName(it) }} list")
                }
            }

            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            try {
                val host = CliMoveHost(ctx, scope, held, nip77Hints(ctx, held.values.flatten() + to))
                val move = RelayMove(host, RelayCheckup(RelayCheckupCommand.subject(ctx), scope))
                val end = withTimeoutOrNull(timeoutMs) { run(move, from, to, moving, removeOld = !keepOld) }
                if (end == null) move.stop()
                report(move.state.value, switched = end == true, timedOut = end == null)
            } finally {
                scope.cancel()
            }
        }
    }

    /** Walks the wizard's steps; true when the lists were switched (or none had to be). */
    private suspend fun run(
        move: RelayMove,
        from: NormalizedRelayUrl?,
        to: NormalizedRelayUrl,
        roles: Set<RelayRole>,
        removeOld: Boolean,
    ): Boolean {
        move.plan(from, to, roles)
        if (!move.state.first { !it.checking }.canStartCopy) return false
        System.err.println("[relay-move] ${to.url} takes your events; copying")
        move.startCopy()
        val copied = move.state.first { it.step == MoveStep.SWITCH || it.step == MoveStep.DONE || it.paused || (it.step == MoveStep.COPYING && it.failure != null) }
        // The list still names the old relay: a new one that lacks events must not take its place unseen.
        if (!copied.isCopyComplete || copied.paused || copied.failure != null) return false
        return copied.step == MoveStep.DONE || move.switch(removeOld)
    }

    private fun report(
        state: RelayMoveState,
        switched: Boolean,
        timedOut: Boolean,
    ): Int {
        val plan = state.plan
        Output.emit(
            linkedMapOf(
                "from" to plan?.from?.url,
                "to" to plan?.to?.url,
                "roles" to plan?.roles?.map { roleName(it) },
                "step" to state.step.name.lowercase(),
                "failure" to state.failure?.name?.lowercase(),
                "found" to state.total,
                "copied" to state.copied,
                "already_there" to state.alreadyThere,
                "refused" to state.refused,
                "copy_complete" to (state.isCopyComplete && state.step in COPIED_STEPS),
                "switched" to (switched && plan?.from != null),
                "sources" to state.sources.map { mapOf("relay" to it.relay.url, "found" to it.found, "new" to it.newEvents, "status" to it.status.name.lowercase()) },
                "preflight" to state.preflight?.let(::verdicts),
                "verify" to state.verify?.let(::verdicts),
            ),
        )
        return when {
            timedOut -> 124
            switched -> 0
            else -> 1
        }
    }

    private fun verdicts(result: RelayResult): Map<String, String> =
        result.perRole.entries.associate { (role, found) ->
            roleName(role) to found.verdict.name.lowercase()
        }

    private class CliMoveHost(
        private val ctx: Context,
        override val scope: CoroutineScope,
        private val lists: Map<RelayRole, List<NormalizedRelayUrl>>,
        hints: Map<NormalizedRelayUrl, Boolean>,
    ) : RelayMoveHost {
        override val pubKey: String get() = ctx.identity.pubKeyHex

        override val copier = EventCopier(clientBuilder = { BorrowedClient(ctx.client) }, nip77Hint = hints::get)

        override fun relaysIn(role: RelayRole) = lists[role].orEmpty()

        // The app adds every relay it has met; amy keeps to the ones the user lists.
        override fun knownRelays() = lists.values.flatten().distinct()

        override suspend fun replaceRelay(
            role: RelayRole,
            relay: NormalizedRelayUrl,
            replacing: NormalizedRelayUrl?,
        ): Boolean {
            val current = RelayCommands.relaysIn(ctx, role)
            val next = if (replacing != null && replacing in current) current.map { if (it == replacing) relay else it }.distinct() else (current + relay).distinct()
            return next == current || role in RelayCommands.saveAndPublish(ctx, mapOf(role to next))
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private const val CHECKPOINT_FILE = "relay-gather.json"
    private val COPIED_STEPS = setOf(MoveStep.VERIFYING, MoveStep.SWITCH, MoveStep.DONE)

    private fun roleName(role: RelayRole): String =
        RelayCheckupCommand.ROLE_NAMES.entries
            .firstOrNull { it.value == role }
            ?.key ?: role.name.lowercase()

    private suspend fun targets(
        ctx: Context,
        role: RelayRole,
    ): Set<NormalizedRelayUrl> = ctx.dialable(RelayCommands.relaysIn(ctx, role))

    /** Whether each relay's NIP-11 lists NIP-77; a relay that says nothing is left out, and so is tried. */
    private suspend fun nip77Hints(
        ctx: Context,
        relays: Collection<NormalizedRelayUrl>,
    ): Map<NormalizedRelayUrl, Boolean> =
        coroutineScope {
            relays
                .distinct()
                .map { relay -> async { ctx.relayInfo(relay)?.supported_nips?.let { relay to ("77" in it) } } }
                .awaitAll()
                .filterNotNull()
                .toMap()
        }

    private fun relays(raw: String?): Set<NormalizedRelayUrl> =
        raw
            ?.split(',')
            ?.map { it.trim().normalizeRelayUrlOrNull() ?: throw IllegalArgumentException("invalid relay url: ${it.trim()}") }
            ?.toSet()
            .orEmpty()

    private fun number(
        flag: String,
        raw: String,
    ): Long = raw.toLongOrNull()?.takeIf { it >= 0 } ?: throw IllegalArgumentException("--$flag expects a number, got '$raw'")
}
