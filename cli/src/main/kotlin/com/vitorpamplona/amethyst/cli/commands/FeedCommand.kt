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
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.HomeFeedLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.rendering.EventRendererRegistry
import com.vitorpamplona.amethyst.commons.rendering.json.JsonEventFormatter
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtagAlts
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent

/**
 * `amy feed [--author USER] [--following] [--hashtag TAG] [--limit N] [--since TS] [--until TS]`
 *
 * Read-side counterpart to `amy post`. Four modes selected by flags:
 *
 *  - default: kind:1 by the current account.
 *  - `--author USER`: kind:1 by the given user (npub/nprofile/64-hex/NIP-05).
 *  - `--following`: the app's Home over the loaded account's All Follows
 *    ([HomeFeedLoader] over `Account.allFollows` and `Account.hiddenUsers`): each follow
 *    asked on their own write relays with Home's filters, followed hashtags, geohashes
 *    and communities too, Home's "New threads" as `notes` and its replies as
 *    `conversations`, without what the account hides.
 *  - `--hashtag TAG`: kind:1 carrying the `t` tag TAG, from anyone the mute and
 *    block lists do not hide.
 *
 * Events are deduplicated by id, sorted newest-first, and capped at `--limit`
 * (default 50). The output is a JSON object with a `notes` array of
 * `{event_id, author, created_at, content, tags}` plus the shared renderer's
 * fields (`author_name`, `reply_to`, `root`, `mentions`, `quotes`, `hashtags`,
 * `media`, `content_warning`).
 */
object FeedCommand {
    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val author = args.flag("author")
        val following = args.bool("following")
        val hashtag =
            args
                .flag("hashtag")
                ?.removePrefix("#")
                ?.trim()
        if (listOf(author != null, following, hashtag != null).count { it } > 1) {
            return Output.error("bad_args", "feed: pass at most one of --author, --following, --hashtag")
        }
        if (hashtag != null && hashtag.isEmpty()) return Output.error("bad_args", "feed: --hashtag must not be empty")
        val limit = args.intFlag("limit", 50)
        if (limit <= 0) return Output.error("bad_args", "feed: --limit must be > 0")
        val since = args.flag("since")?.toLongOrNull()
        val until = args.flag("until")?.toLongOrNull()
        val timeoutSecs = args.longFlag("timeout", 8L)
        args.rejectUnknown()

        // Read-only: runs anonymously when there is no account. `--author` /
        // `--following` still work; the bare "self" feed just has no self to
        // resolve without an account.
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()

            // An account's Home is the account's: everything it follows, under what it hides.
            if (following && !ctx.anonymous) return accountHome(ctx, limit, since, until, timeoutSecs)

            val (authors, mode) =
                when {
                    hashtag != null -> emptyList<HexKey>() to "hashtag"
                    following -> resolveFollowing(ctx, timeoutSecs * 1000) to "following"
                    author != null -> listOf(ctx.requireUserHex(author)) to "author"
                    else -> listOf(ctx.identity.pubKeyHex) to "self"
                }

            if (authors.isEmpty() && hashtag == null) {
                Output.emit(
                    mapOf(
                        "mode" to mode,
                        "authors" to emptyList<String>(),
                        "notes" to emptyList<Any>(),
                    ),
                )
                return 0
            }

            val signer = ctx.signer.takeIf { !ctx.anonymous && it.isWriteable() }
            if (following) return home(ctx, authors.toSet(), signer, limit, since, until, timeoutSecs)

            val relays = relaysForReadingFeed(ctx, mode)
            if (relays.isEmpty()) {
                return Output.error("no_relays", "no relays available; run `amy relay add` first")
            }

