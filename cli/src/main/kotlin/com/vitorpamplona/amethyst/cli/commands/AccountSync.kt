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
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip78AppSpecific.AppSpecificState
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.OutboxRelayLoader
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.metadata.AccountInfoAndListsFromKeyKinds2
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip72ModCommunities.follow.CommunityListEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Brings the loaded [Account]'s own lists and synced settings up to date for a one-shot verb, the
 * way the apps' account subscription does at login: the newest versions on the account's outbox
 * go into the cache, the account's states read them, and the verb then reads those states (never
 * re-deriving them from raw events).
 */
internal object AccountSync {
    /** What Home and the hidden-users state read: the follow lists, the mute and block lists, the settings. */
    private val HOME_LIST_KINDS =
        listOf(
            ContactListEvent.KIND,
            MuteListEvent.KIND,
            FollowSetEvent.KIND,
            StarterPackEvent.KIND,
            CommunityListEvent.KIND,
        ) + AccountInfoAndListsFromKeyKinds2

    private fun settingsFilter(account: Account) =
        Filter(
            authors = listOf(account.pubKey),
            kinds = listOf(AppSpecificDataEvent.KIND),
            tags = mapOf("d" to listOf(AppSpecificState.APP_SPECIFIC_DATA_D_TAG)),
            limit = 1,
        )

    /**
     * The newest NIP-78 settings blob on the account's outbox relays, applied to the account (it
     * decrypts on IO) before this returns. [FetchAllResult.anyRelayServed] false means no relay
     * answered; the returned event is null when none holds a blob.
     */
    suspend fun readSyncedSettings(
        ctx: Context,
        account: Account,
        timeoutMs: Long,
    ): Pair<FetchAllResult, AppSpecificDataEvent?> {
        val fetched = ctx.drainResult(ctx.outboxRelays().associateWith { listOf(settingsFilter(account)) }, timeoutMs)
        val newest = fetched.events.mapNotNull { it.second as? AppSpecificDataEvent }.maxByOrNull { it.createdAt }
        return fetched to newest
    }

    /** Whether the account took [event] as its settings within [timeoutMs] (it decrypts on IO). */
    suspend fun awaitApplied(
        account: Account,
        event: AppSpecificDataEvent,
        timeoutMs: Long,
    ): Boolean =
        withTimeoutOrNull(timeoutMs) {
            while (account.settings.backupAppSpecificData?.id != event.id) {
                // Older than one the account already holds: that one is the newest.
                val held = account.settings.backupAppSpecificData
                if (held != null && held.createdAt >= event.createdAt) return@withTimeoutOrNull true
                delay(POLL_MS)
            }
            true
        } ?: false

    /**
     * The account's follow lists (kind 3, follow sets, starter packs, interests, geohashes,
     * communities), mute and block lists, subscribed mute sets and the sets they name, relay lists
     * and synced settings, from its outbox, then settled in the account's states: what Home and
     * `hiddenUsers` read.
     */
    suspend fun refreshHomeLists(
        ctx: Context,
        account: Account,
        timeoutMs: Long,
    ) {
        val lists = Filter(authors = listOf(account.pubKey), kinds = HOME_LIST_KINDS)
        val outbox = ctx.outboxRelays()
        val fetched = ctx.drainResult(outbox.associateWith { listOf(lists, settingsFilter(account)) }, timeoutMs)
        fetched.events
            .mapNotNull { it.second as? AppSpecificDataEvent }
            .filter { it.pubKey == account.pubKey }
            .maxByOrNull { it.createdAt }
            ?.let { awaitApplied(account, it, timeoutMs) }

        // The subscribed mute sets are other people's: fetched where their authors write.
        val subscriptions = account.subscribedMuteSetsList.flow.settled()
        if (subscriptions.isNotEmpty()) {
            MuteSetSupport.fetchSets(ctx, subscriptions.map { RawEventSupport.AddressRef(it.address, setOfNotNull(it.relayHint)) }, timeoutMs)
        }
    }

