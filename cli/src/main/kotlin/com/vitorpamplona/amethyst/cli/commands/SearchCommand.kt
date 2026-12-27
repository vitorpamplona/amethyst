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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.SearchActions
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.loadHiddenUsers
import com.vitorpamplona.amethyst.commons.search.AuthorNameRewrite
import com.vitorpamplona.amethyst.commons.search.EmojiSearch
import com.vitorpamplona.amethyst.commons.search.QueryParser
import com.vitorpamplona.amethyst.commons.search.SearchPipeline
import com.vitorpamplona.amethyst.commons.search.SearchSortOrder
import com.vitorpamplona.amethyst.commons.search.nameSearchTerms
import com.vitorpamplona.amethyst.commons.search.wholeInputNip19
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.entities.NSec
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * `amy search <user|note|emoji|all> <query>` — NIP-50 full-text search across the
 * caller's configured search relays (kind:10007) or, when none is set,
 * Amethyst's curated default search-relay list. `--relay` asks others, `--local`
 * asks the store and nobody else.
 *
 *   * `search user <query>` drains kind:0 metadata events whose content
 *     matches [query] — useful for resolving a partial display name to
 *     an npub before a follow / DM.
 *   * `search note <query>` runs the app's search: the query is parsed the
 *     way the search screen parses it (`from:`, `to:`, `#tag`, `kind:`,
 *     `since:`… become filter fields, the rest is the NIP-50 text), over
 *     every kind the app renders unless the query or `--kind` names a
 *     window (`--kinds` is kept as a silent alias). Built by
 *     [SearchActions.searchNotesFilters], the search screen's builder. A name in
 *     `from:` or `to:` is resolved first ([AuthorNameRewrite]); one that can't be is
 *     an error, since dropping it would search everybody.
 *   * `search emoji <query>` finds single custom emojis in the packs that match
 *     ([EmojiSearch]).
 *   * `search all <query>` is `user` and `note` in one answer.
 *
 * A query that is nothing but a code (npub, note, nevent, naddr, name@domain) is looked up
 * instead of searched, as pasting it in the search screen does.
 *
 * Output is the hit set deduped by event id and ordered by `--sort` (newest first by
 * default), after the app's client-side pass ([SearchActions.keep]: negated terms,
 * `kind:reply`, `kind:media`), without what the account muted unless `--include-muted`.
 */
object SearchCommand {
    private const val FLAGS = "[--limit N] [--timeout SECS] [--relay URL[,URL…]|--local] [--follows] [--include-muted]"

