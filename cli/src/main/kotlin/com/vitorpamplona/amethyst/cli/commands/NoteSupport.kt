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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.RelayListChecks
import com.vitorpamplona.amethyst.commons.model.AccountBroadcastRelaySource
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.model.BroadcastRelaySource
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.withoutDeletions
import com.vitorpamplona.amethyst.commons.rendering.EventRendererRegistry
import com.vitorpamplona.amethyst.commons.rendering.RenderContext
import com.vitorpamplona.amethyst.commons.rendering.json.JsonEventFormatter
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import java.util.concurrent.ConcurrentHashMap

/**
 * amy's adapters for the verbs that act on notes (`notes show / reply / quote / react /
 * repost / thread`, `notifications`, `delete`). The logic — lookup, profile loading,
 * the store-backed note cache, thread and notification loading — is commons'
 * `relayClient/oneshot` package; routing, tagging and the event builders are the app's
 * own code. What stays here is the [Context] port, the account's routing inputs and the
 * JSON shape.
 */
object NoteSupport {
    /**
     * [Context]'s store and relay pool as the port the commons one-shot loaders run over.
     * The relay sets are read once: each costs several store reads and one command asks
     * for them many times. [onResult] hears how each fetch ended, by the relays it asked.
     *
     * [skipSilent] is for a read of many steps: a relay that let one fetch time out without sending
     * anything is not asked again through this access, so its timeout is paid once, not per step.
     */
    internal fun access(
        ctx: Context,
        onResult: ((asked: Set<NormalizedRelayUrl>, result: FetchAllResult) -> Unit)? = null,
        skipSilent: Boolean = false,
    ): OneShotRelayAccess =
        object : OneShotRelayAccess {
            private val silent = ConcurrentHashMap.newKeySet<NormalizedRelayUrl>()
            private var bootstrap: Set<NormalizedRelayUrl>? = null
            private var index: Set<NormalizedRelayUrl>? = null

            override val relayListTrust = RelayListChecks(ctx.dataDir.relayListChecksFile)

            override suspend fun query(filter: Filter): List<Event> = ctx.store.query(filter)

            override suspend fun fetch(
                filters: Map<NormalizedRelayUrl, List<Filter>>,
                timeoutMs: Long,
            ): List<Pair<NormalizedRelayUrl, Event>> {
                val asked = if (silent.isEmpty()) filters else filters.filterKeys { it !in silent }
                if (asked.isEmpty()) return emptyList()
                val result = ctx.drainResult(asked, timeoutMs)
                if (skipSilent && result.stalled.isNotEmpty()) silent += result.stalled - result.events.mapTo(HashSet()) { it.first }
                onResult?.invoke(asked.keys, result)
                return result.events
            }

            override suspend fun bootstrapRelays() = bootstrap ?: ctx.bootstrapRelays().also { bootstrap = it }

            override suspend fun indexRelays() = index ?: ctx.indexRelays().also { index = it }
        }

