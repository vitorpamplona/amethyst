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
import com.vitorpamplona.amethyst.commons.gitDashboard.GitDashboard
import com.vitorpamplona.amethyst.commons.gitDashboard.GitDashboardViewModel
import com.vitorpamplona.amethyst.commons.gitDashboard.GitInboxEntry
import com.vitorpamplona.amethyst.commons.gitRepositories.GitRepositoryCards
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.follow.GitRepositoryFollows
import com.vitorpamplona.amethyst.commons.nip34Git.repository.repositoryRelays
import com.vitorpamplona.amethyst.commons.relayClient.gitDashboard.filterMyGitRepositories
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.RepositoryItemKinds
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.repositoryCoordinates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent

/**
 * `amy git follow|unfollow|following|explore|inbox` — the repositories this account follows (kind
 * 10018), the ones others announce, and what waits on it in its own and the followed ones (the
 * app's git dashboard).
 */
object GitFollowCommands {
    private const val READ_IDLE_MS = 6_000L

    /** Authors, ids or `d` tags per filter: relays cap a filter's values. */
    private const val VALUES_PER_FILTER = 100

    /** Items read per repository for the inbox, as the app's dashboard asks. */
    private const val ITEMS_PER_REPOSITORY = 500

    private val LIST = Filter(kinds = listOf(GitRepositoryListEvent.KIND))