    val USAGE: String =
        """
        |Search (NIP-50):
        |  search user QUERY [--limit N]              search kind:0 profiles (default limit 50)
        |  search note QUERY [--limit N]              search event content
        |                    [--kind K[,K…]]           (the app's query syntax: from:, #tag,
        |                    [--sort ORDER]            kind:, since:…; default every kind the
        |                                              app renders; --kinds is an alias)
        |                                              ORDER: newest (default)|oldest|relevance
        |  search emoji QUERY [--limit N]             single custom emojis (:shortcode:) in packs
        |  search all QUERY [--limit N]               people and notes in one answer
        |      all of them: [--timeout SECS] [--relay URL[,URL…]] [--local] [--follows] [--include-muted]
        |                                              uses your kind:10007 search-relay
        |                                              list, falls back to Amethyst defaults;
        |                                              --local searches the event store only;
        |                                              --follows keeps people you follow; what you
        |                                              muted is left out (counted in `muted`)
        |      A QUERY that is only a code (npub, note, nevent, naddr, name@domain) is looked up.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "search",
            tail,
            "search <user|note|emoji|all> <query> $FLAGS",
            help = USAGE,
            routes =
                mapOf(
                    "user" to { rest -> run(dataDir, rest, people = true, notes = false) },
                    "note" to { rest -> run(dataDir, rest, people = false, notes = true) },
                    "all" to { rest -> run(dataDir, rest, people = true, notes = true) },
                    "emoji" to { rest -> searchEmojis(dataDir, rest) },
                ),
        )

    /** The flags every search takes, read before anything is opened. */
    private class Options(
        args: Args,
    ) {
        val query = args.positional(0, "query").trim()
        val limit = args.intFlag("limit", 50)
        val timeoutMs = args.timeoutMs(8)
        val local = args.bool("local")
        val follows = args.bool("follows")
        val includeMuted = args.bool("include-muted")
        val relays = RawEventSupport.relayFlag(args)

        init {
            require(query.isNotEmpty()) { "query must not be blank" }
            require(limit > 0) { "--limit must be at least 1" }
            require(!local || relays.isEmpty()) { "--local asks no relay: drop --relay" }
        }

        fun done(args: Args) {
            args.rejectUnknown()
            args.rejectRepeated()
            args.rejectExtraPositionals(1)
        }
    }

    private suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
        people: Boolean,
        notes: Boolean,
    ): Int {
        val args = Args(rest)
        val options = Options(args)
        // `--kind` is canonical (matching fetch/subscribe); `--kinds` stays a silent alias.
        val kinds =
            if (notes) {
                val alias = args.flag("kinds")
                (args.flag("kind") ?: alias)?.split(',')?.map { it.trim().toIntOrNull() ?: throw IllegalArgumentException("--kind expects numbers, got '${it.trim()}'") }
            } else {
                null
            }
        val sort =
            when (val raw = if (notes) args.flag("sort", "newest") else "newest") {
                "newest" -> SearchSortOrder.NEWEST
                "oldest" -> SearchSortOrder.OLDEST
                "relevance" -> SearchSortOrder.RELEVANCE
                else -> return Output.error("bad_args", "--sort must be newest, oldest or relevance, got '$raw'")
            }
        options.done(args)
        val code = Code.of(options.query)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            // In a note search a person is a `from:`: what they wrote.
            val byAuthor = if (code is Code.Person && !people) "from:${NPub.create(ctx.requireUserHex(code.input))}" else null
            if (code != null && byAuthor == null) return lookUp(ctx, options, code, people, notes)

            val resolved = AuthorNameRewrite.resolveAll(byAuthor ?: options.query) { name -> personNamed(ctx, name) }
            if (notes && resolved.unresolved.isNotEmpty()) {
                val names = resolved.unresolved.joinToString(", ") { "${it.field.token}:${it.name}" }
                return Output.error("bad_args", "nobody known by $names; use an npub, name@domain or an alias (`amy search user NAME --local` lists stored profiles)")
            }
            val parsed = QueryParser.parse(resolved.text)
            val follows = if (options.follows) follows(ctx, options) ?: return Output.error("not_found", "you follow nobody, so --follows matches nothing") else null
            val userFilters = if (people) listOfNotNull(SearchActions.searchProfilesFilter(if (notes) parsed.nameSearchTerms() else options.query, options.limit)) else emptyList()
            val noteFilters = if (notes) SearchActions.searchNotesFilters(parsed, kinds = kinds, limit = options.limit) else emptyList()
            if (notes && noteFilters.isEmpty()) return Output.error("bad_args", "query must not be blank or name nothing a relay can search")

            // Authors the query names win: `from:x --follows` asks about x, and only shows them if followed.
            fun List<Filter>.byFollows() = if (follows == null) this else flatMap { filter -> if (filter.authors != null) listOf(filter) else follows.chunked(MAX_AUTHORS).map { filter.copy(authors = it) } }

            val (hits, screen) = askScreened(ctx, args, options, userFilters.byFollows() + noteFilters.byFollows(), follows) ?: return Output.error("no_relays", "no search relays available (no kind:10007 and no default)")
            if (hits.noneServed) return RelayError.noneServed(hits.errors)

            val users =
                screen
                    .shown(
                        // Dedup by pubkey, not event id — multiple relays may return
                        // different kind:0 revisions for the same author; keep only
                        // the freshest.
                        hits.events
                            .filterIsInstance<MetadataEvent>()
                            .sortedByDescending { it.createdAt }
                            .distinctBy { it.pubKey },
                    ).take(options.limit)
                    .map(::renderUser)
            val found =
                screen
                    .shown(SearchPipeline.rank(SearchActions.keep(hits.events.filter { !people || it !is MetadataEvent }, parsed, kinds), sort, parsed.text, { it }))
                    .take(options.limit)
                    .map(::renderNote)

            Output.emit(
                mapOf("query" to options.query) +
                    (if (resolved.text != options.query) mapOf("resolved_query" to resolved.text) else emptyMap()) +
                    hits.fields() +
                    when {
                        !notes -> mapOf("match_count" to users.size, "results" to users)
                        !people -> mapOf("match_count" to found.size, "results" to found)
                        else -> mapOf("match_count" to users.size + found.size, "users" to users, "notes" to found)
                    } + screen.fields(),
            )
            return 0
        }
    }

    private suspend fun searchEmojis(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val options = Options(args)
        options.done(args)
        val terms = EmojiSearch.terms(QueryParser.parse(options.query))
        if (terms.isEmpty) return Output.error("bad_args", "search emoji needs a piece of a shortcode")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val follows = if (options.follows) follows(ctx, options) ?: return Output.error("not_found", "you follow nobody, so --follows matches nothing") else null
            val filter = Filter(kinds = listOf(EmojiPackEvent.KIND), search = options.query.trim(':'), limit = PACKS)
            val (hits, screen) = askScreened(ctx, args, options, listOf(filter), follows) ?: return Output.error("no_relays", "no search relays available (no kind:10007 and no default)")
            if (hits.noneServed) return RelayError.noneServed(hits.errors)
            val cache = OneShotNoteCache(NoteSupport.access(ctx))
            val packs = screen.shown(hits.events.sortedByDescending { it.createdAt }).mapNotNull { cache.add(it) }.distinct()
            val found =
                EmojiSearch.find(packs, terms, options.limit).map { hit ->
                    val pack = hit.pack.event as EmojiPackEvent
                    mapOf(
                        "shortcode" to hit.emoji.code,
                        "url" to hit.emoji.url,
                        "pack" to pack.addressTag(),
                        "pack_title" to pack.titleOrName(),
                    )
                }
            Output.emit(mapOf("query" to options.query) + hits.fields() + mapOf("packs" to packs.size, "match_count" to found.size, "results" to found) + screen.fields())
            return 0
        }
    }

    // ---- where the hits come from ----

    private class Hits(
        val events: List<Event>,
        val relays: Set<NormalizedRelayUrl>,
        val errors: Map<NormalizedRelayUrl, RelayError>,
        val source: String,
    ) {
        val noneServed get() = events.isEmpty() && errors.isNotEmpty() && errors.keys.containsAll(relays)

        fun fields(): Map<String, Any?> =
            mapOf("source" to source, "queried_relays" to relays.map { it.url }) +
                (if (errors.isEmpty()) emptyMap() else mapOf("relay_errors" to RelayError.toMap(errors)))
    }

    /** [filters] over the store (`--local`) or the search relays; null when there is no relay to ask. */
    private suspend fun ask(
        ctx: Context,
        args: Args,
        options: Options,
        filters: List<Filter>,
    ): Hits? {
        if (options.local) return Hits(ctx.store.query<Event>(filters).distinctBy { it.id }, emptySet(), emptyMap(), "cache")
        val targets =
            QueryTargets.of(ctx, args) {
                val own = loadOwnSearchList(ctx)
                // The stock list only stands in for a missing one, and AMY_BOOTSTRAP_RELAYS replaces it.
                SearchActions.resolveSearchRelays(ctx.signer, own).let { if (own == null) Context.fallbackRelays(it) else it }
            }
        if (targets.all.isEmpty()) return null
        if (targets.relays.isEmpty()) return Hits(emptyList(), emptySet(), targets.refused, "relays")
        val result = ctx.drainResult(targets.relays.associateWith { filters }, options.timeoutMs)
        val hits = Hits(result.events.map { it.second }.distinctBy { it.id }, targets.relays, targets.refused + RelayError.ofDrain(result), "relays")
        if (!hits.noneServed) RelayError.warn(hits.errors)
        return hits
    }

    /** [ask], with the account's mutes asked for beside the search rather than after it. */
    private suspend fun askScreened(
        ctx: Context,
        args: Args,
        options: Options,
        filters: List<Filter>,
        follows: Set<HexKey>?,
    ): Pair<Hits, Screen>? =
        coroutineScope {
            val applies = !ctx.anonymous && !options.includeMuted
            val access = access(ctx, options)
            val notes = OneShotNoteCache(access)
            val mutes = if (applies) async { loadHiddenUsers(access, notes, ctx.identity.pubKeyHex, ctx.signer.takeIf { it.isWriteable() }, options.timeoutMs) } else null
            val hits = ask(ctx, args, options, filters)
            if (hits == null || hits.events.isEmpty()) {
                // Nothing to hide anything from.
                mutes?.cancel()
                return@coroutineScope hits?.let { it to Screen(follows, { false }, applies) }
            }
            hits to (mutes?.let { Screen.of(notes, it.await(), follows) } ?: Screen(follows, { false }, applies))
        }

    /** What the account doesn't want to see: its mutes, and anybody it does not follow under `--follows`. */
    private class Screen(
        private val follows: Set<HexKey>?,
        private val isMuted: (Event) -> Boolean,
        private val applies: Boolean,
    ) {
        private var muted = 0

        fun <T : Event> shown(events: List<T>): List<T> =
            events.filter { event ->
                if (follows != null && event.pubKey !in follows) return@filter false
                val hide = isMuted(event)
                if (hide) muted++
                !hide
            }

        fun fields(): Map<String, Any?> = if (applies) mapOf("muted" to muted) else emptyMap()

        companion object {
            fun of(
                notes: OneShotNoteCache,
                hidden: LiveHiddenUsers,
                follows: Set<HexKey>?,
            ): Screen {
                val words = hidden.hiddenWordsMatcher
                return Screen(
                    follows,
                    { event ->
                        val note = notes.add(event)
                        (note != null && HiddenUsersState.hides(hidden, note)) ||
                            // The mute list alone still counts for an event the cache would not take.
                            hidden.isUserHidden(event.pubKey) ||
                            (!words.isEmpty && words.matches(event.content))
                    },
                    applies = true,
                )
            }
        }
    }

    /** The store and the relays, or under `--local` the store and nobody. */
    private fun access(
        ctx: Context,
        options: Options,
    ): OneShotRelayAccess {
        val access = NoteSupport.access(ctx)
        if (!options.local) return access
        return object : OneShotRelayAccess by access {
            override suspend fun fetch(
                filters: Map<NormalizedRelayUrl, List<Filter>>,
                timeoutMs: Long,
            ): List<Pair<NormalizedRelayUrl, Event>> = emptyList()
        }
    }

    private suspend fun follows(
        ctx: Context,
        options: Options,
    ): Set<HexKey>? {
        require(!ctx.anonymous) { "--follows needs an account: pass --account" }
        val me = ctx.identity.pubKeyHex
        if (ctx.contactsOf(me) == null && !options.local) {
            ctx.drain(ctx.outboxRelays().associateWith { listOf(Filter(authors = listOf(me), kinds = listOf(ContactListEvent.KIND), limit = 1)) }, options.timeoutMs)
        }
        return ctx.contactsOf(me)?.verifiedFollowKeySet()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Who `from:NAME` means: an alias or a NIP-05 name, else the one stored profile called exactly
     * that, somebody we follow first. Two people with the name are nobody: a guess would search
     * the wrong person and look right.
     */
    private suspend fun personNamed(
        ctx: Context,
        name: String,
    ): HexKey? {
        try {
            return ctx.requireUserHex(name)
        } catch (_: IllegalArgumentException) {
            // Not a key, an alias or a NIP-05 name: a display name is left.
        }
        val named =
            ctx.store
                .query<Event>(Filter(kinds = listOf(MetadataEvent.KIND), search = name))
                .filterIsInstance<MetadataEvent>()
                .filter { event ->
                    val profile = event.contactMetaData()
                    listOf(profile?.name, profile?.displayName).any { it?.trim().equals(name, ignoreCase = true) }
                }.map { it.pubKey }
                .distinct()
        val follows = ctx.contactsOf(ctx.identity.pubKeyHex)?.verifiedFollowKeySet().orEmpty()
        return named.filter { it in follows }.singleOrNull() ?: named.singleOrNull()
    }

    // ---- a query that is only a code ----

    private sealed class Code {
        class Person(
            val input: String,
        ) : Code()

        class Note(
            val ref: EventRef,
        ) : Code()

        companion object {
            fun of(query: String): Code? {
                val nip19 = wholeInputNip19(query)
                if (nip19 != null) {
                    require(Nip19Parser.uriToRoute(nip19)?.entity !is NSec) { "that is a private key (nsec); it was not sent anywhere" }
                    if (decodePublicKeyOnlyAsHexOrNull(nip19) != null) return Person(nip19)
                    return Note(EventRef.parse(nip19))
                }
                val address = query.none { it.isWhitespace() || it == ':' } && query.count { it == '@' } == 1 && query.indexOf('@') > 0 && '.' in query.substringAfter('@')
                return if (address) Person(query) else null
            }
        }
    }

    private suspend fun lookUp(
        ctx: Context,
        options: Options,
        code: Code,
        people: Boolean,
        notes: Boolean,
    ): Int {
        val events: List<Event> =
            when (code) {
                is Code.Person -> {
                    val pubKey = ctx.requireUserHex(code.input)
                    if (ctx.profileOf(pubKey) == null && !options.local) {
                        val relays = options.relays.ifEmpty { ctx.readRelaysOf(pubKey) }
                        ctx.drain(relays.associateWith { listOf(Filter(authors = listOf(pubKey), kinds = listOf(MetadataEvent.KIND), limit = 1)) }, options.timeoutMs)
                    }
                    listOfNotNull(ctx.profileOf(pubKey))
                }

                is Code.Note -> {
                    if (!notes) return Output.error("bad_args", "that code names an event, not a person: use `amy search note` or `amy fetch`")
                    if (options.local) {
                        ctx.store.query<Event>(code.ref.filter).take(1)
                    } else {
                        listOfNotNull(EventLocator.locate(NoteSupport.access(ctx), code.ref, refresh = false, options.timeoutMs, only = options.relays)?.event)
                    }
                }
            }
        val users = events.filterIsInstance<MetadataEvent>().map(::renderUser)
        val found = events.filter { it !is MetadataEvent }.map(::renderNote)
        Output.emit(
            mapOf("query" to options.query, "direct" to true) +
                if (people && notes) mapOf("match_count" to events.size, "users" to users, "notes" to found) else mapOf("match_count" to events.size, "results" to (if (people) users else events.map(::renderNote))),
        )
        return 0
    }

    // ---- output ----

    private fun renderUser(event: MetadataEvent): Map<String, Any?> {
        val parsed =
            try {
                CliJson.parse(event.content)
            } catch (_: Exception) {
                null
            }
        return mapOf(
            "event_id" to event.id,
            "pubkey" to event.pubKey,
            "created_at" to event.createdAt,
            "metadata" to (parsed ?: emptyMap<String, Any?>()),
        )
    }

    private fun renderNote(event: Event): Map<String, Any?> =
        mapOf(
            "event_id" to event.id,
            "author" to event.pubKey,
            "kind" to event.kind,
            "created_at" to event.createdAt,
            "content" to event.content,
        )

    /**
     * Pull the caller's own kind:10007 from the local store. Returns null
     * when amy has never observed one — caller falls back to
     * [com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList]
     * via [SearchActions.resolveSearchRelays].
     */
    private suspend fun loadOwnSearchList(ctx: Context): SearchRelayListEvent? =
        ctx.store
            .query<Event>(
                Filter(
                    authors = listOf(ctx.identity.pubKeyHex),
                    kinds = listOf(SearchRelayListEvent.KIND),
                    limit = 1,
                ),
            ).firstOrNull() as? SearchRelayListEvent

    /** Authors per filter: relays refuse longer lists. */
    private const val MAX_AUTHORS = 500

    /** Packs asked for: each holds many emojis, so far fewer than hits. */
    private const val PACKS = 100
}
