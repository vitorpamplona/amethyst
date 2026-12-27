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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowListsState.AllFollows
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ScopedFeedLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.loadHiddenUsers
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * The flags of the verbs that list one of the app's screens (`calendar list`, `nest list`, …), which
 * are the choices of that screen's top bar: `--mine`, `--author USER`, `--following`, `--global`,
 * `--hashtag T`, `--geohash G`, with `--limit`, `--relay` and `--timeout`. [ScopedFeedLoader] does the rest.
 */
class ListScope private constructor(
    val kind: Kind,
    private val value: String?,
    val limit: Int,
    val timeoutMs: Long,
    /** `--relay`: the only relays to ask, or empty. */
    val relays: Set<NormalizedRelayUrl>,
) {
    enum class Kind { MINE, AUTHOR, FOLLOWING, GLOBAL, HASHTAG, GEOHASH }

    /** What a listing found, before the verb picks its kinds out. */
    class Listing(
        val loader: ScopedFeedLoader,
        private val loaded: ScopedFeedLoader.Loaded,
        /** The people the scope names, or null when it is not about people. */
        val authors: Set<String>?,
        private val scope: Map<String, Any?>,
    ) {
        val cache get() = loader.notes.cache

        val queriedRelays get() = loaded.queriedRelays

        fun shows(note: Note) = loaded.shows(note)

        /** The addressable events of [kinds] this scope lists and [keep] accepts. */
        fun addressables(
            kinds: List<Int>,
            keep: (Note) -> Boolean = { true },
        ): Set<Note> = cache.addressables.filterIntoSet(kinds) { _, note -> note.event != null && shows(note) && keep(note) }

        /** The other events this scope lists and [keep] accepts. */
        fun events(keep: (Note) -> Boolean): Set<Note> = cache.notes.filterIntoSet { _, note -> note.event != null && keep(note) && shows(note) }

        /** What every listing says first: which scope, and the relays it was asked on. */
        fun fields(): Map<String, Any?> = scope + mapOf("queried_relays" to loaded.queriedRelays.map { it.url }.sorted())
    }

    suspend fun load(
        ctx: Context,
        filters: (IFeedTopNavPerRelayFilterSet) -> List<RelayBasedFilter>,
    ): Listing {
        if (ctx.anonymous && (kind == Kind.MINE || kind == Kind.FOLLOWING)) {
            throw CliFailure("no_account", "--${kind.name.lowercase()} needs an account; try --global or --author USER")
        }
        val loader = ScopedFeedLoader(NoteSupport.access(ctx), timeoutMs)
        val open = ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() }

        if (kind == Kind.FOLLOWING) {
            val account = ctx.account()
            AccountSync.refreshHomeLists(ctx, account, timeoutMs)
            val follows = account.allFollows.flow.settled()
            val only = relays.ifEmpty { account.proxyRelayList.flow.value }
            val loaded = loader.load(ScopedFeedLoader.Scope.Follows(follows), account.hiddenUsers.flow.settled(), open, only, account.blockedRelayList.flow.value, filters)
            return Listing(loader, loaded, follows.authors, mapOf("scope" to "following", "follows" to follows.authors.size))
        }

        val author =
            when (kind) {
                Kind.MINE -> ctx.identity.pubKeyHex
                Kind.AUTHOR -> ctx.requireUserHex(value!!)
                else -> null
            }
        val scope =
            when (kind) {
                Kind.HASHTAG -> ScopedFeedLoader.Scope.Hashtag(value!!)
                Kind.GEOHASH -> ScopedFeedLoader.Scope.Geohash(value!!)
                Kind.GLOBAL -> ScopedFeedLoader.Scope.Global
                else -> ScopedFeedLoader.Scope.Follows(AllFollows(authors = setOf(author!!)))
            }
        // Someone asked for by name is listed even when the account mutes them.
        val hidden =
            if (ctx.anonymous || author != null) {
                HiddenUsersState.liveHiddenUsers(emptyList(), emptyList())
            } else {
                loadHiddenUsers(loader.notes, ctx)
            }
        val loaded = loader.load(scope, hidden, open, relays, filters = filters)
        val named =
            when (kind) {
                Kind.HASHTAG -> mapOf("hashtag" to value)
                Kind.GEOHASH -> mapOf("geohash" to value)
                Kind.GLOBAL -> emptyMap()
                else -> mapOf("author" to author)
            }
        return Listing(loader, loaded, author?.let(::setOf), mapOf("scope" to kind.name.lowercase()) + named)
    }

    private suspend fun loadHiddenUsers(
        notes: OneShotNoteCache,
        ctx: Context,
    ) = loadHiddenUsers(NoteSupport.access(ctx), notes, ctx.identity.pubKeyHex, ctx.signer.takeIf { it.isWriteable() }, timeoutMs)

    companion object {
        const val USAGE = "[--mine|--following|--global|--author USER|--hashtag T|--geohash G]"
        const val COMMON = "[--limit N] [--relay URL,…] [--timeout SECS]"

        /** Reads the scope flags; without one, [default]. More than one is a `bad_args`. */
        fun parse(
            args: Args,
            default: Kind = Kind.FOLLOWING,
            defaultLimit: Int = 50,
            topics: Boolean = true,
            places: Boolean = true,
        ): ListScope {
            val given =
                buildList {
                    if (args.bool("mine")) add(Kind.MINE to null)
                    if (args.bool("following")) add(Kind.FOLLOWING to null)
                    if (args.bool("global")) add(Kind.GLOBAL to null)
                    args.flag("author")?.let { add(Kind.AUTHOR to it) }
                    if (topics) args.flag("hashtag")?.let { add(Kind.HASHTAG to it.trim().removePrefix("#")) }
                    if (places) args.flag("geohash")?.let { add(Kind.GEOHASH to it.trim().lowercase()) }
                }
            require(given.size <= 1) { "pass only one of ${given.joinToString(", ") { "--${it.first.name.lowercase()}" }}" }
            val (kind, value) = given.firstOrNull() ?: (default to null)
            require(value == null || value.isNotEmpty()) { "--${kind.name.lowercase()} needs a value" }
            val limit = args.intFlag("limit", defaultLimit)
            require(limit > 0) { "--limit must be > 0" }
            return ListScope(kind, value, limit, args.timeoutMs(8), RawEventSupport.relayFlag(args))
        }
    }
}