            val filter =
                Filter(
                    kinds = listOf(TextNoteEvent.KIND),
                    authors = authors.ifEmpty { null },
                    // The app's case variants (as typed, lower, upper, Title): `t` values are
                    // case-sensitive on relays and clients tag as the user typed.
                    tags = hashtag?.let { mapOf("t" to hashtagAlts(it).sorted()) },
                    since = since,
                    until = until,
                    // Ask for some headroom over the requested limit because
                    // each relay applies the cap independently and we then
                    // merge + dedup across the union.
                    limit = (limit * 2).coerceAtMost(500),
                )
            val filterMap = relays.associateWith { listOf(filter) }
            val received = ctx.drain(filterMap, timeoutSecs * 1000)

            val authorSet = authors.toSet()
            // A hashtag feed is anyone's: it hides who the user's mute and block lists hide, as
            // the app's hashtag screen does.
            val hidden = if (hashtag != null && !ctx.anonymous) HomeFeedLoader(NoteSupport.access(ctx), timeoutSecs * 1000).hiddenUsers(ctx.identity.pubKeyHex, signer) else null
            val events =
                received
                    .asSequence()
                    .map { it.second }
                    .filter { filter.match(it) }
                    .filter { hashtag != null || it.pubKey in authorSet }
                    .filter { hidden == null || (it.pubKey !in hidden.hiddenUsers && it.pubKey !in hidden.spammers) }
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt }
                    .take(limit)
                    .toList()

            val notes = render(ctx, events, timeoutSecs)
            Output.emit(
                mapOf(
                    "mode" to mode,
                    "authors" to authors,
                    "hashtag" to hashtag,
                    "queried_relays" to relays.map { it.url },
                    "count" to notes.size,
                    "notes" to notes,
                ),
            )
            return 0
        }
    }

    /**
     * `--following` for an account: the app's Home over the loaded [com.vitorpamplona.amethyst.commons.model.Account]'s
     * own states, as its All Follows feed reads them. `Account.allFollows` (the kind 3 list, follow
     * sets, starter packs, followed hashtags, geohashes and communities), `Account.hiddenUsers`
     * (the mute and block lists, the subscribed mute sets' words, the synced hashtag limit), its
     * blocked and proxy relays; [AccountSync.refreshHomeLists] brings those lists in first.
     */
    private suspend fun accountHome(
        ctx: Context,
        limit: Int,
        since: Long?,
        until: Long?,
        timeoutSecs: Long,
    ): Int {
        val account = ctx.account()
        AccountSync.refreshHomeLists(ctx, account, timeoutSecs * 1000)
        val follows = account.allFollows.flow.settled()
        val hidden = account.hiddenUsers.flow.settled()
        val loader = HomeFeedLoader(NoteSupport.access(ctx), timeoutSecs * 1000)
        val feed =
            loader.load(
                follows,
                hidden,
                limit,
                since,
                until,
                blockedRelays = account.blockedRelayList.flow.value,
                proxyRelays = account.proxyRelayList.flow.value,
            )
        val threads = render(ctx, feed.threads.mapNotNull { it.event }, timeoutSecs)
        Output.emit(
            mapOf(
                "mode" to "following",
                "authors" to follows.authors.sorted(),
                "followed_hashtags" to follows.hashtags.sorted(),
                "followed_geohashes" to follows.geotags.sorted(),
                "followed_communities" to follows.communities.sorted(),
                "hashtag" to null,
                "queried_relays" to feed.queriedRelays.map { it.url },
                "count" to threads.size,
                "notes" to threads,
                "conversations" to render(ctx, feed.conversations.mapNotNull { it.event }, timeoutSecs),
                "hidden_users" to hidden.hiddenUsers.size,
                "hidden_words" to hidden.hiddenWords.size,
                "subscribed_words" to hidden.listWords.size,
                "max_hashtags" to hidden.maxHashtagLimit,
            ),
        )
        return 0
    }

    /**
     * `--following` without an account: the app's Home, run by [HomeFeedLoader] (the outbox model,
     * Home's filters, the mute and block lists) over [follows]. `notes` is the "New threads" tab,
     * `conversations` the replies.
     */
    private suspend fun home(
        ctx: Context,
        follows: Set<HexKey>,
        signer: NostrSigner?,
        limit: Int,
        since: Long?,
        until: Long?,
        timeoutSecs: Long,
    ): Int {
        val loader = HomeFeedLoader(NoteSupport.access(ctx), timeoutSecs * 1000)
        val hidden = loader.hiddenUsers(ctx.identity.pubKeyHex, signer)
        val feed = loader.load(follows, hidden, limit, since, until)
        val threads = render(ctx, feed.threads.mapNotNull { it.event }, timeoutSecs)
        Output.emit(
            mapOf(
                "mode" to "following",
                "authors" to follows.toList(),
                "hashtag" to null,
                "queried_relays" to feed.queriedRelays.map { it.url },
                "count" to threads.size,
                "notes" to threads,
                "conversations" to render(ctx, feed.conversations.mapNotNull { it.event }, timeoutSecs),
                "hidden_users" to hidden.hiddenUsers.size,
            ),
        )
        return 0
    }

    /** One row per event, as every feed verb prints them. */
    internal suspend fun render(
        ctx: Context,
        events: List<Event>,
        timeoutSecs: Long,
    ): List<Map<String, Any?>> {
        // Cache-only profiles: a feed stays one relay round-trip.
        val renderCtx = ProfileLoader.renderContext(NoteSupport.access(ctx), events.map { it.pubKey }, fetchMissing = false, timeoutMs = timeoutSecs * 1000)
        return events.map { ev ->
            val rendered = EventRendererRegistry.render(ev, renderCtx)
            mapOf(
                "event_id" to ev.id,
                "kind" to ev.kind,
                "author" to ev.pubKey,
                "created_at" to ev.createdAt,
                "content" to ev.content,
                "tags" to ev.tags.map { it.toList() },
                "author_name" to (rendered.author.displayName ?: rendered.author.name),
                "reply_to" to rendered.replyTo?.let(JsonEventFormatter::ref),
                "root" to rendered.root?.let(JsonEventFormatter::ref),
                "mentions" to rendered.mentions,
                "quotes" to rendered.quotes.map(JsonEventFormatter::ref),
                "hashtags" to rendered.hashtags,
                "media" to rendered.media.map(JsonEventFormatter::media),
                "content_warning" to rendered.contentWarning,
            )
        }
    }

    /**
     * Read-side relay strategy: own / following feeds use our outbox set
     * (where we expect our follows to also publish, in NIP-65 spirit). For
     * an arbitrary `--author` we have no idea where they publish, so we
     * widen to the bootstrap union.
     */
    private suspend fun relaysForReadingFeed(
        ctx: Context,
        mode: String,
    ): Set<NormalizedRelayUrl> =
        when (mode) {
            "author", "hashtag" -> ctx.bootstrapRelays()
            else -> ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() }
        }

    private suspend fun resolveFollowing(
        ctx: Context,
        timeoutMs: Long,
    ): List<HexKey> {
        // Cache-first: contact lists are kind:3 (replaceable). If we've
        // ever seen ours, the local store has it already and reading is
        // a slot lookup — no relay round-trip.
        ctx.contactsOf(ctx.identity.pubKeyHex)?.let {
            return it.verifiedFollowKeySet().toList()
        }

        val relays = ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() }
        if (relays.isEmpty()) return emptyList()
        val filter =
            Filter(
                kinds = listOf(ContactListEvent.KIND),
                authors = listOf(ctx.identity.pubKeyHex),
                limit = 1,
            )
        val filterMap = relays.associateWith { listOf(filter) }
        val received = ctx.drain(filterMap, timeoutMs)
        val latest =
            received
                .mapNotNull { (_, ev) -> ev as? ContactListEvent }
                .filter { it.pubKey == ctx.identity.pubKeyHex }
                .maxByOrNull { it.createdAt }
        return latest?.verifiedFollowKeySet()?.toList() ?: emptyList()
    }
}
