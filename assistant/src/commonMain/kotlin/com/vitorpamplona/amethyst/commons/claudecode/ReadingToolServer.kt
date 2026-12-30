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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.articles.dal.ArticlesFeedFilter
import com.vitorpamplona.amethyst.commons.badges.dal.BadgesFeedFilter
import com.vitorpamplona.amethyst.commons.bookmarkgroups.default.dal.BookmarkPrivateFeedFilter
import com.vitorpamplona.amethyst.commons.bookmarkgroups.default.dal.BookmarkPublicFeedFilter
import com.vitorpamplona.amethyst.commons.bookmarkgroups.old.dal.OldBookmarkPrivateFeedFilter
import com.vitorpamplona.amethyst.commons.bookmarkgroups.old.dal.OldBookmarkPublicFeedFilter
import com.vitorpamplona.amethyst.commons.calendars.dal.CalendarAppointmentsFeedFilter
import com.vitorpamplona.amethyst.commons.catallax.dal.BountiesOpenFeedFilter
import com.vitorpamplona.amethyst.commons.communities.list.dal.CommunitiesFeedFilter
import com.vitorpamplona.amethyst.commons.discover.nip23LongForm.DiscoverLongFormFeedFilter
import com.vitorpamplona.amethyst.commons.discover.nip28Chats.DiscoverChatFeedFilter
import com.vitorpamplona.amethyst.commons.discover.nip51FollowSets.DiscoverFollowSetsFeedFilter
import com.vitorpamplona.amethyst.commons.discover.nip53LiveActivities.DiscoverLiveFeedFilter
import com.vitorpamplona.amethyst.commons.discover.nip72Communities.DiscoverCommunityFeedFilter
import com.vitorpamplona.amethyst.commons.discover.nip90DVMs.DiscoverNIP89FeedFilter
import com.vitorpamplona.amethyst.commons.discover.nip99Classifieds.DiscoverMarketplaceFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.FeedFilter
import com.vitorpamplona.amethyst.commons.feeds.FilterByListParams
import com.vitorpamplona.amethyst.commons.feeds.LabelName
import com.vitorpamplona.amethyst.commons.feeds.PeopleListName
import com.vitorpamplona.amethyst.commons.feeds.TopNavLabel
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.followPacks.list.dal.FollowPacksFeedFilter
import com.vitorpamplona.amethyst.commons.geocaches.dal.GeocachesFeedFilter
import com.vitorpamplona.amethyst.commons.highlights.dal.HighlightsFeedFilter
import com.vitorpamplona.amethyst.commons.home.dal.HomeNewThreadFeedFilter
import com.vitorpamplona.amethyst.commons.livestreams.dal.LiveStreamsFeedFilter
import com.vitorpamplona.amethyst.commons.longs.dal.LongsFeedFilter
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.model.rooms.isInRoom
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.music.dal.MusicPlaylistsFeedFilter
import com.vitorpamplona.amethyst.commons.music.dal.MusicTracksFeedFilter
import com.vitorpamplona.amethyst.commons.nests.dal.NestsFeedFilter
import com.vitorpamplona.amethyst.commons.pictures.dal.PictureFeedFilter
import com.vitorpamplona.amethyst.commons.pinnednotes.dal.PinnedNotesFeedFilter
import com.vitorpamplona.amethyst.commons.podcasts.dal.PodcastEpisodesFeedFilter
import com.vitorpamplona.amethyst.commons.podcasts.dal.PodcastsFeedFilter
import com.vitorpamplona.amethyst.commons.polls.dal.PollsFeedFilter
import com.vitorpamplona.amethyst.commons.products.dal.ProductsFeedFilter
import com.vitorpamplona.amethyst.commons.profile.conversations.dal.UserProfileConversationsFeedFilter
import com.vitorpamplona.amethyst.commons.profile.newthreads.dal.UserProfileNewThreadFeedFilter
import com.vitorpamplona.amethyst.commons.profile.zaps.dal.zapSenderOf
import com.vitorpamplona.amethyst.commons.publicChats.dal.PublicChatsFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.badges.makeBadgesFilter
import com.vitorpamplona.amethyst.commons.relayClient.calendars.makeCalendarsFilter
import com.vitorpamplona.amethyst.commons.relayClient.catallax.makeBountiesFilter
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip23LongForm.makeLongFormFilter
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip28Chats.makePublicChatsFilter
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip51FollowSets.makeFollowSetsFilter
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip53LiveActivities.makeLiveActivitiesFilter
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip72Communities.makeCommunitiesFilter
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip90DVMs.makeContentDVMsFilter
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip99Classifieds.makeClassifiedsFilter
import com.vitorpamplona.amethyst.commons.relayClient.geocaches.makeGeocachesFilter
import com.vitorpamplona.amethyst.commons.relayClient.highlights.makeHighlightsFilter
import com.vitorpamplona.amethyst.commons.relayClient.home.nip65Follows.homeFeedFilters
import com.vitorpamplona.amethyst.commons.relayClient.longs.makeLongsFilter
import com.vitorpamplona.amethyst.commons.relayClient.music.makeMusicPlaylistsFilter
import com.vitorpamplona.amethyst.commons.relayClient.music.makeMusicTracksFilter
import com.vitorpamplona.amethyst.commons.relayClient.nests.makeNestsFilter
import com.vitorpamplona.amethyst.commons.relayClient.pictures.makePicturesFilter
import com.vitorpamplona.amethyst.commons.relayClient.podcasts.makePodcastEpisodesFilter
import com.vitorpamplona.amethyst.commons.relayClient.podcasts.makePodcastsFilter
import com.vitorpamplona.amethyst.commons.relayClient.polls.makePollsFilter
import com.vitorpamplona.amethyst.commons.relayClient.profile.UserProfileZapReceiverKinds
import com.vitorpamplona.amethyst.commons.relayClient.profile.filterUserProfileZapsReceived
import com.vitorpamplona.amethyst.commons.relayClient.shorts.makeShortsFilter
import com.vitorpamplona.amethyst.commons.relayClient.softwareapps.makeSoftwareAppsFilter
import com.vitorpamplona.amethyst.commons.relayClient.topNavFeeds.TopNavFeedFilterMaker
import com.vitorpamplona.amethyst.commons.relayClient.video.makePictureAndVideoFilter
import com.vitorpamplona.amethyst.commons.relayClient.workouts.makeWorkoutsFilter
import com.vitorpamplona.amethyst.commons.settings.dal.HiddenAccountsFeedFilter
import com.vitorpamplona.amethyst.commons.settings.dal.HiddenWordsFeedFilter
import com.vitorpamplona.amethyst.commons.settings.dal.MutedThreadsFeedFilter
import com.vitorpamplona.amethyst.commons.settings.dal.SpammerAccountsFeedFilter
import com.vitorpamplona.amethyst.commons.shorts.dal.ShortsFeedFilter
import com.vitorpamplona.amethyst.commons.softwareapps.dal.SoftwareAppsFeedFilter
import com.vitorpamplona.amethyst.commons.video.dal.VideoFeedFilter
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.amethyst.commons.workouts.dal.WorkoutFeedFilter
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.interestSet.InterestSetEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.StatusTag
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.time.Instant

/**
 * Reads the parts of Amethyst that [AccountToolServer] doesn't: bookmarks, pins, lists, follows,
 * mutes, zaps, the user's own notes and mentions, trust scores, and every other feed the app has
 * (the top-bar selections and the screens' own feeds). Each read runs the feed filter the app's
 * screen runs and asks the relays what that screen would ask, once. Nothing here acts as the user,
 * so every read of public content runs without asking, and so do the user's own bookmarks and mutes,
 * private ones included. What else only the user can see (private list members, gift-wrapped mentions, private zaps) stays out of those reads,
 * which only count it; [READ_PRIVATE] sends it to the AI, and asks every time.
 */
class ReadingToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer,
    ApprovalCards {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    /** For the approval card of [READ_PRIVATE]: which private things would go to the AI. */
    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        if (tool != READ_PRIVATE) return null
        val what =
            when (privateWhatOf(arguments.string("what"))) {
                PrivateWhat.LISTS -> arguments.string("list")?.let { phrase(CardKey.PRIVATE_LIST, verbatim(it)) } ?: phrase(CardKey.PRIVATE_LISTS)
                PrivateWhat.MENTIONS -> phrase(CardKey.PRIVATE_MENTIONS)
                PrivateWhat.ZAPS_RECEIVED -> phrase(CardKey.PRIVATE_ZAPS_RECEIVED)
                PrivateWhat.ZAPS_SENT -> phrase(CardKey.PRIVATE_ZAPS_SENT)
                null -> return cardOf(phrase(CardKey.PRIVATE_NOTHING))
            }
        return cardOf(phrase(CardKey.SEND_PRIVATE_TO_AI, what))
    }

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult =
        when (tool) {
            LIST_FEEDS -> {
                HostToolResult(listFeeds())
            }

            READ_FEED -> {
                readFeed(arguments)
            }

            READ_BOOKMARKS -> {
                readBookmarks(arguments)
            }

            READ_PINNED -> {
                readNotes("Pinned notes", PinnedNotesFeedFilter(account).feed(), limitOf(arguments), load = true)
            }

            READ_LISTS -> {
                readLists(arguments, private = false)
            }

            READ_FOLLOWS -> {
                HostToolResult(readFollows(arguments))
            }

            READ_FOLLOWERS -> {
                readFollowers(arguments)
            }

            READ_ARTICLES -> {
                readScreenFeed(screenFeed("articles"), arguments)
            }

            READ_LIVE -> {
                if (arguments.bool("everyone") == true) {
                    readEveryLiveStream(arguments)
                } else {
                    readScreenFeed(screenFeed("live"), arguments) { (it.event as? LiveActivitiesEvent)?.status() == StatusTag.STATUS.LIVE }
                }
            }

            READ_COMMUNITIES -> {
                HostToolResult(readCommunities())
            }

            READ_CALENDAR -> {
                readScreenFeed(screenFeed("calendar"), arguments)
            }

            READ_ZAPS_RECEIVED -> {
                readZaps(arguments, received = true, private = false)
            }

            READ_ZAPS_SENT -> {
                readZaps(arguments, received = false, private = false)
            }

            READ_MUTES -> {
                HostToolResult(readMutes(arguments))
            }

            READ_MY_NOTES -> {
                readMyNotes(arguments)
            }

            READ_MENTIONS -> {
                readMentions(arguments, private = false)
            }

            READ_PRIVATE -> {
                when (privateWhatOf(arguments.string("what"))) {
                    PrivateWhat.LISTS -> readLists(arguments, private = true)
                    PrivateWhat.MENTIONS -> readMentions(arguments, private = true)
                    PrivateWhat.ZAPS_RECEIVED -> readZaps(arguments, received = true, private = true)
                    PrivateWhat.ZAPS_SENT -> readZaps(arguments, received = false, private = true)
                    null -> HostToolResult("`what` is one of ${PrivateWhat.entries.joinToString { it.word }}.", isError = true)
                }
            }

            READ_TRUST -> {
                readTrust(arguments)
            }

            else -> {
                HostToolResult("No tool named $tool", isError = true)
            }
        }

    // ---- feeds ----

    /** The Home top bar's choices (follows, global, lists, hashtags, relays, communities, algo and custom feeds). */
    private fun topBarFeeds(): List<Pair<TopFilter, String>> =
        accountViewModel.feedStates.feedListOptions.homeRoutes.value
            .filter { it.route == null && it.code != TopFilter.TeleportPicker && it.code != TopFilter.Selected }
            .map { it.code to ((it.name as? LabelName)?.let { label -> labelOf(label.label) } ?: it.name.name().trim()) }

    private fun listFeeds(): String =
        buildString {
            appendLine("Feeds by top-bar selection (the user's Home choices). Pass the id to read_feed:")
            topBarFeeds().forEach { (filter, label) -> appendLine("${feedIdOf(filter)} — $label") }
            appendLine()
            appendLine("Screens, each showing the selection picked on that screen:")
            SCREEN_FEEDS.forEach { appendLine("${it.id} — ${it.title} (showing: ${selectionLabel(it.selection(account))})") }
            appendLine()
            append(
                "Also any #hashtag, geohash:<code>, a relay URL (wss://…), or the naddr of a community, follow set, follow pack or algo feed. " +
                    "The Home feed itself is read_home_feed; notifications are read_notifications.",
            )
        }

    private fun selectionLabel(filter: TopFilter): String = topBarFeeds().firstOrNull { it.first.code == filter.code }?.second ?: feedIdOf(filter)

    private suspend fun readFeed(arguments: JsonObject): HostToolResult {
        val text = arguments.string("feed")?.trim()?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give the feed's id, from list_feeds.", isError = true)
        SCREEN_FEEDS.firstOrNull { it.id.equals(text, ignoreCase = true) }?.let { return readScreenFeed(it, arguments) }
        val known = topBarFeeds()
        val filter =
            known.firstOrNull { feedIdOf(it.first).equals(text, ignoreCase = true) || it.second.equals(text, ignoreCase = true) }?.first
                ?: topFilterOf(text, account.muteList.getMuteListAddress())
                ?: return HostToolResult("No feed named “$text”. list_feeds names them.", isError = true)
        val label = known.firstOrNull { it.first.code == filter.code }?.second ?: feedIdOf(filter)
        return readTopBarFeed(filter, label, arguments)
    }

    /**
     * A top-bar selection read the way Home reads it: the selection's authors, hashtags or relays,
     * the REQs Home sends for them, and Home's new-thread kinds, the mutes applied.
     */
    private suspend fun readTopBarFeed(
        filter: TopFilter,
        label: String,
        arguments: JsonObject,
    ): HostToolResult {
        val limit = limitOf(arguments)
        val hours = arguments.long("hours")?.takeIf { it > 0 } ?: DEFAULT_HOURS
        val since = TimeUtils.now() - hours * HOUR
        loadDefinition(filter)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val notes =
            try {
                val state = account.topNavFilterState(MutableStateFlow(filter), scope)
                val selection = withTimeoutOrNull(SELECTION_WAIT_MS) { state.loadFlowsFor(filter).flow().first() } ?: state.flow.value
                val perRelay = withTimeoutOrNull(SELECTION_WAIT_MS) { selection.toPerRelayFlow(account.cache).first() } ?: selection.startValue(account.cache)
                load(homeFeedFilters(perRelay, null, since, since))
                val params = FilterByListParams.create(selection, account.hiddenUsers.flow.value)
                withContext(Dispatchers.Default) {
                    val accept = { note: Note ->
                        val event = note.event
                        event != null &&
                            event.createdAt >= since &&
                            HomeNewThreadFeedFilter.isThreadKind(event) &&
                            params.match(event, note.relays) &&
                            note.isNewThread()
                    }
                    val found =
                        LocalCache.notes.filterIntoSet { _, note -> (note.event?.kind ?: Int.MAX_VALUE) < 10000 && accept(note) } +
                            LocalCache.addressables.filterIntoSet(kinds = HomeNewThreadFeedFilter.ADDRESSABLE_KINDS) { _, note -> accept(note) }
                    found.sortedByDefaultFeedOrder().take(limit)
                }
            } finally {
                scope.cancel()
            }
        if (notes.isEmpty()) return HostToolResult("Nothing in $label over the last $hours hours, on the relays or in what the app holds.")
        account.loadNamesOf(notes)
        return HostToolResult("$label, newest first, last $hours hours:\n\n" + notes.joinToString("\n\n") { line(it) })
    }

    /** A community, list, pack or algo feed named by naddr that the app hasn't loaded yet. */
    private suspend fun loadDefinition(filter: TopFilter) {
        val address =
            when (filter) {
                is TopFilter.AddressableTopFilter -> filter.address
                is TopFilter.FavoriteAlgoFeed -> filter.address
                else -> return
            }
        if (account.cache.getAddressableNoteIfExists(address)?.event != null) return
        fetch(account.lookupRelays(), Filter(kinds = listOf(address.kind), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag)), limit = 1))
    }

    /** One of the app's screens: its feed filter over the selection picked there, after asking the relays as that screen does. */
    private suspend fun readScreenFeed(
        feed: ScreenFeed,
        arguments: JsonObject,
        keep: (Note) -> Boolean = { true },
    ): HostToolResult {
        val limit = limitOf(arguments)
        val hours = arguments.long("hours")?.takeIf { it > 0 }
        val since = hours?.let { TimeUtils.now() - it * HOUR }
        load(feed.maker(feed.perRelay(account).value, null, since))
        val notes =
            withContext(Dispatchers.Default) {
                feed
                    .filter(account)
                    .feed()
                    .filter { note -> (since == null || (note.event?.createdAt ?: 0) >= since) && keep(note) }
                    .take(limit)
            }
        val header = "${feed.title} (showing: ${selectionLabel(feed.selection(account))})"
        if (notes.isEmpty()) return HostToolResult("$header: nothing found" + (hours?.let { " in the last $it hours" } ?: "") + ".")
        account.loadNamesOf(notes)
        return HostToolResult("$header:\n\n" + notes.joinToString("\n\n") { line(it) })
    }

    /** Every stream live now on the relays the app reads, whatever the Live screen's selection. */
    private suspend fun readEveryLiveStream(arguments: JsonObject): HostToolResult {
        val limit = limitOf(arguments)
        // NIP-53 streams can be old events still marked live: ask for more and keep the live ones.
        val since = arguments.long("hours")?.takeIf { it > 0 }?.let { TimeUtils.now() - it * HOUR }
        val filter = Filter(kinds = listOf(LiveActivitiesEvent.KIND), since = since, limit = limit * 4)
        account.fetchIntoCache(account.lookupRelays(), filter)
        val notes =
            withContext(Dispatchers.Default) {
                account.cache
                    .findNotesMatching(listOf(filter), account.hiddenUsers.flow.value)
                    .filter { (it.event as? LiveActivitiesEvent)?.isLive() == true }
                    .sortedByDescending { it.event?.createdAt ?: 0 }
                    .take(limit)
            }
        if (notes.isEmpty()) return HostToolResult("No stream is live now on the relays the app reads.")
        account.loadNamesOf(notes)
        return HostToolResult("Live now, from everyone:\n\n" + notes.joinToString("\n\n") { line(it) })
    }

    // ---- bookmarks, pins, lists ----

    /**
     * The user's bookmarks, public and private, and their bookmark groups; [arguments]' `group`
     * reads one group. Private bookmarks are the user's own, so they come with the public ones.
     */
    private suspend fun readBookmarks(arguments: JsonObject): HostToolResult {
        val limit = limitOf(arguments)
        val groups = account.bookmarkSets.listFeedFlow.value
        arguments.string("group")?.trim()?.takeIf { it.isNotEmpty() }?.let { wanted ->
            val group =
                groups.firstOrNull { it.title.equals(wanted, ignoreCase = true) || it.identifier == wanted }
                    ?: return HostToolResult("No bookmark group “$wanted”. Groups: ${groups.joinToString { it.title }.ifEmpty { "none" }}.", isError = true)
            val public = group.publicPostBookmarks.map { account.cache.getOrCreateNote(it.eventId) } + group.publicArticleBookmarks.map { account.cache.getOrCreateAddressableNote(it.address) }
            val private = group.privatePostBookmarks.map { account.cache.getOrCreateNote(it.eventId) } + group.privateArticleBookmarks.map { account.cache.getOrCreateAddressableNote(it.address) }
            loadMissing(public + private)
            return HostToolResult(
                "Bookmark group “${group.title}”:\n\n" + section("Public bookmarks", public, limit) + "\n\n" +
                    section("Private bookmarks (only the user sees these)", private, limit),
            )
        }
        val public = (BookmarkPublicFeedFilter(account).feed() + OldBookmarkPublicFeedFilter(account).feed()).distinct()
        val private = (BookmarkPrivateFeedFilter(account).feed() + OldBookmarkPrivateFeedFilter(account).feed()).distinct()
        loadMissing(public + private)
        return HostToolResult(
            buildString {
                append(section("Public bookmarks", public, limit))
                append("\n\n")
                append(section("Private bookmarks (only the user sees these)", private, limit))
                if (groups.isNotEmpty()) {
                    append("\n\nBookmark groups (read_bookmarks with group to read one): ")
                    append(groups.joinToString { "${it.title} (${it.publicBookmarks.size + it.privateBookmarks.size})" })
                }
            },
        )
    }

    /** Says how many private things a public read left out, and how to read them, or nothing when none were. */
    private fun privateHint(
        count: Int,
        noun: String,
        what: PrivateWhat,
    ): String = if (count <= 0) "" else "\n\n${plural(count, noun)} not shown: they are private. $READ_PRIVATE with what=${what.word} reads them, after the user approves sending them to you."

    private fun section(
        title: String,
        notes: List<Note>,
        limit: Int,
    ): String {
        val shown = notes.filter(::visible).take(limit)
        if (shown.isEmpty()) return "$title: none."
        return "$title (${notes.size}" + (if (notes.size > shown.size) ", showing ${shown.size}" else "") + "):\n\n" + shown.joinToString("\n\n") { line(it) }
    }

    private suspend fun readNotes(
        title: String,
        notes: List<Note>,
        limit: Int,
        load: Boolean,
    ): HostToolResult {
        if (load) loadMissing(notes)
        return HostToolResult(section(title, notes, limit))
    }

    /**
     * The user's lists, their public members and hashtags, with counts of the private ones; or
     * ([private]) only the private members and hashtags, which read_private sends after approval.
     */
    private fun readLists(
        arguments: JsonObject,
        private: Boolean,
    ): HostToolResult {
        val members = memberLimitOf(arguments)
        val me = account.signer.pubKey
        val followSets = account.followSets.uiListFlow.value
        val packs = account.starterPacks.uiListFlow.value
        val favorites = account.favoriteFollowSetsList.flowNotes.value
        val interestSets = account.interestSets.listFeedFlow.value
        val ownedMuteSets = account.ownedMuteSets.flow.value
        val subscribedMuteSets = account.subscribedMuteSets.flow.value

        val wanted = arguments.string("list")?.trim()?.takeIf { it.isNotEmpty() }
        if (wanted != null) {
            val dTag = (Nip19Parser.uriToRoute(wanted.removePrefix("nostr:"))?.entity as? NAddress)?.dTag ?: wanted

            fun matches(
                title: String?,
                identifier: String,
            ) = identifier == dTag || title.equals(wanted, ignoreCase = true)
            followSets.firstOrNull { matches(it.title, it.identifierTag) }?.let { return HostToolResult(people("Follow set", it, NAddress.create(FollowSetEvent.KIND, me, it.identifierTag, emptyList()), members, private)) }
            packs.firstOrNull { matches(it.title, it.identifierTag) }?.let { return HostToolResult(people("Follow pack", it, NAddress.create(StarterPackEvent.KIND, me, it.identifierTag, emptyList()), members, private)) }
            favorites.firstOrNull { matches(PeopleListName(it).name(), it.dTag()) }?.let { note ->
                if (private) return HostToolResult("“${PeopleListName(note).name()}” is someone else's list: it has nothing private of the user's.")
                val keys = (note.event as? FollowSetEvent)?.publicUsersIdSet() ?: (note.event as? StarterPackEvent)?.followIdSet() ?: emptySet()
                return HostToolResult("Favorite list “${PeopleListName(note).name()}” by ${note.author?.toBestDisplayName() ?: "someone"} (${note.toNAddr()}), ${keys.size} people:\n" + peopleLines(keys, members))
            }
            interestSets.firstOrNull { matches(it.title, it.identifier) }?.let {
                val naddr = NAddress.create(InterestSetEvent.KIND, me, it.identifier, emptyList())
                if (private) return HostToolResult("Interest set “${it.title}” ($naddr), private hashtags: " + it.privateHashtags.joinToString(" ") { tag -> "#$tag" }.ifEmpty { "none" })
                return HostToolResult(
                    "Interest set “${it.title}” ($naddr): " + it.publicHashtags.joinToString(" ") { tag -> "#$tag" }.ifEmpty { "no public hashtags" } +
                        privateHint(it.privateHashtags.size, "private hashtag", PrivateWhat.LISTS),
                )
            }
            if (private) {
                if (ownedMuteSets.any { matches(it.title, it.identifier) } || subscribedMuteSets.any { matches(it.title, it.address.dTag) }) {
                    return HostToolResult("Mute sets have no private part: read_lists reads it.")
                }
            }
            ownedMuteSets.firstOrNull { matches(it.title, it.identifier) }?.let { return HostToolResult("Mute set “${it.title ?: it.identifier}”, ${plural(it.distinctWords.size, "word")}: " + it.distinctWords.take(members).joinToString(", ")) }
            subscribedMuteSets.firstOrNull { matches(it.title, it.address.dTag) }?.let {
                return HostToolResult("Subscribed mute set “${it.title ?: it.address.dTag}” by ${account.cache.getOrCreateUser(it.curator).toBestDisplayName()}, ${plural(it.words.size, "word")}: " + it.words.take(members).joinToString(", "))
            }
            return HostToolResult("No list “$wanted”. read_lists without a name shows them all.", isError = true)
        }

        if (private) {
            return HostToolResult(
                buildString {
                    appendLine("Private members of the user's follow sets (only the user sees them):")
                    followSets.filter { it.privateMembers.isNotEmpty() }.ifEmpty { null }?.forEach {
                        appendLine("- ${it.title} (${it.privateMembers.size}):")
                        appendLine(peopleLines(it.privateMembers.map { user -> user.pubkeyHex }, members))
                    } ?: appendLine("none")
                    appendLine("Private hashtags of the user's interest sets:")
                    interestSets.filter { it.privateHashtags.isNotEmpty() }.ifEmpty { null }?.forEach {
                        appendLine("- ${it.title}: " + it.privateHashtags.take(members).joinToString(" ") { tag -> "#$tag" })
                    } ?: appendLine("none")
                }.trimEnd(),
            )
        }
        return HostToolResult(
            buildString {
                appendLine("Follow sets (${followSets.size}):")
                followSets.forEach { appendLine("- ${it.title} · ${it.publicMembers.size} public, ${it.privateMembers.size} private members · ${NAddress.create(FollowSetEvent.KIND, me, it.identifierTag, emptyList())}") }
                appendLine("Follow packs (${packs.size}):")
                packs.forEach { appendLine("- ${it.title} · ${plural(it.publicMembers.size, "member")} · ${NAddress.create(StarterPackEvent.KIND, me, it.identifierTag, emptyList())}") }
                appendLine("Others' lists the user favorited (${favorites.size}):")
                favorites.forEach { appendLine("- ${PeopleListName(it).name()} by ${it.author?.toBestDisplayName() ?: "someone"} · ${it.toNAddr()}") }
                appendLine("Interest sets (${interestSets.size}):")
                interestSets.forEach {
                    appendLine(
                        "- ${it.title}: " + it.publicHashtags.take(members).joinToString(" ") { tag -> "#$tag" } +
                            (if (it.privateHashtags.isNotEmpty()) " (+${plural(it.privateHashtags.size, "private hashtag")})" else ""),
                    )
                }
                appendLine(
                    "Followed hashtags: " +
                        account.interestList.flow.value
                            .joinToString(" ") { "#$it" }
                            .ifEmpty { "none" },
                )
                appendLine(
                    "Followed places (geohashes): " +
                        account.geohashList.flow.value
                            .joinToString(", ")
                            .ifEmpty { "none" },
                )
                appendLine("Followed communities: " + account.communityList.flowNotes.value.size + " (read_communities)")
                appendLine(
                    "Favorite relays: " +
                        account.favoriteRelayList.flow.value
                            .joinToString(", ") { it.url }
                            .ifEmpty { "none" },
                )
                appendLine("Mute sets: ${ownedMuteSets.size} own, ${subscribedMuteSets.size} subscribed")
                ownedMuteSets.forEach { appendLine("- ${it.title ?: it.identifier} · ${plural(it.distinctWords.size, "word")}") }
                subscribedMuteSets.forEach { appendLine("- ${it.title ?: it.address.dTag} (subscribed) · ${plural(it.words.size, "word")}") }
                append("read_lists with a list's name or naddr shows its public members; $READ_PRIVATE with what=${PrivateWhat.LISTS.word} shows the private ones, after the user approves.")
            },
        )
    }

    private fun people(
        kind: String,
        list: PeopleList,
        naddr: String,
        members: Int,
        private: Boolean,
    ): String =
        buildString {
            appendLine("$kind “${list.title}” ($naddr)" + (list.description?.let { ": " + oneLine(it).take(SNIPPET) } ?: ""))
            if (private) {
                appendLine("Private members, only the user sees them (${list.privateMembers.size}):")
                append(peopleLines(list.privateMembers.map { it.pubkeyHex }, members))
            } else {
                appendLine("Public members (${list.publicMembers.size}):")
                append(peopleLines(list.publicMembers.map { it.pubkeyHex }, members))
                append(privateHint(list.privateMembers.size, "private member", PrivateWhat.LISTS))
            }
        }.trimEnd()

    private fun peopleLines(
        keys: Collection<String>,
        limit: Int,
    ): String {
        val users = keys.map { account.cache.getOrCreateUser(it) }.sortedBy { it.toBestDisplayName().lowercase() }
        val shown = users.take(limit).joinToString("\n") { person(it) }
        return if (users.size > limit) "$shown\n… and ${users.size - limit} more" else shown.ifEmpty { "(none)" }
    }

    private fun person(user: User): String {
        val marks =
            listOfNotNull(
                "you follow them".takeIf { account.isFollowing(user.pubkeyHex) },
                "muted".takeIf { account.isHidden(user.pubkeyHex) },
            )
        return "${user.toBestDisplayName()} ${user.pubkeyNpub()}" + (if (marks.isEmpty()) "" else " (${marks.joinToString()})")
    }

    private fun readFollows(arguments: JsonObject): String {
        val query =
            arguments
                .string("query")
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.isNotEmpty() }
        val follows = account.kind3FollowList.flow.value.authors
        val matching =
            follows.filter { key ->
                query == null ||
                    account.cache
                        .getOrCreateUser(key)
                        .toBestDisplayName()
                        .lowercase()
                        .contains(query)
            }
        return "The user follows ${follows.size} people" + (query?.let { "; ${matching.size} match “$it”" } ?: "") + ":\n" + peopleLines(matching, memberLimitOf(arguments))
    }

    private suspend fun readFollowers(arguments: JsonObject): HostToolResult {
        val pubkey = userOf(arguments) ?: account.signer.pubKey
        val user = account.cache.getOrCreateUser(pubkey)
        val filter = Filter(kinds = listOf(ContactListEvent.KIND), tags = mapOf("p" to listOf(pubkey)))
        fetch(account.lookupRelays() + user.inboxRelays().orEmpty().take(MAX_USER_RELAYS), filter.copy(limit = FOLLOWERS_FETCH))
        val owners =
            withContext(Dispatchers.Default) {
                account.cache
                    .filter(filter)
                    .mapNotNull { it.event?.pubKey }
                    .filterNot { account.isHidden(it) }
                    .distinct()
            }
        val counted = withTimeoutOrNull(SELECTION_WAIT_MS) { user.cards().followerCountStrFlow(account.trustProviderList, account.trustNetwork, pubkey).first() }?.takeIf { it != "--" }
        val sample = owners.sortedByDescending { account.isFollowing(it) }.take(memberLimitOf(arguments))
        return HostToolResult(
            buildString {
                append("${user.toBestDisplayName()}: ")
                append(counted?.let { "$it followers by the user's trust provider. " } ?: "")
                appendLine("${owners.size} follow lists found on the relays that list them (a sample, not a full count). People the user follows first:")
                append(peopleLines(sample, sample.size))
            },
        )
    }

    private fun readCommunities(): String {
        val communities = account.communityList.flowNotes.value
        if (communities.isEmpty()) return "The user follows no communities. read_feed discover_communities shows some."
        return "The user follows ${plural(communities.size, "community", "communities")} (read_feed with the naddr reads one):\n" +
            communities.joinToString("\n") { note ->
                val definition = note.event as? CommunityDefinitionEvent
                "${definition?.name()?.ifBlank { null } ?: note.dTag()} · ${note.toNAddr()}" + (definition?.description()?.let { " — " + oneLine(it).take(SNIPPET) } ?: "")
            }
    }

    private fun readMutes(arguments: JsonObject): String {
        val limit = memberLimitOf(arguments)
        val hidden = account.hiddenUsers.flow.value
        val people = HiddenAccountsFeedFilter(account).feed()
        val spammers = SpammerAccountsFeedFilter(account).feed()
        val words = HiddenWordsFeedFilter(account).feed()
        val threads = MutedThreadsFeedFilter(account).feed()
        return buildString {
            appendLine("Muted people (${people.size}):")
            appendLine(peopleLines(people.map { it.pubkeyHex }, limit))
            appendLine("Muted words (${words.size}): " + words.take(limit).joinToString(", ").ifEmpty { "none" })
            appendLine(
                "Muted hashtags (${hidden.hiddenHashtags.size}): " +
                    hidden.hiddenHashtags
                        .take(limit)
                        .joinToString(" ") { "#$it" }
                        .ifEmpty { "none" },
            )
            appendLine("Words from subscribed mute sets: ${hidden.listWords.size}")
            appendLine("Muted threads (${threads.size}):")
            appendLine(threads.take(limit).joinToString("\n") { line(it) }.ifEmpty { "(none)" })
            append("Hidden as spammers this session (${spammers.size}): " + spammers.take(limit).joinToString(", ") { it.toBestDisplayName() }.ifEmpty { "none" })
        }
    }

    // ---- the user's notes, mentions, zaps, trust ----

    private suspend fun readMyNotes(arguments: JsonObject): HostToolResult {
        val limit = limitOf(arguments)
        val hours = arguments.long("hours")?.takeIf { it > 0 } ?: MY_NOTES_HOURS
        val since = TimeUtils.now() - hours * HOUR
        val me = account.userProfile()
        val replies = arguments["replies"]?.let { (it as? JsonPrimitive)?.content == "true" } ?: false
        fetch(account.nip65RelayList.outboxFlow.value + account.homeRelays.flow.value, Filter(authors = listOf(me.pubkeyHex), kinds = NOTE_KINDS, since = since, limit = FETCH_LIMIT))
        val notes =
            withContext(Dispatchers.Default) {
                val filter = if (replies) UserProfileConversationsFeedFilter(me, account) else UserProfileNewThreadFeedFilter(me, account)
                filter.feed().filter { (it.event?.createdAt ?: 0) >= since }.take(limit)
            }
        val what = if (replies) "replies" else "posts"
        if (notes.isEmpty()) return HostToolResult("No $what by the user in the last $hours hours.")
        account.loadNamesOf(notes)
        return HostToolResult("The user's $what, newest first, last $hours hours:\n\n" + notes.joinToString("\n\n") { line(it) })
    }

    /**
     * Notes that mention or reply to the user: the public ones, with a count of the private ones
     * (gift-wrapped notes, encrypted groups' messages), or ([private]) only those.
     */
    private suspend fun readMentions(
        arguments: JsonObject,
        private: Boolean,
    ): HostToolResult {
        val limit = limitOf(arguments)
        val hours = arguments.long("hours")?.takeIf { it > 0 } ?: DEFAULT_HOURS
        val since = TimeUtils.now() - hours * HOUR
        val me = account.signer.pubKey
        val filter = Filter(kinds = NOTE_KINDS, tags = mapOf("p" to listOf(me)), since = since)
        fetch(account.notificationRelays.flow.value + account.homeRelays.flow.value, filter.copy(limit = FETCH_LIMIT))
        val (privateNotes, publicNotes) =
            withContext(Dispatchers.Default) {
                account.cache
                    .filter(filter)
                    .filter { it.event?.pubKey != me && visible(it) }
                    .sortedByDefaultFeedOrder()
                    .partition { it.isPrivateRumor() || it.isInRoom() }
            }
        val notes = (if (private) privateNotes else publicNotes).take(limit)
        val kind = if (private) "Private notes" else "Notes"
        val hint = if (private) "" else privateHint(privateNotes.size, "private note", PrivateWhat.MENTIONS)
        if (notes.isEmpty()) return HostToolResult("No ${kind.lowercase()} mentioned or replied to the user in the last $hours hours.$hint")
        account.loadNamesOf(notes)
        return HostToolResult("$kind that mention or reply to the user, newest first, last $hours hours:\n\n" + notes.joinToString("\n\n") { line(it) } + hint)
    }

    private class Zap(
        val counterpart: String,
        val sats: Long,
        val createdAt: Long,
        val about: Note?,
        val comment: String?,
        /** A private zap: its sender and comment are encrypted to the user. */
        val isPrivate: Boolean,
    )

    /**
     * The user's zaps, received or sent: the public ones with a count of the private ones, or
     * ([private]) only the private ones, opened as the profile's zap tab opens them.
     */
    private suspend fun readZaps(
        arguments: JsonObject,
        received: Boolean,
        private: Boolean,
    ): HostToolResult {
        val limit = limitOf(arguments)
        val hours = arguments.long("hours")?.takeIf { it > 0 } ?: ZAP_HOURS
        val since = TimeUtils.now() - hours * HOUR
        val me = account.userProfile()
        val filter =
            if (received) {
                Filter(kinds = UserProfileZapReceiverKinds, tags = mapOf("p" to listOf(me.pubkeyHex)), since = since)
            } else {
                Filter(kinds = listOf(ZapReceiptEvent.KIND), tags = mapOf("P" to listOf(me.pubkeyHex)), since = since)
            }
        if (received) {
            // The profile's zap tab asks the user's inbox relays.
            load(filterUserProfileZapsReceived(account.cache, me, null).map { RelayBasedFilter(it.relay, it.filter.copy(since = since, limit = FETCH_LIMIT)) })
        } else {
            fetch(account.lookupRelays(), filter.copy(limit = FETCH_LIMIT))
        }
        val (privateZaps, publicZaps) =
            account.cache
                .filter(filter)
                .mapNotNull { note -> note.event?.let { zapOf(it, received) } }
                .filter { received || it.counterpart != me.pubkeyHex }
                .filterNot { received && account.isHidden(it.counterpart) }
                .sortedByDescending { it.createdAt }
                .partition { it.isPrivate }
        val zaps = if (private) privateZaps else publicZaps
        val noun = if (private) "private zap" else "zap"
        val direction = if (received) "received" else "sent"
        val hint = if (private) "" else privateHint(privateZaps.size, "private zap", if (received) PrivateWhat.ZAPS_RECEIVED else PrivateWhat.ZAPS_SENT)
        if (zaps.isEmpty()) return HostToolResult("No ${noun}s $direction in the last $hours hours that the relays returned.$hint")
        val total = zaps.sumOf { it.sats }
        return HostToolResult(
            "${plural(zaps.size, noun)} $direction in the last $hours hours, $total sats in all. Newest first:\n" +
                zaps.take(limit).joinToString("\n") { zap ->
                    val who = account.cache.getOrCreateUser(zap.counterpart)
                    "${zap.sats} sats ${if (received) "from" else "to"} ${who.toBestDisplayName()} ${who.pubkeyNpub()} · ${agoOf(zap.createdAt)}" +
                        (zap.about?.event?.let { " · for ${noteIdOf(zap.about)} “${oneLine(it.content).take(SNIPPET)}”" } ?: "") +
                        (zap.comment?.takeIf { it.isNotBlank() }?.let { " · “${oneLine(it).take(SNIPPET)}”" } ?: "")
                } + hint,
        )
    }

    private suspend fun zapOf(
        event: Event,
        received: Boolean,
    ): Zap? {
        // The profile's zap tab's reading of who paid: both directions are the user's own zaps, so a private one is opened.
        val paid = zapSenderOf(event, account, canDecrypt = true) ?: return null
        val sats = paid.amount.toLongValue()
        if (event !is ZapReceiptEvent) return Zap(paid.sender, sats, event.createdAt, null, paid.message, isPrivate = false)
        val counterpart = if (received) paid.sender else event.zappedAuthor().firstOrNull() ?: return null
        if (!received && paid.sender != account.signer.pubKey) return null
        val isPrivate = event.zapRequest?.isPrivateZap() == true
        return Zap(counterpart, sats, event.createdAt, event.zappedPost().firstOrNull()?.let { account.cache.getNoteIfExists(it) }, paid.message, isPrivate)
    }

    /** What the profile shows of a person's standing: the trust provider's rank and follower count, and its card. */
    private suspend fun readTrust(arguments: JsonObject): HostToolResult {
        val pubkey = userOf(arguments) ?: return HostToolResult("Give the person's npub, nprofile or hex key. search_people finds it from a name.", isError = true)
        val user = account.cache.getOrCreateUser(pubkey)
        val provider = account.trustProviderList.liveUserRankProvider.value
        if (provider != null) {
            fetch(setOf(provider.relayUrl), Filter(kinds = listOf(UserAssertionEvent.KIND), authors = listOf(provider.pubkey), tags = mapOf("d" to listOf(pubkey)), limit = 1))
        }
        val rank = withTimeoutOrNull(SELECTION_WAIT_MS) { user.cards().rankFlow(account.trustProviderList, account.trustNetwork, pubkey).first() }
        val followers = withTimeoutOrNull(SELECTION_WAIT_MS) { user.cards().followerCountStrFlow(account.trustProviderList, account.trustNetwork, pubkey).first() }?.takeIf { it != "--" }
        val card = provider?.let { account.cache.getAddressableNoteIfExists(Address(UserAssertionEvent.KIND, it.pubkey, pubkey))?.event as? UserAssertionEvent }
        return HostToolResult(
            buildString {
                appendLine(person(user))
                if (provider == null) {
                    appendLine("The user has no trust provider (NIP-85) set, so the app shows no rank. They can pick one in Settings.")
                } else {
                    appendLine("Trust provider: ${account.cache.getOrCreateUser(provider.pubkey).toBestDisplayName()} on ${provider.relayUrl.url}")
                    appendLine("Rank: " + (rank?.let { "$it/100" } ?: "none yet"))
                }
                followers?.let { appendLine("Followers: $it") }
                card?.let {
                    it.hops()?.let { hops -> appendLine("Hops from the provider's view of the user: $hops") }
                    it.postCount()?.let { count -> appendLine("Posts: $count") }
                    it.zapAmountReceived()?.let { sats -> appendLine("Zaps received: $sats sats") }
                    it.zapAmountSent()?.let { sats -> appendLine("Zaps sent: $sats sats") }
                    it.reportsCountReceived()?.let { reports -> appendLine("Reports against them: $reports") }
                    it.firstCreatedAt()?.let { first -> appendLine("First seen: ${Instant.fromEpochSeconds(first)}") }
                    it.topics().takeIf { topics -> topics.isNotEmpty() }?.let { topics -> appendLine("Topics: " + topics.joinToString(", ")) }
                }
            }.trimEnd(),
        )
    }

    // ---- relays and rendering ----

    /** Asks the relays [filters] names, once, capped, and hands what comes back to the cache with the relay it came from. */
    private suspend fun load(filters: List<RelayBasedFilter>) {
        if (filters.isEmpty()) return
        val byRelay =
            filters
                .groupBy({ it.relay }, { it.filter.copy(limit = minOf(it.filter.limit ?: FETCH_LIMIT, FETCH_LIMIT)) })
                .entries
                .take(MAX_FEED_RELAYS)
                .associate { it.key to it.value }
        account.loadIntoCache(byRelay)
    }

    private suspend fun fetch(
        relays: Set<NormalizedRelayUrl>,
        filter: Filter,
    ) = load(relays.map { RelayBasedFilter(it, filter) })

    /** The events of bookmarked or pinned notes the app hasn't loaded, as the screen would load them. */
    private suspend fun loadMissing(notes: List<Note>) {
        val missing = notes.filter { it.event == null }.take(MAX_MISSING)
        if (missing.isEmpty()) return
        val ids = missing.filterNot { it is AddressableNote }.map { it.idHex }
        val addresses = missing.filterIsInstance<AddressableNote>().map { it.address }
        val filters =
            listOfNotNull(ids.takeIf { it.isNotEmpty() }?.let { Filter(ids = it) }) +
                addresses.map { Filter(kinds = listOf(it.kind), authors = listOf(it.pubKeyHex), tags = mapOf("d" to listOf(it.dTag)), limit = 1) }
        load(account.lookupRelays().flatMap { relay -> filters.map { RelayBasedFilter(relay, it) } })
    }

    private fun visible(note: Note): Boolean = note.author?.let { account.isHidden(it) } != true

    /** One note for the model: id, author, age, kind, when it starts, its live status, title if any, and its text, shortened. */
    private fun line(note: Note): String {
        val event = note.event ?: return noteLine(note, NOTE_CHARS)
        val starts =
            event.tags
                .firstOrNull { it.size > 1 && it[0] == "start" }
                ?.get(1)
                ?.let { start -> start.toLongOrNull()?.let { Instant.fromEpochSeconds(it).toString() } ?: start }
        val details =
            (starts?.let { " · starts $it" } ?: "") +
                (event as? LiveActivitiesEvent)?.let { live -> " · " + (live.status()?.code ?: "unknown status") + (live.currentParticipants()?.let { " · $it watching" } ?: "") }.orEmpty()
        return noteLine(note, NOTE_CHARS, details, titleOf(event))
    }

    private fun limitOf(arguments: JsonObject): Int = limitOf(arguments, DEFAULT_LIMIT, MAX_LIMIT)

    private fun memberLimitOf(arguments: JsonObject): Int = limitOf(arguments, DEFAULT_MEMBERS, MAX_MEMBERS)

    private fun userOf(arguments: JsonObject): String? = pubkeyOf(arguments.string("user"))

    private fun screenFeed(id: String) = SCREEN_FEEDS.first { it.id == id }

    /** One of the app's screens with its own feed, its own top-bar selection and its own relay requests. */
    class ScreenFeed(
        val id: String,
        val title: String,
        val selection: (Account) -> TopFilter,
        val perRelay: (Account) -> StateFlow<IFeedTopNavPerRelayFilterSet>,
        val maker: TopNavFeedFilterMaker,
        val filter: (Account) -> FeedFilter<Note>,
    )

    /** What read_private reads: the private part a public read only counts. */
    enum class PrivateWhat(
        val word: String,
    ) {
        LISTS("lists"),
        MENTIONS("mentions"),
        ZAPS_RECEIVED("zaps_received"),
        ZAPS_SENT("zaps_sent"),
    }

    companion object {
        const val NAME = "amethyst-reading"
        const val LIST_FEEDS = "list_feeds"
        const val READ_FEED = "read_feed"
        const val READ_BOOKMARKS = "read_bookmarks"
        const val READ_PINNED = "read_pinned_notes"
        const val READ_LISTS = "read_lists"
        const val READ_FOLLOWS = "read_follows"
        const val READ_FOLLOWERS = "read_followers"
        const val READ_ARTICLES = "read_articles"
        const val READ_LIVE = "read_live_streams"
        const val READ_COMMUNITIES = "read_communities"
        const val READ_CALENDAR = "read_calendar_events"
        const val READ_ZAPS_RECEIVED = "read_zaps_received"
        const val READ_ZAPS_SENT = "read_zaps_sent"
        const val READ_MUTES = "read_mutes"
        const val READ_MY_NOTES = "read_my_notes"
        const val READ_MENTIONS = "read_mentions"
        const val READ_TRUST = "read_trust"
        const val READ_PRIVATE = "read_private"
        private const val TAG = "ReadingToolServer"

        private const val DEFAULT_LIMIT = 30
        private const val MAX_LIMIT = 50
        private const val DEFAULT_MEMBERS = 50
        private const val MAX_MEMBERS = 200
        private const val NOTE_CHARS = 400
        private const val SNIPPET = 80
        private const val DEFAULT_HOURS = 24L
        private const val MY_NOTES_HOURS = 168L
        private const val ZAP_HOURS = 168L
        private const val HOUR = 3_600L
        private const val FETCH_LIMIT = 100
        private const val FOLLOWERS_FETCH = 500
        private const val MAX_FEED_RELAYS = 40
        private const val MAX_USER_RELAYS = 5
        private const val MAX_MISSING = 100
        private const val SELECTION_WAIT_MS = 3_000L
        private val NOTE_KINDS = listOf(TextNoteEvent.KIND, CommentEvent.KIND, LongFormContentEvent.KIND)

        val SCREEN_FEEDS: List<ScreenFeed> =
            listOf(
                ScreenFeed("articles", "Articles (long-form)", { it.settings.defaultArticlesFollowList.value }, { it.liveArticlesFollowListsPerRelay }, ::makeLongFormFilter, ::ArticlesFeedFilter),
                ScreenFeed("live", "Live streams", { it.settings.defaultLiveStreamsFollowList.value }, { it.liveLiveStreamsFollowListsPerRelay }, ::makeLiveActivitiesFilter, ::LiveStreamsFeedFilter),
                ScreenFeed("audio_rooms", "Audio rooms", { it.settings.defaultNestsFollowList.value }, { it.liveNestsFollowListsPerRelay }, ::makeNestsFilter, ::NestsFeedFilter),
                ScreenFeed("marketplace", "Marketplace", { it.settings.defaultProductsFollowList.value }, { it.liveProductsFollowListsPerRelay }, ::makeClassifiedsFilter, ::ProductsFeedFilter),
                ScreenFeed("communities", "Communities", { it.settings.defaultCommunitiesFollowList.value }, { it.liveCommunitiesFollowListsPerRelay }, ::makeCommunitiesFilter, ::CommunitiesFeedFilter),
                ScreenFeed("public_chats", "Public chats", { it.settings.defaultPublicChatsFollowList.value }, { it.livePublicChatsFollowListsPerRelay }, ::makePublicChatsFilter, ::PublicChatsFeedFilter),
                ScreenFeed("follow_packs", "Follow packs", { it.settings.defaultFollowPacksFollowList.value }, { it.liveFollowPacksFollowListsPerRelay }, ::makeFollowSetsFilter, ::FollowPacksFeedFilter),
                ScreenFeed("pictures", "Pictures", { it.settings.defaultPicturesFollowList.value }, { it.livePicturesFollowListsPerRelay }, ::makePicturesFilter, ::PictureFeedFilter),
                ScreenFeed("videos", "Videos", { it.settings.defaultStoriesFollowList.value }, { it.liveStoriesFollowListsPerRelay }, ::makePictureAndVideoFilter, ::VideoFeedFilter),
                ScreenFeed("shorts", "Short videos", { it.settings.defaultShortsFollowList.value }, { it.liveShortsFollowListsPerRelay }, ::makeShortsFilter, ::ShortsFeedFilter),
                ScreenFeed("longs", "Long videos", { it.settings.defaultLongsFollowList.value }, { it.liveLongsFollowListsPerRelay }, ::makeLongsFilter, ::LongsFeedFilter),
                ScreenFeed("highlights", "Highlights", { it.settings.defaultHighlightsFollowList.value }, { it.liveHighlightsFollowListsPerRelay }, ::makeHighlightsFilter, ::HighlightsFeedFilter),
                ScreenFeed("polls", "Polls", { it.settings.defaultPollsFollowList.value }, { it.livePollsFollowListsPerRelay }, ::makePollsFilter, ::PollsFeedFilter),
                ScreenFeed("calendar", "Calendar events", { it.settings.defaultCalendarsFollowList.value }, { it.liveCalendarsFollowListsPerRelay }, ::makeCalendarsFilter, ::CalendarAppointmentsFeedFilter),
                ScreenFeed("podcasts", "Podcasts", { it.settings.defaultPodcastsFollowList.value }, { it.livePodcastsFollowListsPerRelay }, ::makePodcastsFilter, ::PodcastsFeedFilter),
                ScreenFeed("podcast_episodes", "Podcast episodes", { it.settings.defaultPodcastEpisodesFollowList.value }, { it.livePodcastEpisodesFollowListsPerRelay }, ::makePodcastEpisodesFilter, ::PodcastEpisodesFeedFilter),
                ScreenFeed("music", "Music tracks", { it.settings.defaultMusicTracksFollowList.value }, { it.liveMusicTracksFollowListsPerRelay }, ::makeMusicTracksFilter, ::MusicTracksFeedFilter),
                ScreenFeed("playlists", "Music playlists", { it.settings.defaultMusicPlaylistsFollowList.value }, { it.liveMusicPlaylistsFollowListsPerRelay }, ::makeMusicPlaylistsFilter, ::MusicPlaylistsFeedFilter),
                ScreenFeed("badges", "Badges", { it.settings.defaultBadgesFollowList.value }, { it.liveBadgesFollowListsPerRelay }, ::makeBadgesFilter, ::BadgesFeedFilter),
                ScreenFeed("apps", "Software apps", { it.settings.defaultSoftwareAppsFollowList.value }, { it.liveSoftwareAppsFollowListsPerRelay }, ::makeSoftwareAppsFilter, ::SoftwareAppsFeedFilter),
                ScreenFeed("workouts", "Workouts", { it.settings.defaultWorkoutsFollowList.value }, { it.liveWorkoutsFollowListsPerRelay }, ::makeWorkoutsFilter, ::WorkoutFeedFilter),
                ScreenFeed("geocaches", "Geocaches", { it.settings.defaultGeocachesFollowList.value }, { it.liveGeocachesFollowListsPerRelay }, ::makeGeocachesFilter, ::GeocachesFeedFilter),
                ScreenFeed("bounties", "Bounties (open Catallax tasks)", { it.settings.defaultBountiesFollowList.value }, { it.liveBountiesFollowListsPerRelay }, ::makeBountiesFilter, ::BountiesOpenFeedFilter),
                ScreenFeed("discover_articles", "Discover: articles", { it.settings.defaultDiscoveryFollowList.value }, { it.liveDiscoveryFollowListsPerRelay }, ::makeLongFormFilter, ::DiscoverLongFormFeedFilter),
                ScreenFeed("discover_algo_feeds", "Discover: algo feeds (DVMs)", { it.settings.defaultDiscoveryFollowList.value }, { it.liveDiscoveryFollowListsPerRelay }, ::makeContentDVMsFilter, { DiscoverNIP89FeedFilter(it) }),
                ScreenFeed("discover_marketplace", "Discover: marketplace", { it.settings.defaultDiscoveryFollowList.value }, { it.liveDiscoveryFollowListsPerRelay }, ::makeClassifiedsFilter, ::DiscoverMarketplaceFeedFilter),
                ScreenFeed("discover_live", "Discover: live", { it.settings.defaultDiscoveryFollowList.value }, { it.liveDiscoveryFollowListsPerRelay }, ::makeLiveActivitiesFilter, ::DiscoverLiveFeedFilter),
                ScreenFeed("discover_communities", "Discover: communities", { it.settings.defaultDiscoveryFollowList.value }, { it.liveDiscoveryFollowListsPerRelay }, ::makeCommunitiesFilter, ::DiscoverCommunityFeedFilter),
                ScreenFeed("discover_chats", "Discover: public chats", { it.settings.defaultDiscoveryFollowList.value }, { it.liveDiscoveryFollowListsPerRelay }, ::makePublicChatsFilter, ::DiscoverChatFeedFilter),
                ScreenFeed("discover_follow_packs", "Discover: follow packs", { it.settings.defaultDiscoveryFollowList.value }, { it.liveDiscoveryFollowListsPerRelay }, ::makeFollowSetsFilter, ::DiscoverFollowSetsFeedFilter),
            )

        /** The id read_feed takes for a top-bar selection. */
        fun feedIdOf(filter: TopFilter): String =
            when (filter) {
                TopFilter.Global, TopFilter.Selected, TopFilter.TeleportPicker -> "global"
                TopFilter.AllFollows -> "all_follows"
                TopFilter.AllUserFollows -> "all_people_follows"
                TopFilter.DefaultFollows -> "follows"
                TopFilter.AroundMe -> "around_me"
                TopFilter.Mine -> "mine"
                TopFilter.AllFavoriteAlgoFeeds -> "all_algo_feeds"
                is TopFilter.MuteList -> "mute_list"
                is TopFilter.Hashtag -> "#${filter.tag}"
                is TopFilter.Geohash -> "geohash:${filter.tag}"
                is TopFilter.Relay -> filter.url
                is TopFilter.CustomFeed -> "custom:${filter.id}"
                is TopFilter.PeopleList -> naddrOf(filter.address)
                is TopFilter.Community -> naddrOf(filter.address)
                is TopFilter.FavoriteAlgoFeed -> naddrOf(filter.address)
                is TopFilter.InterestSet -> naddrOf(filter.address)
            }

        private fun naddrOf(address: Address) = NAddress.create(address.kind, address.pubKeyHex, address.dTag, emptyList())

        /**
         * The top-bar selection [text] names: a built-in id, a #hashtag, geohash:<code>, a relay URL,
         * custom:<id>, or a naddr (a community, an algo feed, an interest set, else a people list).
         */
        fun topFilterOf(
            text: String,
            muteListAddress: Address,
        ): TopFilter? {
            val value = text.trim().removePrefix("nostr:")
            return when {
                value.equals("global", true) -> {
                    TopFilter.Global
                }

                value.equals("all_follows", true) -> {
                    TopFilter.AllFollows
                }

                value.equals("all_people_follows", true) -> {
                    TopFilter.AllUserFollows
                }

                value.equals("follows", true) -> {
                    TopFilter.DefaultFollows
                }

                value.equals("around_me", true) -> {
                    TopFilter.AroundMe
                }

                value.equals("mine", true) -> {
                    TopFilter.Mine
                }

                value.equals("all_algo_feeds", true) -> {
                    TopFilter.AllFavoriteAlgoFeeds
                }

                value.equals("mute_list", true) -> {
                    TopFilter.MuteList(muteListAddress)
                }

                value.startsWith("#") && value.length > 1 -> {
                    TopFilter.Hashtag(value.drop(1).lowercase())
                }

                value.startsWith("geohash:", true) && value.length > 8 -> {
                    TopFilter.Geohash(value.drop(8).lowercase())
                }

                value.startsWith("custom:", true) && value.length > 7 -> {
                    TopFilter.CustomFeed(value.drop(7))
                }

                value.startsWith("wss://", true) || value.startsWith("ws://", true) -> {
                    RelayUrlNormalizer.normalizeOrNull(value)?.let { TopFilter.Relay(it.url) }
                }

                value.startsWith("naddr1") -> {
                    val address = (Nip19Parser.uriToRoute(value)?.entity as? NAddress)?.address() ?: return null
                    when (address.kind) {
                        CommunityDefinitionEvent.KIND -> TopFilter.Community(address)
                        AppDefinitionEvent.KIND -> TopFilter.FavoriteAlgoFeed(address)
                        InterestSetEvent.KIND -> TopFilter.InterestSet(address)
                        else -> TopFilter.PeopleList(address)
                    }
                }

                else -> {
                    null
                }
            }
        }

        fun labelOf(label: TopNavLabel): String =
            when (label) {
                TopNavLabel.ALL_FOLLOWS -> "Everything the user follows (people, hashtags, places, communities)"
                TopNavLabel.ALL_USER_FOLLOWS -> "Every person the user follows, lists included"
                TopNavLabel.DEFAULT_FOLLOWS -> "The people the user follows"
                TopNavLabel.GLOBAL -> "Global"
                TopNavLabel.CURATED -> "Curated"
                TopNavLabel.AROUND_ME -> "Around the user's location"
                TopNavLabel.TELEPORT -> "Another place"
                TopNavLabel.MUTE_LIST -> "Muted people"
                TopNavLabel.MINE -> "The user's own"
                TopNavLabel.ALL_FAVORITE_DVMS -> "All favorite algo feeds"
                TopNavLabel.MANAGE_CUSTOM_FEEDS -> "Manage custom feeds"
            }

        /** A title, name or subject tag, for addressable notes whose content isn't the headline. */
        fun titleOf(event: Event): String? =
            event.tags
                .firstOrNull { it.size > 1 && (it[0] == "title" || it[0] == "name" || it[0] == "subject") }
                ?.get(1)
                ?.takeIf { it.isNotBlank() }

        /** Sends what only the user can see to the AI: it asks every time. */
        val ALWAYS_ASK = setOf(READ_PRIVATE)

        /** The reads of public content: they run without asking. */
        val READ_ONLY_TOOLS: List<String> by lazy { TOOLS.map { it.name } - ALWAYS_ASK }

        fun privateWhatOf(text: String?): PrivateWhat? = text?.trim()?.lowercase()?.let { word -> PrivateWhat.entries.firstOrNull { it.word == word } }

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val LIMIT_ARG = """"limit":{"type":"integer","minimum":1,"maximum":50,"description":"At most this many (30 by default)"}"""
        private const val MEMBERS_ARG = """"limit":{"type":"integer","minimum":1,"maximum":200,"description":"At most this many people or items per list (50 by default)"}"""
        private const val HOURS_ARG = """"hours":{"type":"integer","minimum":1,"description":"Only the last this many hours"}"""
        private const val USER_ARG = """"user":{"type":"string","description":"npub1…, nprofile1… or hex key"}"""
        private const val NOTES_SCHEMA = """{"type":"object","properties":{$HOURS_ARG,$LIMIT_ARG}}"""

        val TOOLS =
            listOf(
                HostTool(
                    LIST_FEEDS,
                    "Names every feed read_feed can read: the user's top-bar choices (follows, global, their lists, hashtags, places, relays, communities, algo and custom feeds) and the app's screens (articles, live, marketplace, discover tabs, pictures, …).",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    READ_FEED,
                    "Reads one feed by its list_feeds id (or any #hashtag, geohash:<code>, relay URL, or community/list naddr), newest first, mutes applied. Top-bar feeds cover the last `hours` (24 by default).",
                    schema("""{"type":"object","properties":{"feed":{"type":"string"},$HOURS_ARG,$LIMIT_ARG},"required":["feed"]}"""),
                ),
                HostTool(
                    READ_BOOKMARKS,
                    "Reads the user's bookmarks, public and private, and names their bookmark groups; give `group` to read one group.",
                    schema("""{"type":"object","properties":{"group":{"type":"string","description":"A bookmark group's title"},$LIMIT_ARG}}"""),
                ),
                HostTool(READ_PINNED, "Reads the notes the user pinned to their profile.", schema("""{"type":"object","properties":{$LIMIT_ARG}}""")),
                HostTool(
                    READ_LISTS,
                    "Lists the user's follow sets, follow packs, favorited lists, interest sets, followed hashtags, places, relays and mute sets; give `list` (a title or naddr) to see its public members. read_private reads private members.",
                    schema("""{"type":"object","properties":{"list":{"type":"string"},$MEMBERS_ARG}}"""),
                ),
                HostTool(
                    READ_FOLLOWS,
                    "Lists who the user follows (name and npub), optionally only names matching `query`.",
                    schema("""{"type":"object","properties":{"query":{"type":"string"},$MEMBERS_ARG}}"""),
                ),
                HostTool(
                    READ_FOLLOWERS,
                    "Who follows the user (or `user`): the trust provider's follower count, and a sample of followers found on relays, people the user follows first.",
                    schema("""{"type":"object","properties":{$USER_ARG,$MEMBERS_ARG}}"""),
                ),
                HostTool(READ_ARTICLES, "Reads the Articles screen (long-form posts) under its selection, newest first.", schema(NOTES_SCHEMA)),
                HostTool(
                    READ_LIVE,
                    "Reads the live streams that are live now, from the Live screen under its selection, or with everyone=true every stream live on the relays the app reads.",
                    schema("""{"type":"object","properties":{"everyone":{"type":"boolean","description":"Every live stream, not only the Live screen's selection"},$HOURS_ARG,$LIMIT_ARG}}"""),
                ),
                HostTool(READ_COMMUNITIES, "Lists the communities the user follows, with their naddr for read_feed.", schema("""{"type":"object","properties":{}}""")),
                HostTool(READ_CALENDAR, "Reads the Calendar screen's events (appointments) under its selection, with their start times.", schema(NOTES_SCHEMA)),
                HostTool(
                    READ_ZAPS_RECEIVED,
                    "Who zapped the user over the last `hours` (168 by default): amount, sender, the note zapped and the comment, with the total. Private zaps are only counted; read_private reads them.",
                    schema(NOTES_SCHEMA),
                ),
                HostTool(READ_ZAPS_SENT, "Zaps the user sent over the last `hours` (168 by default): amount, recipient, note and comment, with the total. Private zaps are only counted; read_private reads them.", schema(NOTES_SCHEMA)),
                HostTool(READ_MUTES, "Lists what the user muted: people, words, hashtags and threads, and the subscribed mute sets.", schema("""{"type":"object","properties":{$MEMBERS_ARG}}""")),
                HostTool(
                    READ_MY_NOTES,
                    "Reads the user's own recent posts (or, with replies=true, their replies), newest first, over the last `hours` (168 by default).",
                    schema("""{"type":"object","properties":{"replies":{"type":"boolean"},$HOURS_ARG,$LIMIT_ARG}}"""),
                ),
                HostTool(
                    READ_MENTIONS,
                    "Reads the public notes that mention or reply to the user (no reactions or zaps; read_notifications has those), over the last `hours` (24 by default). Private ones are only counted; read_private reads them.",
                    schema(NOTES_SCHEMA),
                ),
                HostTool(
                    READ_PRIVATE,
                    "Reads what only the user can see, which the other reads leave out: private list members and hashtags, " +
                        "private (gift-wrapped) mentions, private zaps. It sends them to you, so the user approves each call. Ask only when they want them.",
                    schema(
                        """{"type":"object","properties":{"what":{"type":"string","enum":["lists","mentions","zaps_received","zaps_sent"]},""" +
                            """"list":{"type":"string","description":"lists: one list's title or naddr"},$HOURS_ARG,$LIMIT_ARG},"required":["what"]}""",
                    ),
                ),
                HostTool(
                    READ_TRUST,
                    "What the app shows of a person's standing: the user's NIP-85 trust provider's rank and follower count, and the rest of its card.",
                    schema("""{"type":"object","properties":{$USER_ARG},"required":["user"]}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                privateReads = setOf(READ_PRIVATE),
                brief =
                    "You can read the rest of the user's Amethyst (amethyst-reading): any feed by name (list_feeds, then read_feed), bookmarks, pins, lists, " +
                        "follows, followers, mutes, zaps, their own notes, mentions and trust scores. Notes marked PRIVATE are only for the user: never quote them publicly. " +
                        "Bookmarks and mutes come whole, private ones included. The other reads leave out what only the user sees (private list members, mentions, zaps) and say how many; read_private reads them, with the user's approval.",
            )
    }
}