    suspend fun follow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireRepository(args)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // Read first: whether it is private decides which half of the list may name it.
            val repo = GitSupport.fetchRepo(ctx, ref.address, args, ref.relays) ?: return@use Output.error("not_found", "no repository announcement found for ${ref.address.toValue()}")
            val list = ActionSupport.newestOwn(ctx, args, LIST) as? GitRepositoryListEvent
            val public = list?.publicRepositories().orEmpty().any { it.address == ref.address }
            val private = privateOf(ctx, list).orEmpty().any { it.address == ref.address }
            if (public || private) {
                Output.emit(mapOf("repository" to ref.address.toValue(), "following" to true, "private" to private, "changed" to false))
                return@use 0
            }
            val bookmark = AddressBookmark(ref.address, repo.repositoryRelays().firstOrNull())
            val signed = GitRepositoryFollows.follow(list, bookmark, repo.isPrivate(), ctx.signer)
            ActionSupport.sendSigned(ctx, signed, RawEventSupport.relayFlag(args)) {
                mapOf("repository" to ref.address.toValue(), "following" to true, "private" to repo.isPrivate(), "changed" to true)
            }
        }
    }

    suspend fun unfollow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireRepository(args)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val list = ActionSupport.newestOwn(ctx, args, LIST) as? GitRepositoryListEvent
            val private = privateOf(ctx, list).orEmpty().any { it.address == ref.address }
            val signed = list?.let { GitRepositoryFollows.unfollow(it, AddressBookmark(ref.address), private, ctx.signer) }
            if (signed == null) {
                Output.emit(mapOf("repository" to ref.address.toValue(), "following" to false, "changed" to false))
                return@use 0
            }
            ActionSupport.sendSigned(ctx, signed, RawEventSupport.relayFlag(args)) {
                mapOf("repository" to ref.address.toValue(), "following" to false, "changed" to true)
            }
        }
    }

    /** `amy git following [USER]`: the list's repositories; the private half only of your own. */
    suspend fun following(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val user = args.positionalOrNull(0)?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val list = latestList(ctx, user, args)
            val private = if (user == ctx.identity.pubKeyHex) privateOf(ctx, list) else null
            val entries = list?.publicRepositories().orEmpty().map { it to false } + private.orEmpty().map { it to true }
            val announcements = announcementsOf(ctx, list?.publicRepositories().orEmpty(), private.orEmpty(), args)
            Output.emit(
                mapOf(
                    "pubkey" to user,
                    "count" to entries.size,
                    "repositories" to
                        entries.map { (bookmark, isPrivate) ->
                            val repo = announcements[bookmark.address]
                            mapOf("address" to bookmark.address.toValue(), "relay" to bookmark.relayHint?.url, "followed_privately" to isPrivate, "found" to (repo != null)) +
                                repo?.let { GitRepositoryCommands.repoSummary(it) }.orEmpty()
                        },
                ),
            )
            0
        }
    }

    private suspend fun latestList(
        ctx: Context,
        user: HexKey,
        args: Args,
    ): GitRepositoryListEvent? {
        val filter = LIST.copy(authors = listOf(user))
        ctx.drain(RawEventSupport.queryTargets(ctx, args).associateWith { listOf(filter) }, READ_IDLE_MS)
        return ctx.store.query<GitRepositoryListEvent>(filter).maxByOrNull { it.createdAt }
    }

    private suspend fun privateOf(
        ctx: Context,
        list: GitRepositoryListEvent?,
    ): List<AddressBookmark>? = if (ctx.anonymous) null else list?.privateRepositories(ctx.signer)

    /**
     * The announcements [public] and [private] bookmarks name. A private one says whom this account
     * follows in secret, so it is asked only of the relay it was saved with, the ones a stored copy
     * names, and `--relay`: every other relay is asked for the public ones alone.
     */
    private suspend fun announcementsOf(
        ctx: Context,
        public: List<AddressBookmark>,
        private: List<AddressBookmark>,
        args: Args,
    ): Map<Address, GitRepositoryEvent> {
        val shared = public.map { it.address }.toSet()
        val secret = private.filter { it.address !in shared }
        val stored = newestAnnouncements(ctx, announcementFilters(secret.map { it.address }))
        val flag = RawEventSupport.relayFlag(args)

        val wanted = HashMap<NormalizedRelayUrl, MutableSet<Address>>()
        (RawEventSupport.queryTargets(ctx, args) + public.mapNotNull { it.relayHint }).forEach { wanted.getOrPut(it) { LinkedHashSet() }.addAll(shared) }
        secret.forEach { bookmark ->
            (flag + listOfNotNull(bookmark.relayHint) + stored[bookmark.address]?.repositoryRelays().orEmpty())
                .forEach { wanted.getOrPut(it) { LinkedHashSet() }.add(bookmark.address) }
        }
        ctx.drain(wanted.mapValues { (_, addresses) -> announcementFilters(addresses) }.filterValues { it.isNotEmpty() }, READ_IDLE_MS)
        return newestAnnouncements(ctx, announcementFilters(shared + secret.map { it.address }))
    }

    private fun announcementFilters(addresses: Collection<Address>): List<Filter> =
        addresses
            .filter { it.kind == GitRepositoryEvent.KIND }
            .distinct()
            .chunked(VALUES_PER_FILTER)
            .map { some -> Filter(kinds = listOf(GitRepositoryEvent.KIND), authors = some.map { it.pubKeyHex }.distinct(), tags = mapOf("d" to some.map { it.dTag }.distinct())) }

    private suspend fun newestAnnouncements(
        ctx: Context,
        filters: List<Filter>,
    ): Map<Address, GitRepositoryEvent> {
        if (filters.isEmpty()) return emptyMap()
        return ctx.store
            .query<GitRepositoryEvent>(filters)
            .groupBy { it.address() }
            .mapValues { (_, versions) -> versions.maxBy { it.createdAt } }
    }

    /**
     * `amy git explore [--following] [--hashtag T,..] [--geohash G,..] [--limit N]`: repositories
     * others announce, newest first, one row each however many maintainers announce it.
     */
    suspend fun explore(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val following = args.bool("following")
        val hashtags = GitSupport.csv(args, "hashtag").map { it.removePrefix("#").lowercase() }
        val geohashes = GitSupport.csv(args, "geohash").map { it.lowercase() }
        val limit = args.intFlag("limit", 50)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(0)
        require(limit > 0) { "--limit must be at least 1" }

        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (following && ctx.anonymous) return@use Output.error("bad_args", "--following needs an account: whose follows?")
            val relays = RawEventSupport.queryTargets(ctx, args)
            val authors =
                if (following) {
                    val me = Filter(kinds = listOf(ContactListEvent.KIND), authors = listOf(ctx.identity.pubKeyHex))
                    ctx.drain((relays + ctx.outboxRelays()).associateWith { listOf(me) }, READ_IDLE_MS)
                    ctx.contactsOf(ctx.identity.pubKeyHex)?.verifiedFollowKeySet().orEmpty()
                } else {
                    null
                }
            if (authors != null && authors.isEmpty()) {
                Output.emit(mapOf("count" to 0, "repositories" to emptyList<Any>()))
                return@use 0
            }
            val tags =
                buildMap {
                    if (hashtags.isNotEmpty()) put("t", hashtags)
                    if (geohashes.isNotEmpty()) put("g", geohashes)
                }.ifEmpty { null }
            val base = Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = tags, limit = limit)
            val filters = authors?.chunked(VALUES_PER_FILTER)?.map { base.copy(authors = it) } ?: listOf(base)
            ctx.drain(relays.associateWith { filters }, READ_IDLE_MS)
            val found = ctx.store.query<GitRepositoryEvent>(filters)

            // Who maintains what with whom, also from the announcements a tag or a limit left out.
            val companions =
                found
                    .map { it.dTag() }
                    .distinct()
                    .chunked(VALUES_PER_FILTER)
                    .map { Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = mapOf("d" to it), authors = found.flatMap { repo -> repo.namedPubKeys() }.distinct().take(VALUES_PER_FILTER)) }
            val known = if (companions.isEmpty()) emptyList() else ctx.store.query<GitRepositoryEvent>(companions)
            val authority = GitAuthority.of((found + known).groupBy { it.dTag() }.mapValues { (_, all) -> all.groupBy { it.pubKey }.mapValues { (_, versions) -> versions.maxBy { it.createdAt } } })
            val repositories = GitRepositoryCards.onePerRepository(found.distinctBy { it.id }, authority) { it }.sortedByDescending { it.createdAt }.take(limit)
            Output.emit(mapOf("count" to repositories.size, "repositories" to repositories.map { GitRepositoryCommands.repoSummary(it) + mapOf("event_id" to it.id) }))
            0
        }
    }

    /**
     * `amy git inbox [--needs-you|--unread|--all] [--mark-read] [--limit N]`: the issues, patches
     * and pull requests of this account's and its followed repositories, and any it wrote or took part
     * in. By default the ones whose next move is this account's. Unread is what others did since
     * the inbox was last marked read (`--mark-read`, here or in the app).
     */
    suspend fun inbox(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val needsYou = args.bool("needs-you")
        val unread = args.bool("unread")
        val all = args.bool("all")
        val markRead = args.bool("mark-read")
        val limit = args.intFlag("limit", 50)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(0)
        require(limit > 0) { "--limit must be at least 1" }
        if (listOf(needsYou, unread, all).count { it } > 1) return Output.error("bad_args", "give one of --needs-you, --unread and --all")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val account = ctx.account()
            val cache = loadDashboard(ctx, args)
            val mine = GitDashboard.myRepositories(me, cache)
            val list = latestList(ctx, me, args)
            val followed = (list?.publicRepositories().orEmpty() + privateOf(ctx, list).orEmpty()).mapTo(LinkedHashSet()) { it.address }
            val cutoff = GitDashboardViewModel.readCutoff(account)
            val entries =
                GitDashboard.inbox(
                    me = me,
                    watched = mine.map { it.note.address } + followed,
                    cache = cache,
                    lastRead = { GitDashboardViewModel.lastReadOf(account, it, cutoff) },
                    limit = Int.MAX_VALUE,
                    maintained = mine.map { it.note.address },
                )
            val shown =
                when {
                    all -> entries
                    unread -> entries.filter { it.unread > 0 }
                    else -> entries.filter { it.needsYou }
                }.take(limit)
            if (markRead) GitDashboardViewModel.markAllRead(account)
            Output.emit(
                mapOf(
                    "needs_you_count" to entries.count { it.needsYou },
                    "unread_count" to entries.count { it.unread > 0 },
                    "total" to entries.size,
                    "repository_count" to (mine.map { it.note.address } + followed).distinct().size,
                    "marked_read" to markRead,
                    "count" to shown.size,
                    "items" to shown.map { entryFields(it, cache) },
                ),
            )
            0
        }
    }

    private fun entryFields(
        entry: GitInboxEntry,
        cache: EventCache,
    ): Map<String, Any?> {
        val event = entry.item.event ?: return emptyMap()
        val details = GitReadCommands.details(event, entry.item.replies.mapNotNull { it.event }, cache.gitAuthority)
        return GitReadCommands.summary(details) +
            mapOf(
                "repository" to GitSupport.repositoryOf(event)?.toTag(),
                "needs_you" to entry.needsYou,
                "unread" to entry.unread,
                "involvement" to entry.involvement.name.lowercase(),
                "last_activity" to entry.lastActivity,
                "latest_action" to entry.latestAction.name.lowercase(),
                "latest_by" to entry.latest.event?.pubKey,
                "latest_event_id" to entry.latest.idHex,
            )
    }

    /** A cache of its own holding what the app's dashboard loads: this account's repositories, the followed ones and the items in them. */
    private suspend fun loadDashboard(
        ctx: Context,
        args: Args,
    ): EventCache {
        val me = ctx.identity.pubKeyHex
        val flag = RawEventSupport.relayFlag(args)
        val outbox = RawEventSupport.queryTargets(ctx, args)
        val inbox =
            flag.ifEmpty {
                ctx
                    .relaysOf(me)
                    ?.allReadRelaysNorm()
                    ?.toSet()
                    .orEmpty()
            }
        val grasps =
            ctx.store
                .query<UserGraspListEvent>(Filter(kinds = listOf(UserGraspListEvent.KIND), authors = listOf(me)))
                .maxByOrNull { it.createdAt }
                ?.graspsNorm()
                ?.toSet()
                .orEmpty()

        val mine = filterMyGitRepositories(me, outbox, inbox, grasps, null)
        ctx.drain(mine.groupBy({ it.relay }, { it.filter }), READ_IDLE_MS)
        val list = latestList(ctx, me, args)
        val secret = privateOf(ctx, list).orEmpty()
        val followed = announcementsOf(ctx, list?.publicRepositories().orEmpty(), secret, args).values
        val secretAddresses =
            secret.mapTo(HashSet()) { it.address } -
                list
                    ?.publicRepositories()
                    .orEmpty()
                    .map { it.address }
                    .toSet()
        val watched = (ctx.store.query<GitRepositoryEvent>(mine.map { it.filter }) + followed).distinctBy { it.address() }

        // Each repository's items, and the announcements that decide who maintains it, from its own relays.
        // A repository that is private, or followed in secret, is named to its own relays alone.
        val (hidden, open) = watched.partition { it.isPrivate() || it.address() in secretAddresses }
        val homes = open.associate { it.address() to it.repositoryRelays() + outbox } + hidden.associate { it.address() to it.repositoryRelays() + flag }
        val wanted = HashMap<NormalizedRelayUrl, MutableList<Filter>>()
        watched.forEach { repo ->
            val filters =
                listOf(
                    Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = mapOf("d" to listOf(repo.dTag()))),
                    Filter(kinds = RepositoryItemKinds, tags = mapOf("a" to repositoryCoordinates(repo)), limit = ITEMS_PER_REPOSITORY),
                )
            homes.getValue(repo.address()).forEach { wanted.getOrPut(it) { ArrayList() }.addAll(filters) }
        }
        // And what this account wrote, or was named on, anywhere.
        val personal = listOf(Filter(kinds = RepositoryItemKinds, authors = listOf(me), limit = ITEMS_PER_REPOSITORY), Filter(kinds = RepositoryItemKinds, tags = mapOf("p" to listOf(me)), limit = ITEMS_PER_REPOSITORY))
        (outbox + inbox).forEach { wanted.getOrPut(it) { ArrayList() }.addAll(personal) }
        val delivered = ctx.drain(wanted, READ_IDLE_MS)

        val filters = wanted.values.flatten().distinct()
        val found = ctx.store.query<Event>(filters)
        val items = found.filter { it.kind in RepositoryItemKinds }
        // Each relay is asked only about the items it has shown it holds, or whose repository lives there.
        val ids = items.mapTo(HashSet()) { it.id }
        val asked = HashMap<NormalizedRelayUrl, MutableSet<HexKey>>()
        delivered.forEach { (relay, event) -> if (event.id in ids) asked.getOrPut(relay) { HashSet() }.add(event.id) }
        val homesOf = HashMap<String, Set<NormalizedRelayUrl>>()
        open.forEach { repo -> repositoryCoordinates(repo).forEach { homesOf[it] = homesOf[it].orEmpty() + homes.getValue(repo.address()) } }
        // Last, in place of what an open announcement naming the same coordinate said.
        hidden.forEach { repo -> repositoryCoordinates(repo).forEach { homesOf[it] = homes.getValue(repo.address()) } }
        items.forEach { item ->
            val repository = GitSupport.repositoryOf(item) ?: return@forEach
            (homesOf[repository.toTag()] ?: listOfNotNull(repository.relay)).forEach { asked.getOrPut(it) { HashSet() }.add(item.id) }
        }
        val related = GitReadCommands.loadRelated(ctx, asked, ids).values.flatten()

        val cache = EventCache()
        // Oldest first, so an answer finds what it answers.
        (watched + found + related).distinctBy { it.id }.sortedBy { it.createdAt }.forEach { cache.justConsume(it, null, true) }
        return cache
    }
}
