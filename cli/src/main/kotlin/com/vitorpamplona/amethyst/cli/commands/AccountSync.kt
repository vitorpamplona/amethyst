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
import com.vitorpamplona.amethyst.cli.RelayListMisses
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.nip78AppSpecific.AppSpecificState
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowListsState
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.OutboxRelayLoader
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.metadata.AccountInfoAndListsFromKeyKinds
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.metadata.AccountInfoAndListsFromKeyKinds2
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.metadata.AmethystMetadataKinds
import com.vitorpamplona.quartz.buzz.agentProfiles.AgentProfileEvent
import com.vitorpamplona.quartz.experimental.ephemChat.list.EphemeralChatListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_EOSE
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip28PublicChat.list.PublicChatListEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip51Lists.PinListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkSet.BookmarkSetEvent
import com.vitorpamplona.quartz.nip51Lists.favoriteAlgoFeedsList.FavoriteAlgoFeedsListEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip72ModCommunities.follow.CommunityListEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

    /**
     * The account's own kinds that its states read out of the cache, which [Context.account] files
     * in from the store before the account reads them: what the apps' account subscription loads
     * at login (metadata, follows, relay lists, NIP-51 lists, the settings blob, contact cards) and
     * the lists and sets the other states and Home read. Queried by kind, so a store holding years
     * of the user's notes and reactions does not hand them all over to be dropped.
     */
    val ACCOUNT_STATE_KINDS: List<Int> =
        (
            AccountInfoAndListsFromKeyKinds +
                HOME_LIST_KINDS +
                AmethystMetadataKinds +
                listOf(
                    PinListEvent.KIND,
                    BookmarkListEvent.KIND,
                    OldBookmarkListEvent.KIND,
                    BookmarkSetEvent.KIND,
                    PublicChatListEvent.KIND,
                    EphemeralChatListEvent.KIND,
                    EmojiListEvent.KIND,
                    EmojiPackEvent.KIND,
                    ProfileBadgesEvent.KIND,
                    AcceptedBadgeSetEvent.KIND,
                    ExternalIdentitiesEvent.KIND,
                    GitRepositoryListEvent.KIND,
                    FavoriteAlgoFeedsListEvent.KIND,
                    AgentProfileEvent.KIND,
                    UserAssertionEvent.KIND,
                    DraftWrapEvent.KIND,
                )
        ).distinct()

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
        val subscriptionList = account.subscribedMuteSetsList.getSubscribedMuteSetsList() ?: account.subscribedMuteSetsSavedCopy.savedList()
        val subscriptions =
            account.subscribedMuteSetsList.flow.settled { value ->
                // No list: nothing to wait for. A list read in full: final once the state shows it.
                subscriptionList == null ||
                    account.subscribedMuteSetsListDecryptionCache.cachedIfReadInFull(subscriptionList)?.size == value.size
            }
        if (subscriptions.isNotEmpty()) {
            MuteSetSupport.fetchSets(ctx, subscriptions.map { RawEventSupport.AddressRef(it.address, setOfNotNull(it.relayHint)) }, timeoutMs)
        }
    }

    /** Whom the account follows and what it hides, once both states [settled]: one quiet window for the two. */
    suspend fun settledHome(account: Account): Pair<MergedFollowListsState.AllFollows, LiveHiddenUsers> =
        coroutineScope {
            val follows = async { account.allFollows.flow.settled() }
            val hidden = account.hiddenUsers.flow.settled()
            follows.await() to hidden
        }

    /**
     * Readies the account's relay choices for [com.vitorpamplona.amethyst.commons.model.AccountBroadcastRelaySource]:
     * the follows' relay lists the store holds go into the account's cache (the app's "everywhere"
     * set is its follows' relays plus all of its own), and the states that decrypt a private list
     * (private outbox, broadcast relays) or map on IO are awaited until they show what the cache
     * holds. Bounded by [timeoutMs]; a state still behind then routes with what it has. The
     * definitions of the installed slash commands are loaded too. Without [everywhere] only the
     * account's own lists are awaited.
     */
    suspend fun awaitRoutingLists(
        ctx: Context,
        account: Account,
        everywhere: Boolean = true,
        timeoutMs: Long = ROUTING_SETTLE_MS,
    ) {
        val follows = if (everywhere) account.kind3FollowList.flow.value.authors else emptySet()
        if (follows.isNotEmpty()) {
            val stored = relayListFilters(follows).flatMap { ctx.store.query<Event>(it) }
            // The store verified each of these when it took it.
            stored.forEach { ctx.graph.cache.justConsume(it, null, true) }
            fetchMissingRelayLists(ctx, follows - stored.mapTo(HashSet()) { it.pubKey })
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
        withTimeoutOrNull(timeoutMs) { loadInstalledSlashCommands(ctx, account) }
    }

    /**
     * The definitions of the slash commands (NIP-CD) the account installed, those the store holds,
     * into the account's cache: an invocation is routed to the relays and the author they name.
     */
    private suspend fun loadInstalledSlashCommands(
        ctx: Context,
        account: Account,
    ) {
        val commands = account.installedSlashCommands
        val installed = commands.installed()
        if (installed.isEmpty()) return
        val stored =
            installed.mapNotNull { address ->
                ctx.store
                    .query<Event>(Filter(authors = listOf(address.pubKeyHex), kinds = listOf(address.kind), tags = mapOf("d" to listOf(address.dTag)), limit = 1))
                    .firstOrNull() as? SlashCommandEvent
            }
        // Once the state holds the definitions' notes, so what is filed next is not collected.
        commands.flowNotes.first { notes -> notes.mapTo(HashSet()) { it.address }.containsAll(installed) }
        stored.forEach { ctx.graph.cache.justConsume(it, null, true) }
        commands.definitions.first { loaded -> loaded.mapTo(HashSet()) { it.address() }.containsAll(stored.map { it.address() }) }
    }

    /**
     * The follows the store knows nothing of: their kind:10002 from the index relays, as the app's
     * relay-list loading would have them; the store keeps what comes. Those no relay held either
     * are recorded ([RelayListMisses]) and not asked again for a day, so a run does not idle out
     * the fetch for the same list-less follows every time. Only a relay that answered (EOSE) can
     * say it holds no list: when none did (offline, AMY_LOCAL_ONLY, every relay timed out) no
     * miss is recorded, or every follow would be skipped for a day for nothing.
     */
    private suspend fun fetchMissingRelayLists(
        ctx: Context,
        unknown: Set<HexKey>,
    ) {
        if (unknown.isEmpty()) return
        val missing = unknown - RelayListMisses.fresh(ctx.dataDir)
        if (missing.isEmpty()) return
        val fetch = relayListFilters(missing)
        val queried = (ctx.indexRelays() + ctx.bootstrapRelays()).associateWith { fetch }
        val result = ctx.drainResult(queried, FOLLOW_LISTS_IDLE_MS)
        result.events.forEach { (relay, event) -> ctx.graph.cache.justConsume(event, relay, true) }
        val (missed, found) = relayListOutcome(queried, result)
        RelayListMisses.record(ctx.dataDir, missing = missed, found = found)
    }

    /**
     * What a relay-list fetch over [queried] learned: the authors asked of a relay that reached
     * EOSE and sent no list (the misses), and the authors whose list came (the found). An author
     * asked only of relays that never answered is neither.
     */
    internal fun relayListOutcome(
        queried: Map<NormalizedRelayUrl, List<Filter>>,
        result: FetchAllResult,
    ): Pair<Set<HexKey>, Set<HexKey>> {
        val found = result.events.mapTo(HashSet()) { it.second.pubKey }
        val answered = HashSet<HexKey>()
        queried.forEach { (relay, filters) ->
            if (result.doneReasons[relay] == DONE_REASON_EOSE) filters.forEach { answered.addAll(it.authors.orEmpty()) }
        }
        return (answered - found) to found
    }

    /** One kind:10002 filter per [AUTHORS_PER_FILTER] authors: relays cap a filter's size. */
    internal fun relayListFilters(authors: Collection<HexKey>): List<Filter> = authors.sorted().chunked(AUTHORS_PER_FILTER).map { Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = it) }

    internal const val AUTHORS_PER_FILTER = 500
    private const val POLL_MS = 50L
    private const val ROUTING_SETTLE_MS = 2_000L
    private const val FOLLOW_LISTS_IDLE_MS = 3_000L
}

/**
 * This flow's value once it stops changing for [quietMs] (at most [maxMs] in all): an account state
 * that maps on IO, samples (the merged follow lists) or decrypts a private part settles before a
 * one-shot verb reads it. Returns at once when [isFinal] says the value can no longer change (the
 * caller knows what it settles to), so a state that is already there costs no quiet window.
 */
suspend fun <T> StateFlow<T>.settled(
    quietMs: Long = 400,
    maxMs: Long = 4_000,
    isFinal: (T) -> Boolean = { false },
): T {
    val deadline = System.currentTimeMillis() + maxMs
    var last = value
    if (isFinal(last)) return last
    var stableSince = System.currentTimeMillis()
    while (System.currentTimeMillis() < deadline) {
        delay(50)
        val now = value
        if (isFinal(now)) return now
        if (now != last) {
            last = now
            stableSince = System.currentTimeMillis()
        } else if (System.currentTimeMillis() - stableSince >= quietMs) {
            break
        }
    }
    return value
}
