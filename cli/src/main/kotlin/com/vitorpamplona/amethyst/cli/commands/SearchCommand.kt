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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.SearchActions
import com.vitorpamplona.amethyst.commons.actions.SearchRanking
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NamedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLookup
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * `amy search <user|note|emoji|all> <query>` — NIP-50 full-text search across the
 * caller's configured search relays (kind:10007) or, when none is set,
 * Amethyst's curated default search-relay list. `--relay` asks others, `--local`
 * asks the store and nobody else.
 *
 *   * `search user <query>` finds people: the kind:0 events that match, best match
 *     first ([SearchRanking.profiles]).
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
 * instead of searched, as pasting it in the search screen does. One that holds a private key is
 * never sent.
 *
 * Output is the hit set deduped by event id, after the app's client-side pass
 * ([SearchActions.keep]: negated terms, `kind:reply`, `kind:media`) and without what the account
 * muted unless `--include-muted`. The hits are put in the order of `--sort` (best match first by
 * default, [SearchRanking]) as a whole and only then cut to `--limit`.
 */
object SearchCommand {
    private const val FLAGS = "[--limit N] [--timeout SECS] [--relay URL[,URL…]|--local] [--follows] [--include-muted]"

    val USAGE: String =
        """
        |Search (NIP-50):
        |  search user QUERY [--limit N]              search kind:0 profiles (default limit 50), the
        |                                              closest names first. An npub, nprofile, hex key
        |                                              or name@domain gives that person.
        |  search note QUERY [--limit N]              search event content, best match first
        |                    [--kind K[,K…]]           (the app's query syntax: from:, #tag,
        |                                              kind:, since:…; default every kind the
        |                                              app renders; --kinds is an alias)
        |  search emoji QUERY [--limit N]             single custom emojis (:shortcode:) in packs
        |  search all QUERY [--limit N]               people and notes in one answer
        |      user, note and all: [--sort relevance|newest|oldest]
        |      all of them: [--timeout SECS] [--relay URL[,URL…]] [--local] [--follows] [--include-muted]
        |                                              --local searches the event store only;
        |                                              --follows keeps people you follow; what you
        |                                              muted is left out (counted in `muted`)
        |      A QUERY that is only a code (npub, note, nevent, naddr, name@domain) is looked up.
        |
        |  Asks --relay, else your kind:10007 search-relay list, else Amethyst's defaults. A note
        |  query with from: asks the write relays of those authors that support search, and the
        |  others too unless every author has one. Relays that failed are in relay_errors; when
        |  none answered it fails with no_relay_served.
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
        val limit = args.intFlag("limit", 50, min = 1)
        val timeoutMs = args.timeoutMs(8)
        val local = args.bool("local")
        val follows = args.bool("follows")
        val includeMuted = args.bool("include-muted")
        val relays = RawEventSupport.relayFlag(args)

        init {
            require(query.isNotEmpty()) { "query must not be blank" }
            require(!local || relays.isEmpty()) { "--local asks no relay: drop --relay" }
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
        // `--kinds` is an older spelling of `--kind`.
        val kinds = if (notes) (args.kindListFlag("kind") + args.kindListFlag("kinds")).distinct().ifEmpty { null } else null
        val sort =
            when (val raw = args.flag("sort")) {
                null, "relevance" -> SearchSortOrder.RELEVANCE
                "newest" -> SearchSortOrder.NEWEST
                "oldest" -> SearchSortOrder.OLDEST
                else -> throw BadArgs("--sort expects relevance, newest or oldest, got '$raw'")
            }
        args.rejectUnknown()
        val code = Code.of(options.query, people)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val loader = SearchLoader(ctx)
            loader.refuseKeys(options.query)
            if (code is Code.Note) return lookUpNote(ctx, options, code.ref, people, notes)
            // Null for a name@domain nobody answers to, which is then searched for as text.
            val person = if (code is Code.Person) loader.personNamed(options.query) else null
            if (person != null && people) return lookUpPerson(ctx, options, person, notes)
            // In a note search a person is a `from:`: what they wrote.
            val byAuthor = person?.let { "from:${NPub.create(it.pubKey)}" }

            val resolved = AuthorNameRewrite.resolveAll(byAuthor ?: options.query) { name -> authorNamed(ctx, name) }
            if (notes && resolved.unresolved.isNotEmpty()) {
                val names = resolved.unresolved.joinToString(", ") { "${it.field.token}:${it.name}" }
                return Output.error("bad_args", "nobody known by $names; use an npub, name@domain or an alias (`amy search user NAME --local` lists stored profiles)")
            }
            val parsed = QueryParser.parse(resolved.text)
            val follows = if (options.follows) follows(ctx, options) ?: return Output.error("not_found", "you follow nobody, so --follows matches nothing") else null
            val userFilters = if (people) listOfNotNull(SearchActions.searchProfilesFilter(if (notes) parsed.nameSearchTerms() else options.query, loader.askFor(options.limit))) else emptyList()
            val noteFilters = if (notes) SearchActions.searchNotesFilters(parsed, kinds = kinds, limit = loader.askFor(options.limit)) else emptyList()
            if (notes && noteFilters.isEmpty()) return Output.error("bad_args", "query must not be blank or name nothing a relay can search")

            // Authors the query names win: `from:x --follows` asks about x, and only shows them if followed.
            fun List<Filter>.byFollows() = if (follows == null) this else flatMap { filter -> if (filter.authors != null) listOf(filter) else follows.chunked(MAX_AUTHORS).map { filter.copy(authors = it) } }

            val (hits, screen) =
                askScreened(ctx, options, userFilters.byFollows() + noteFilters.byFollows(), follows) {
                    // People are found where everybody is, not on the relays of one author.
                    (if (notes) loader.relaysFor(parsed, options.timeoutMs) else emptySet()) + (if (people) loader.searchRelays() else emptySet())
                } ?: return noRelays()

            val users = if (people) screen.shown(ordered(hits, if (notes) parsed.nameSearchTerms() else options.query, sort)).take(options.limit).map(::renderUser) else emptyList()
            val kept = SearchActions.keep(hits.events.filter { !people || it !is MetadataEvent }, parsed, kinds)
            val ranked = if (sort == SearchSortOrder.RELEVANCE) SearchRanking.notes(kept, parsed) else SearchPipeline.rank(kept, sort, parsed.text, { it })
            val found = if (notes) screen.shown(ranked).take(options.limit).map(::renderNote) else emptyList()

            return emit(
                hits,
                mapOf("query" to options.query) +
                    (if (resolved.text != options.query) mapOf("resolved_query" to resolved.text) else emptyMap()) +
                    hits.fields() +
                    when {
                        !notes -> mapOf("match_count" to users.size, "results" to users)
                        !people -> mapOf("match_count" to found.size, "results" to found)
                        else -> mapOf("match_count" to users.size + found.size, "users" to users, "notes" to found)
                    } + screen.fields(),
            )
        }
    }

    /** The newest profile of each person in [hits]: relays may hold different revisions. */
    private fun ordered(
        hits: Hits,
        query: String,
        sort: SearchSortOrder,
    ): List<MetadataEvent> {
        val ranked = SearchRanking.profiles(hits.byRelay, query)
        return when (sort) {
            SearchSortOrder.NEWEST -> ranked.sortedByDescending { it.createdAt }
            SearchSortOrder.OLDEST -> ranked.sortedBy { it.createdAt }
            else -> ranked
        }
    }

    private fun noRelays(): Int = Output.error("no_relays", "no search relays available (no kind:10007 and no default); pass --relay")

    private suspend fun searchEmojis(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val options = Options(args)
        args.rejectUnknown()
        val terms = EmojiSearch.terms(QueryParser.parse(options.query))
        if (terms.isEmpty) return Output.error("bad_args", "search emoji needs a piece of a shortcode")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val loader = SearchLoader(ctx)
            loader.refuseKeys(options.query)
            val follows = if (options.follows) follows(ctx, options) ?: return Output.error("not_found", "you follow nobody, so --follows matches nothing") else null
            val filter = Filter(kinds = listOf(EmojiPackEvent.KIND), search = options.query.trim(':'), limit = PACKS)
            val (hits, screen) = askScreened(ctx, options, listOf(filter), follows, loader::searchRelays) ?: return noRelays()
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
            return emit(hits, mapOf("query" to options.query) + hits.fields() + mapOf("packs" to packs.size, "match_count" to found.size, "results" to found) + screen.fields())
        }
    }

    // ---- where the hits come from ----

    private class Hits(
        /** What each relay sent, in its own order: an event several of them hold is there for each. */
        val byRelay: List<Pair<NormalizedRelayUrl, Event>>,
        val relays: Set<NormalizedRelayUrl>,
        val refused: Map<NormalizedRelayUrl, RelayError>,
        val outcomes: RelayOutcomes,
        val source: String,
    ) {
        val events: List<Event> = byRelay.map { it.second }.distinctBy { it.id }

        fun fields(): Map<String, Any?> = mapOf("source" to source, "queried_relays" to relays.map { it.url })
    }

    private fun emit(
        hits: Hits,
        result: Map<String, Any?>,
    ): Int = emitWithRelayErrors(result, hits.outcomes.asked + hits.refused.keys, hits.outcomes.errors + hits.refused, served = hits.events.isNotEmpty())

    /** [filters] over the store (`--local`) or `--relay`, else [relays]; null when there is no relay to ask. */
    private suspend fun ask(
        ctx: Context,
        options: Options,
        filters: List<Filter>,
        relays: suspend () -> Set<NormalizedRelayUrl>,
    ): Hits? {
        if (options.local) return Hits(ctx.store.query<Event>(filters).map { STORE to it }, emptySet(), emptyMap(), RelayOutcomes(), "cache")
        val targets = QueryTargets.of(ctx, options.relays, relays)
        if (targets.all.isEmpty()) return null
        val outcomes = RelayOutcomes()
        if (targets.relays.isEmpty()) return Hits(emptyList(), emptySet(), targets.refused, outcomes, "relays")
        val result = ctx.drainResult(targets.relays.associateWith { filters }, options.timeoutMs)
        outcomes.record(targets.relays, result)
        return Hits(result.events, targets.relays, targets.refused, outcomes, "relays")
    }

    /** [ask], with the account's mutes asked for beside the search rather than after it. */
    private suspend fun askScreened(
        ctx: Context,
        options: Options,
        filters: List<Filter>,
        follows: Set<HexKey>?,
        relays: suspend () -> Set<NormalizedRelayUrl>,
    ): Pair<Hits, Screen>? =
        coroutineScope {
            val applies = !ctx.anonymous && !options.includeMuted
            val access = access(ctx, options)
            val notes = OneShotNoteCache(access)
            val mutes = if (applies) async { loadHiddenUsers(access, notes, ctx.identity.pubKeyHex, ctx.signer.takeIf { it.isWriteable() }, options.timeoutMs) } else null
            val hits = ask(ctx, options, filters, relays)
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
    private suspend fun authorNamed(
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
        /** A key, or a `name@domain`. */
        object Person : Code()

        class Note(
            val ref: EventRef,
        ) : Code()

        companion object {
            /** [people]: whether people are looked for, so that 64 hex is somebody's key. */
            fun of(
                query: String,
                people: Boolean,
            ): Code? {
                val nip19 = wholeInputNip19(query)
                if (nip19 != null) {
                    require(Nip19Parser.uriToRoute(nip19)?.entity !is NSec) { "that is a private key (nsec); it was not sent anywhere" }
                    if (decodePublicKeyOnlyAsHexOrNull(nip19) != null) return Person
                    return Note(EventRef.parse(nip19))
                }
                if (people && UserInput.keyOrNull(query) != null) return Person
                val address = query.none { it.isWhitespace() || it == ':' } && query.count { it == '@' } == 1 && query.indexOf('@') > 0 && '.' in query.substringAfter('@')
                return if (address) Person else null
            }
        }
    }

    private suspend fun lookUpPerson(
        ctx: Context,
        options: Options,
        person: NamedUser,
        notes: Boolean,
    ): Int {
        val outcomes = RelayOutcomes()
        val profile = if (options.local) ctx.profileOf(person.pubKey) else ProfileLookup.find(NoteSupport.access(ctx, outcomes::record), person, options.timeoutMs, options.relays).event
        val users = listOfNotNull(profile).map(::renderUser)
        val result = mapOf("query" to options.query, "direct" to true, "queried_relays" to outcomes.asked.map { it.url }, "match_count" to users.size)
        return emitWithRelayErrors(result + if (notes) mapOf("users" to users, "notes" to emptyList<Any>()) else mapOf("results" to users), outcomes.asked, outcomes.errors, served = profile != null)
    }

    private suspend fun lookUpNote(
        ctx: Context,
        options: Options,
        ref: EventRef,
        people: Boolean,
        notes: Boolean,
    ): Int {
        if (!notes) return Output.error("bad_args", "that code names an event, not a person: use `amy search note` or `amy fetch`")
        val events =
            if (options.local) {
                ctx.store.query<Event>(ref.filter).take(1)
            } else {
                listOfNotNull(PrivateNotes.locatePublic(ctx, ref, refresh = false, options.timeoutMs, only = options.relays)?.event)
            }
        val found = events.map(::renderNote)
        Output.emit(mapOf("query" to options.query, "direct" to true, "match_count" to found.size) + if (people) mapOf("users" to emptyList<Any>(), "notes" to found) else mapOf("results" to found))
        return 0
    }

    // ---- output ----

    private fun renderUser(event: MetadataEvent): Map<String, Any?> =
        mapOf(
            "event_id" to event.id,
            "pubkey" to event.pubKey,
            "created_at" to event.createdAt,
            "metadata" to (CliJson.parseOrNull(event.content) ?: emptyMap<String, Any?>()),
        )

    private fun renderNote(event: Event): Map<String, Any?> =
        mapOf(
            "event_id" to event.id,
            "author" to event.pubKey,
            "kind" to event.kind,
            "created_at" to event.createdAt,
            "content" to event.content,
        )

    /** Under `--local`, where a hit came from: the store ranks its hits as a relay does. */
    private val STORE = NormalizedRelayUrl("local")

    /** Authors per filter: relays refuse longer lists. */
    private const val MAX_AUTHORS = 500

    /** Packs asked for: each holds many emojis, so far fewer than hits. */
    private const val PACKS = 100
}
