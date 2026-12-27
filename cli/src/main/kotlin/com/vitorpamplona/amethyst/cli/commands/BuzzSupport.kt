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

import com.vitorpamplona.amethyst.cli.AmyPlatformFactories
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.latestBuzzEdit
import com.vitorpamplona.amethyst.commons.model.preferences.BuzzWorkspaceStore
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.OwnerAttestation
import com.vitorpamplona.quartz.buzz.stream.StreamMessageEditEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate

/**
 * A workspace relay named on the command line. Naming it to a Buzz verb is what says it speaks
 * Buzz, so it is marked before the first connection: an AUTH to it then carries the owner
 * attestation this account holds (`buzz attest hold`).
 */
internal fun buzzRelay(url: String): NormalizedRelayUrl? = normalizeGroupRelay(url)?.also(BuzzRelayDialect::mark)

/** [publishScoped] for a Buzz workspace, refusing more than [words] positionals before anything is signed. */
internal suspend fun publishToBuzz(
    dataDir: DataDir,
    rest: Array<String>,
    usage: String,
    words: Int,
    allowedFlags: Array<String> = emptyArray(),
    build: (relay: NormalizedRelayUrl, groupId: String, args: Args) -> EventTemplate<out Event>,
): Int {
    val args = Args(rest)
    args.rejectExtraPositionals(words)
    args.positionalOrNull(0)?.let(::buzzRelay)
    return publishScoped(dataDir, rest, usage, allowedFlags, build)
}

/** The relays a verb that isn't about one workspace reads, and the workspaces this account joined. */
internal object BuzzWorkspaceRelays {
    suspend fun joined(ctx: Context): Set<NormalizedRelayUrl> = BuzzWorkspaceStore.load(AmyPlatformFactories.sharedSettings(ctx.dataDir), ctx.identity.pubKeyHex)

    /** Remembers [relay]; false when it already was. */
    suspend fun remember(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): Boolean = save(ctx) { it + relay }

    /** Forgets [relay]; false when it wasn't remembered. */
    suspend fun forget(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): Boolean = save(ctx) { it - relay }

    private suspend fun save(
        ctx: Context,
        change: (Set<NormalizedRelayUrl>) -> Set<NormalizedRelayUrl>,
    ): Boolean {
        val before = joined(ctx)
        val after = change(before)
        if (after == before) return false
        BuzzWorkspaceStore.save(AmyPlatformFactories.sharedSettings(ctx.dataDir), ctx.identity.pubKeyHex, after)
        return true
    }

    /**
     * The `--relays` given, else the joined workspaces, else ([outbox]) the account's outbox, where a
     * persona may also live. Fails with `no_relays` rather than reading nothing and reporting none.
     */
    suspend fun of(
        ctx: Context,
        relaysFlag: String?,
        outbox: Boolean = true,
    ): Set<NormalizedRelayUrl> {
        if (relaysFlag != null) {
            return relaysFlag.split(",").mapNotNullTo(LinkedHashSet()) { buzzRelay(it) }.ifEmpty {
                throw CliFailure("no_relays", "no usable relays in --relays: expected comma-separated ws:// or wss:// urls, got '$relaysFlag'")
            }
        }
        joined(ctx).ifEmpty { null }?.let { return it.onEach(BuzzRelayDialect::mark) }
        val fallback = if (outbox) ctx.outboxRelays() else emptySet()
        return fallback.ifEmpty { throw CliFailure("no_relays", "no Buzz workspace joined: pass --relays wss://…, or remember one with `amy buzz workspaces add RELAY`") }
    }
}

/** The edit each message shows, by the app's rule: its author's newest, or that of the author's verified owner. */
internal class BuzzEdits private constructor(
    private val edits: List<StreamMessageEditEvent>,
    private val relayKey: HexKey?,
    private val owners: Map<HexKey, HexKey>,
) {
    fun of(message: Event): StreamMessageEditEvent? = latestBuzzEdit(message, edits, relayKey) { owners[it] }

    companion object {
        /** Ids per filter: the ceiling many relays put on one. */
        private const val IDS_PER_FILTER = 100

        suspend fun load(
            ctx: Context,
            relay: NormalizedRelayUrl,
            groupId: String,
            messages: List<Event>,
            timeoutMs: Long,
        ): BuzzEdits {
            if (messages.isEmpty()) return BuzzEdits(emptyList(), null, emptyMap())
            val filters =
                messages.map { it.id }.chunked(IDS_PER_FILTER).map {
                    Filter(kinds = listOf(StreamMessageEditEvent.KIND), tags = mapOf("h" to listOf(groupId), "e" to it))
                }
            val edits = ctx.drain(mapOf(relay to filters), timeoutMs, pendingOnAuthRequired = true).map { it.second }.filterIsInstance<StreamMessageEditEvent>()
            if (edits.isEmpty()) return BuzzEdits(edits, null, emptyMap())
            // An owner may edit its agent's message: the agent's profile says who that is.
            val byId = messages.associateBy { it.id }
            val foreign =
                edits.mapNotNullTo(HashSet()) { edit ->
                    edit
                        .editedMessage()
                        ?.let(byId::get)
                        ?.pubKey
                        ?.takeIf { it != edit.pubKey }
                }
            if (foreign.isEmpty()) return BuzzEdits(edits, null, emptyMap())
            val profiles =
                ctx
                    .drain(mapOf(relay to listOf(Filter(kinds = listOf(MetadataEvent.KIND), authors = foreign.toList()))), timeoutMs, pendingOnAuthRequired = true)
                    .map { it.second }
                    .groupBy { it.pubKey }
                    .mapValues { (_, all) -> all.maxBy { it.createdAt } }
            val owners = profiles.mapNotNull { (author, profile) -> OwnerAttestation.verifiedOwnerOf(author, profile.kind, profile.createdAt, profile.tags)?.let { author to it } }.toMap()
            return BuzzEdits(edits, ctx.relayInfo(relay)?.self, owners)
        }
    }
}