    /** What [filter] matches on [relays] and in the store, less what its authors deleted since. */
    suspend fun read(
        ctx: Context,
        filter: Filter,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): List<Event> {
        ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs)
        return access(ctx).withoutDeletions(ctx.store.query<Event>(filter), relays, timeoutMs)
    }

    /** Whom [event] is addressed to ([BroadcastRelayPlanner.addressedPeople], the planner's rule). */
    fun addressedPeople(event: Event): List<HexKey> = BroadcastRelayPlanner.addressedPeople(event)

    /**
     * NIP-29 group content exists on its host relay only; the planner routes anything about it
     * there once [notes] knows the host, which it learns from the relay that served the event.
     * A store hit has no relay, so the host is taken from [extraRelays] (`--relay`), and with
     * neither this returns the error exit code: routing on would publish group content to
     * public relays.
     */
    fun requireGroupHost(
        notes: OneShotNoteCache,
        target: Event,
        extraRelays: Set<NormalizedRelayUrl>,
    ): Int? {
        if (!target.isGroupScoped() || notes.cache.relayGroupHostsFor(target).isNotEmpty()) return null
        // One not signed yet (a draft) was seen on no relay, and answers itself.
        if (extraRelays.isNotEmpty() && target.sig.isNotEmpty()) notes.add(target, extraRelays)
        target.groupId()?.let { group -> extraRelays.forEach { notes.cache.getOrCreateRelayGroupChannel(GroupId(group, it)) } }
        if (notes.cache.relayGroupHostsFor(target).isNotEmpty()) return null
        // Only a kind the cache files into its room (a chat message) names the host by being seen
        // there; a reaction or repost doesn't. `--relay HOST` is the caller naming the host.
        val groupId = target.groupId()
        if (groupId != null && extraRelays.isNotEmpty()) {
            extraRelays.forEach { notes.cache.getOrCreateRelayGroupChannel(GroupId(groupId, it)) }
            return null
        }
        return Output.error(
            "bad_args",
            "${if (target.sig.isEmpty()) "this draft" else "event ${target.id}"} belongs to NIP-29 group '${target.groupId()}' and its host relay is unknown; pass --relay HOST",
        )
    }

    /**
     * The app's routing over [notes] with the loaded account's relay choices
     * ([AccountBroadcastRelaySource], what the app's `EventBroadcaster` routes with): its
     * outbox, private and broadcast relays, inbox, and "everywhere", which is its follows'
     * relays plus all of its own and the index ones.
     *
     * "Everywhere" is the costly part to settle (every follow's kind:10002, fetched for the ones
     * the store lacks), and only a kind:0 or kind:10002, or an event about one, is routed there.
     * With [everywhere] false it is not waited for: pass false where the planner can't reach it
     * (gift wraps go to their recipients' DM relays), or route through [route], which settles it
     * only when the routing asked for it.
     */
    suspend fun planner(
        ctx: Context,
        notes: OneShotNoteCache,
        everywhere: Boolean = true,
    ): BroadcastRelayPlanner = planner(ctx, notes, everywhere, onEverywhere = null)

    /**
     * [block] over a [planner] that has not settled the follows' relays; when [block] asked for
     * "everywhere" (it routed a kind:0 or kind:10002, or something about one), it runs again over
     * one that has. [block] must have no side effects: it may run twice.
     */
    suspend fun <T> route(
        ctx: Context,
        notes: OneShotNoteCache,
        block: (BroadcastRelayPlanner) -> T,
    ): T {
        var askedEverywhere = false
        val cheap = block(planner(ctx, notes, everywhere = false) { askedEverywhere = true })
        return if (askedEverywhere) block(planner(ctx, notes, everywhere = true)) else cheap
    }

    private suspend fun planner(
        ctx: Context,
        notes: OneShotNoteCache,
        everywhere: Boolean,
        onEverywhere: (() -> Unit)?,
    ): BroadcastRelayPlanner {
        val me = ctx.identity.pubKeyHex
        notes.addUsers(listOf(me))
        // The planner recognises our own events by finding our User in the cache (as the app
        // always does); create it even when the store holds nothing of ours yet.
        notes.user(me)
        val account = ctx.account()
        AccountSync.awaitRoutingLists(ctx, account, everywhere)
        val source = overrideStockRelays(ctx, AccountBroadcastRelaySource(account) { notes.user(me) })
        // With no kind:10086 the account indexes on the apps' default set, which
        // `AMY_BOOTSTRAP_RELAYS` replaces in amy, as everywhere amy falls back to a public set.
        val ownIndex = account.indexerRelayList.getIndexerRelayList() != null
        if (ownIndex && onEverywhere == null) return BroadcastRelayPlanner(notes.cache, source)
        val defaults = if (ownIndex) emptySet() else account.indexerRelayList.flow.value
        val index = if (ownIndex) emptySet() else ctx.indexRelays()
        return BroadcastRelayPlanner(
            notes.cache,
            object : BroadcastRelaySource by source {
                override fun everywhereRelays(): Set<NormalizedRelayUrl> {
                    onEverywhere?.invoke()
                    return if (ownIndex) source.everywhereRelays() else source.everywhereRelays() - defaults + index
                }
            },
        )
    }

    /** [source] with `AMY_BOOTSTRAP_RELAYS` in place of the stock relays, or as it is when that is not set. */
    private suspend fun overrideStockRelays(
        ctx: Context,
        source: BroadcastRelaySource,
    ): BroadcastRelaySource {
        if (Context.bootstrapOverride() == null) return source
        val notification = ctx.withoutStockRelays(source.notificationRelays())
        val outbox = ctx.withoutStockRelays(source.outboxRelays())
        val personal = ctx.withoutStockRelays(source.personalOutboxRelays())
        val everywhere = ctx.withoutStockRelays(source.everywhereRelays())
        return object : BroadcastRelaySource by source {
            override fun notificationRelays() = notification

            override fun outboxRelays() = outbox

            override fun personalOutboxRelays() = personal

            override fun everywhereRelays() = everywhere
        }
    }

    fun render(
        event: Event,
        renderCtx: RenderContext,
        includeBody: Boolean = true,
    ): Map<String, Any?> = JsonEventFormatter.toMap(EventRendererRegistry.render(event, renderCtx), includeBody)

    /** The `target` block every interaction verb echoes back. */
    fun targetFields(target: LocatedEvent): Map<String, Any?> =
        mapOf(
            "event_id" to target.event.id,
            "kind" to target.event.kind,
            "author" to target.event.pubKey,
            "source" to target.source,
        )
}
