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
import com.vitorpamplona.amethyst.cli.commands.lists.ListSupport
import com.vitorpamplona.amethyst.commons.feeds.custom.FeedBuilderState
import com.vitorpamplona.amethyst.commons.feeds.custom.FeedDefinition
import com.vitorpamplona.amethyst.commons.feeds.custom.FeedSource
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

/**
 * `amy feed …` — the custom feeds of the app's Home menu: named filters kept in the account's synced
 * settings (the NIP-78 blob). An edit goes through the form's own [FeedBuilderState], on top of the
 * newest settings from the outbox, as `amy settings set` does. Reading one is `amy notes feed`'s job.
 */
object CustomFeedCommand {
    val USAGE: String =
        """
        |amy feed — your custom feeds (synced settings; the apps list them in the Home menu)
        |
        |  feed list
        |  feed show FEED
        |  feed create NAME [filters]
        |  feed edit FEED [--name NAME] [filters]      a filter you name is replaced, an empty value clears it
        |  feed delete FEED --yes
        |
        |filters: --hashtag T[,T]  --author USER[,USER]  --relay URL[,URL]   (at least one; all must match)
        |         --kind N[,N]  --exclude-author USER[,USER]  --exclude-word W[,W]  --emoji E
        |FEED is a feed's id or name. Every verb takes --timeout SECS (default 8).
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "feed",
            tail,
            "feed <list|show|create|edit|delete>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "create" to { rest -> create(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "delete" to { rest -> delete(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 0)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            val fresh = refresh(ctx, timeoutMs)
            val feeds =
                ctx
                    .account()
                    .settings.customFeeds.value
            Output.emit(mapOf("count" to feeds.size, "feeds" to feeds.map { fields(it) }, "refreshed" to fresh))
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, "FEED")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return ListSupport.reading(dataDir) { ctx ->
            refresh(ctx, timeoutMs)
            Output.emit(fields(find(ctx, ref)))
            0
        }
    }

    /** Whether the settings shown are the newest: a list that no relay confirmed is still the last one known. */
    private suspend fun refresh(
        ctx: Context,
        timeoutMs: Long,
    ): Boolean {
        val account = ctx.account()
        val (fetched, newest) = AccountSync.readSyncedSettings(ctx, account, timeoutMs)
        return fetched.anyRelayServed && (newest == null || AccountSync.awaitApplied(account, newest, timeoutMs))
    }

    private suspend fun find(
        ctx: Context,
        ref: String,
    ): FeedDefinition {
        val feeds =
            ctx
                .account()
                .settings.customFeeds.value
        feeds.firstOrNull { it.id == ref }?.let { return it }
        val named = feeds.filter { it.name.trim().equals(ref.trim(), ignoreCase = true) }
        require(named.size < 2) { "you have ${named.size} feeds named '$ref'; name one by its id: ${named.joinToString(", ") { it.id }}" }
        return named.firstOrNull() ?: throw ListSupport.notFound("you have no custom feed $ref")
    }

    private fun fields(feed: FeedDefinition): Map<String, Any?> {
        val base = mapOf("id" to feed.id, "name" to feed.name, "emoji" to feed.emoji.ifBlank { null }, "created_at" to feed.createdAt)
        val source = feed.source
        return base +
            when (source) {
                is FeedSource.Filter -> {
                    mapOf(
                        "source" to "filter",
                        "hashtags" to source.hashtags,
                        "authors" to source.authors,
                        "relays" to source.relays,
                        "kinds" to source.kinds,
                        "exclude_authors" to source.excludeAuthors,
                        "exclude_words" to source.excludeKeywords,
                    )
                }

                is FeedSource.PeopleList -> {
                    mapOf("source" to "people_list", "address" to "${source.kind}:${source.pubkey}:${source.dTag}")
                }

                is FeedSource.InterestSet -> {
                    mapOf("source" to "interest_set", "address" to "${source.kind}:${source.pubkey}:${source.dTag}")
                }

                is FeedSource.DVM -> {
                    mapOf("source" to "dvm", "address" to "${source.kind}:${source.pubkey}:${source.dTag}")
                }

                is FeedSource.SingleRelay -> {
                    mapOf("source" to "relay", "relays" to listOf(source.url))
                }

                FeedSource.Global -> {
                    mapOf("source" to "global")
                }

                FeedSource.Following -> {
                    mapOf("source" to "following")
                }
            }
    }

    /** The filter flags as typed: null when not given, empty to clear. */
    private class Filters(
        val hashtags: List<String>?,
        val authors: List<String>?,
        val relays: List<String>?,
        val kinds: List<Int>?,
        val excludeAuthors: List<String>?,
        val excludeWords: List<String>?,
        val emoji: String?,
    ) {
        fun isEmpty() = listOf(hashtags, authors, relays, kinds, excludeAuthors, excludeWords, emoji).all { it == null }

        suspend fun applyTo(
            state: FeedBuilderState,
            ctx: Context,
        ) {
            state.replaceFilters(
                hashtags = hashtags,
                authors = authors?.map { ctx.requireUserHex(it) },
                relays = relays,
                kinds = kinds,
                excludeAuthors = excludeAuthors?.map { ctx.requireUserHex(it) },
                excludeKeywords = excludeWords,
            )
            emoji?.let { state.emoji = it.trim() }
        }
    }

    private fun filters(args: Args): Filters {
        fun values(flag: String): List<String>? =
            args
                .flag(flag)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
        return Filters(
            hashtags = values("hashtag")?.map { it.removePrefix("#").lowercase() }?.filter { it.isNotEmpty() },
            authors = values("author"),
            relays = values("relay")?.map { url -> requireNotNull(RelayUrlNormalizer.normalizeOrNull(url)) { "not a relay url: $url" }.url },
            kinds = values("kind")?.map { raw -> requireNotNull(raw.toIntOrNull()?.takeIf { it in 0..65535 }) { "not a kind: $raw" } },
            excludeAuthors = values("exclude-author"),
            excludeWords = values("exclude-word"),
            emoji = args.flag("emoji"),
        )
    }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val name = args.positional(0, "NAME")
        val filters = filters(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(name.isNotBlank()) { "the name cannot be blank" }
        require(listOf(filters.hashtags, filters.authors, filters.relays).any { !it.isNullOrEmpty() }) { "a feed needs --hashtag, --author or --relay" }
        return save(dataDir, timeoutMs) { ctx, feeds ->
            val state = FeedBuilderState()
            state.name = name.trim()
            filters.applyTo(state, ctx)
            val feed = state.toDefinition()
            Change(feeds + feed, feed)
        }
    }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, "FEED")
        val name = args.flag("name")
        val filters = filters(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        require(name != null || !filters.isEmpty()) { "feed edit needs --name or a filter" }
        require(name == null || name.isNotBlank()) { "--name cannot be blank" }
        return save(dataDir, timeoutMs) { ctx, feeds ->
            val current = find(ctx, ref)
            require(current.source is FeedSource.Filter) { "'${current.name}' is not made of filters, so it can only be deleted" }
            val state = FeedBuilderState(current)
            name?.let { state.name = it.trim() }
            filters.applyTo(state, ctx)
            require(state.isValid) { "a feed needs --hashtag, --author or --relay" }
            val edited = state.toDefinition()
            val same = edited.copy(pinned = current.pinned, pinOrder = current.pinOrder, createdAt = current.createdAt) == current
            Change(if (same) feeds else feeds.map { if (it.id == current.id) edited else it }, if (same) current else edited)
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val ref = args.positional(0, "FEED")
        val yes = args.bool("yes")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "feed delete removes the feed on every device; pass --yes")
        return save(dataDir, timeoutMs) { ctx, feeds ->
            val feed = find(ctx, ref)
            Change(feeds.filterNot { it.id == feed.id }, feed)
        }
    }

    private class Change(
        val feeds: List<FeedDefinition>,
        val feed: FeedDefinition,
    )

    /** Changes the feeds on top of the newest synced settings and publishes them. */
    private suspend fun save(
        dataDir: DataDir,
        timeoutMs: Long,
        change: suspend (Context, List<FeedDefinition>) -> Change,
    ): Int =
        ListSupport.editing(dataDir) { ctx ->
            val account = ctx.account()
            val (fetched, newest) = AccountSync.readSyncedSettings(ctx, account, timeoutMs)
            if (!fetched.anyRelayServed) return@editing Output.error("no_relays", "none of your outbox relays answered; the synced settings were not changed")
            if (newest != null && !AccountSync.awaitApplied(account, newest, timeoutMs)) {
                return@editing Output.error("not_applied", "could not read your synced settings (${newest.id}); nothing was changed")
            }
            val before = account.settings.customFeeds.value
            val next = change(ctx, before)
            val fields = fields(next.feed) + mapOf("based_on" to newest?.id)
            if (next.feeds == before) {
                Output.emit(fields + mapOf("changed" to false, "event_id" to newest?.id))
                return@editing 0
            }
            // Not saveCustomFeed: that queues the app's own delayed publish, and this one publishes here.
            account.settings.customFeeds.value = next.feeds
            val signed = account.appSpecific.saveNewAppSpecificData()
            RawEventSupport.publishAndEmit(ctx, signed, ctx.outboxRelays(), fields + ("changed" to true)) {
                ctx.graph.platform.saveAccountSettings(account.settings)
                emptyMap()
            }
        }
}
