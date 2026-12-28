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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip22Comments.CommentEvent

/**
 * The issue, patch, pull request or comment a verb is about, as the user names it: a note, nevent or
 * 64-hex id, or the first characters of one ([MIN_PREFIX] or more, as the lists print them in
 * `short_id`). A relay can't look up a prefix, so it is matched here against the repository's items:
 * the one `--repo-addr` or the checkout names, asked for on its relays now, else whatever is stored.
 * A full id is looked for on that repository's relays too, when the usual ones don't have it.
 */
class GitItemRef private constructor(
    val text: String,
    private val id: HexKey?,
    /** The relays a nevent says it is on. */
    val hints: Set<NormalizedRelayUrl>,
    private val author: HexKey?,
    private val repository: GitRepoArg?,
) {
    /** The event, or a `not_found`, `ambiguous` or `timeout` failure. */
    suspend fun fetch(
        ctx: Context,
        args: Args,
    ): Event {
        if (id != null) {
            return GitSupport.fetchEvent(ctx, id, args, hints, author)
                ?: repository?.let { GitSupport.fetchEvent(ctx, id, args, GitSupport.load(ctx, it.resolve(ctx), args).relays) }
                ?: throw GitFailure("not_found", "no event found for $text" + (if (repository == null) ": name its repository with --repo-addr to ask there" else ""))
        }
        val prefix = text.trim().lowercase()
        if (repository == null) return only(prefix, ctx.store.query<Event>(Filter(kinds = GitAuthority.ITEM_KINDS)))
        val repo = GitSupport.load(ctx, repository.resolve(ctx), args)
        // From the relays, never the store alone: one that lacks a second match would make this one look unique.
        val found = GitItems.fetch(ctx, repo, GitAuthority.ITEM_KINDS, GitItems.SCAN_LIMIT)
        if (!found.served) throw GitFailure("timeout", "no relay of the repository answered, so '$prefix' can't be matched: pass the full id")
        return only(prefix, found.items)
    }

    /** [fetch] for a comment of [item]'s discussion. */
    suspend fun fetchComment(
        ctx: Context,
        args: Args,
        item: Event,
    ): CommentEvent {
        val event =
            if (id != null) {
                // A comment lives where its thread does, which may be none of the usual relays.
                val there = GitSupport.repositoryFor(ctx, item, args)?.relays.orEmpty()
                GitSupport.fetchEvent(ctx, id, args, hints + there, author) ?: throw GitFailure("not_found", "no comment (kind 1111) found for $text")
            } else {
                val filter = Filter(kinds = listOf(CommentEvent.KIND), tags = mapOf("E" to listOf(item.id)))
                val relays = GitSupport.repositoryFor(ctx, item, args)?.relays ?: RawEventSupport.queryTargets(ctx, args)
                val result = ctx.drainResult(relays.associateWith { listOf(filter) }, GitSupport.RELAY_IDLE_MS)
                if (!result.anyRelayServed) throw GitFailure("timeout", "no relay of the repository answered, so '$text' can't be matched: pass the full id")
                only(text.trim().lowercase(), result.events.map { it.second })
            }
        return event as? CommentEvent ?: throw GitFailure("not_found", "no comment (kind 1111) found for $text")
    }

    private fun only(
        prefix: String,
        items: Collection<Event>,
    ): Event {
        val matches = items.filter { it.id.startsWith(prefix) }.distinctBy { it.id }
        if (matches.size > 1) {
            throw GitFailure(
                "ambiguous",
                "'$prefix' starts ${matches.size} ids: write more of it",
                mapOf("candidates" to matches.take(MAX_CANDIDATES).map { mapOf("event_id" to it.id, "kind" to it.kind, "subject" to GitItemTitles.originalTitleOf(it)) }),
            )
        }
        return matches.singleOrNull()
            ?: throw GitFailure("not_found", "no id starts with '$prefix' " + (if (repository == null) "in the local store: name the repository with --repo-addr" else "in ${repository.text}"))
    }

    companion object {
        const val MIN_PREFIX = 4
        private const val MAX_CANDIDATES = 20
        private val PREFIX = Regex("^[0-9a-fA-F]{$MIN_PREFIX,63}$")
        private const val EXPECTED = "a note/nevent/64-hex id, or the first $MIN_PREFIX or more characters of one"

        /** [text] as a reference; reads `--repo-addr` and `--repo`, which name its repository. */
        fun of(
            args: Args,
            text: String,
        ): GitItemRef {
            val short = PREFIX.matches(text.trim())
            val repository = GitRepoArg.optional(args)
            if (short) return GitItemRef(text, null, emptySet(), null, repository)
            // A 64-hex id, a note or a nevent; an naddr names no item.
            val id = GitSupport.resolveEventId(text) ?: throw BadArgs("expected $EXPECTED, got '$text'")
            val ref = runCatching { EventRef.parse(text) }.getOrNull()
            return GitItemRef(text, id, ref?.hints.orEmpty(), ref?.author, repository)
        }
    }
}