    /**
     * Readies the account's relay choices for [com.vitorpamplona.amethyst.commons.model.AccountBroadcastRelaySource]:
     * the follows' relay lists the store holds go into the account's cache (the app's "everywhere"
     * set is its follows' relays plus all of its own), and the states that decrypt a private list
     * (private outbox, broadcast relays) or map on IO are awaited until they show what the cache
     * holds. Bounded by [timeoutMs]; a state still behind then routes with what it has. Without
     * [everywhere] only the account's own lists are awaited.
     */
    suspend fun awaitRoutingLists(
        ctx: Context,
        account: Account,
        everywhere: Boolean = true,
        timeoutMs: Long = ROUTING_SETTLE_MS,
    ) {
        val follows = if (everywhere) account.kind3FollowList.flow.value.authors else emptySet()
        if (follows.isNotEmpty()) {
            val relayLists = Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = follows.toList())
            val stored = ctx.store.query<Event>(relayLists)
            stored.forEach { ctx.graph.cache.justConsume(it, null, false) }
            // The follows the store knows nothing of: their kind:10002 from the index relays, as
            // the app's relay-list loading would have them. Fetched once; the store keeps them.
            val missing = follows - stored.mapTo(HashSet()) { it.pubKey }
            if (missing.isNotEmpty()) {
                val fetch = Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = missing.toList())
                ctx
                    .drain((ctx.indexRelays() + ctx.bootstrapRelays()).associateWith { listOf(fetch) }, FOLLOW_LISTS_IDLE_MS)
                    .forEach { (relay, event) -> ctx.graph.cache.justConsume(event, relay, false) }
            }
        }
        withTimeoutOrNull(timeoutMs) {
            val private = account.privateStorageRelayList
            val privateRelays = private.normalizePrivateOutboxRelayListWithBackup(private.getPrivateOutboxRelayListFlow().value.note)
            private.flow.first { it == privateRelays }
            val broadcast = account.broadcastRelayList
            val broadcastRelays = broadcast.normalizeBroadcastRelayListWithBackup(broadcast.getBroadcastRelayListFlow().value.note)
            broadcast.flow.first { it == broadcastRelays }
            account.outboxRelays.flow.first { it == account.outboxRelays.current() }
            if (!everywhere) return@withTimeoutOrNull
            val proxy = account.proxyRelayList.flow.value
            val followRelays =
                proxy.ifEmpty {
                    OutboxRelayLoader(true).authorsPerRelaySnapshot(follows, ctx.graph.cache) { it.keys } -
                        account.blockedRelayList.flow.value
                            .toSet()
                }
            account.followOutboxesOrProxy.flow.first { it == followRelays }
            account.followPlusAllMineWithIndex.flow.first { it.containsAll(followRelays) && it.containsAll(account.nip65RelayList.outboxFlow.value) }
        }
    }

    private const val POLL_MS = 50L
    private const val ROUTING_SETTLE_MS = 2_000L
    private const val FOLLOW_LISTS_IDLE_MS = 3_000L
}

/**
 * This flow's value once it stops changing for [quietMs] (at most [maxMs] in all): an account state
 * that maps on IO, samples (the merged follow lists) or decrypts a private part settles before a
 * one-shot verb reads it.
 */
suspend fun <T> StateFlow<T>.settled(
    quietMs: Long = 400,
    maxMs: Long = 4_000,
): T {
    val deadline = System.currentTimeMillis() + maxMs
    var last = value
    var stableSince = System.currentTimeMillis()
    while (System.currentTimeMillis() < deadline) {
        delay(50)
        val now = value
        if (now != last) {
            last = now
            stableSince = System.currentTimeMillis()
        } else if (System.currentTimeMillis() - stableSince >= quietMs) {
            break
        }
    }
    return value
}
