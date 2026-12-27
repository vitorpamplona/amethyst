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
import com.vitorpamplona.amethyst.commons.actions.notes.ExternalCommentTemplates
import com.vitorpamplona.amethyst.commons.actions.notes.PublicMessageTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLoader
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.loadHiddenUsers
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nipA4PublicMessages.tags.ReceiverTag

/**
 * `amy notes comment|comments SUBJECT …`: NIP-22 comments on something outside nostr (the app's
 * link, hashtag and place screens), and `amy notes message USER[,USER] TEXT`: a NIP-A4 public
 * message. Built by commons' [ExternalCommentTemplates] and [PublicMessageTemplates].
 */
object CommentCommands {
    const val COMMENT_USAGE = "notes comment '#TAG'|geo:HASH|URL|NIP73-ID TEXT|- [--file PATH] ${NotePostFlags.POST_USAGE} [--anonymous | --at WHEN] [--draft [--draft-tag TAG]] [--relay URL …]"
    const val COMMENTS_USAGE = "notes comments '#TAG'|geo:HASH|URL|NIP73-ID [--limit N] [--relay URL …]"
    const val MESSAGE_USAGE = "notes message USER[,USER] TEXT|- [--file PATH] ${NotePostFlags.POST_USAGE} [--anonymous | --at WHEN] [--draft [--draft-tag TAG]] [--relay URL …]"

    private const val SUBJECT_ERROR = "expected a web address, '#hashtag', geo:GEOHASH or another NIP-73 id (isbn:…, isan:…, doi:…, podcast:guid:…)"

    suspend fun comment(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positionalOrNull(0) ?: return Output.error("bad_args", COMMENT_USAGE)
        val subject = ExternalCommentTemplates.subject(input) ?: return Output.error("bad_args", SUBJECT_ERROR)
        return write(dataDir, args, COMMENT_USAGE, mapOf("subject" to subject.toScope())) { ctx, notes, flags, tagged, uploaded ->
            val extras = flags.extras(ctx, notes, tagged.message, uploaded)
            val notified = flags.audience(ctx, notes, null).orEmpty().map { it.toPTag() }
            ExternalCommentTemplates.comment(subject, tagged.message, (tagged.mentions + notified).distinctBy { it.pubKey }.ifEmpty { null }, extras)
        }
    }

    suspend fun message(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val to =
            args
                .positionalOrNull(0)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        if (to.isEmpty()) return Output.error("bad_args", MESSAGE_USAGE)
        return write(dataDir, args, MESSAGE_USAGE, emptyMap()) { ctx, notes, flags, tagged, uploaded ->
            val people = NoteDelivery.resolve(ctx, notes, to) + flags.audience(ctx, notes, null).orEmpty() + tagged.mentions.map { notes.user(it.pubKey) }
            val receivers = people.distinct().map { ReceiverTag(it.pubkeyHex, it.bestRelayHint()) }
            PublicMessageTemplates.message(receivers, tagged.message, flags.extras(ctx, notes, tagged.message, uploaded))
        }
    }

    private suspend fun write(
        dataDir: DataDir,
        args: Args,
        usage: String,
        fields: Map<String, Any?>,
        build: NoteDelivery.Builder,
    ): Int {
        val flags = NotePostFlags.parse(args, allowPoll = false)
        val delivery = NoteDelivery.parse(args)
        if (delivery.isPrivate) return Output.error("bad_args", "--private is for notes (`notes post --private`, `dm send`)")
        val text = ActionSupport.text(args, 1) ?: "".takeIf { !flags.attachments.isEmpty() } ?: return Output.error("bad_args", usage)
        if (text.isBlank() && flags.attachments.isEmpty()) return Output.error("bad_args", "the text must not be blank")
        val extraRelays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val template = delivery.compose(ctx, notes, flags, text, build)
            return delivery.send(ctx, notes, template, flags.pow, extraRelays, fields)
        }
    }

    /** What was said about SUBJECT, newest first, without who the account hides. */
    suspend fun comments(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positionalOrNull(0) ?: return Output.error("bad_args", COMMENTS_USAGE)
        val subject = ExternalCommentTemplates.subject(input) ?: return Output.error("bad_args", SUBJECT_ERROR)
        val limit = args.intFlag("limit", 50)
        require(limit > 0) { "--limit must be > 0" }
        val timeoutMs = args.timeoutMs(8)
        val chosen = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val access = NoteSupport.access(ctx)
            val relays = chosen.ifEmpty { ctx.outboxRelays() + ctx.bootstrapRelays() }
            if (relays.isEmpty()) return Output.error("no_relays", "no relays available; run `amy relay add` first")
            val filter = Filter(kinds = listOf(CommentEvent.KIND), tags = mapOf("I" to listOf(subject.toScope())), limit = limit)
            val notes = OneShotNoteCache(access, timeoutMs)
            val hidden = if (ctx.anonymous) null else loadHiddenUsers(access, notes, ctx.identity.pubKeyHex, ctx.signer.takeIf { it.isWriteable() }, timeoutMs)
            val events =
                NoteSupport
                    .read(ctx, filter, relays, timeoutMs)
                    .filter { hidden == null || notes.add(it)?.isHiddenFor(hidden) == false }
                    .sortedByDescending { it.createdAt }
            val render = ProfileLoader.renderContext(access, events.map { it.pubKey }, fetchMissing = false, timeoutMs = timeoutMs)
            Output.emit(
                mapOf(
                    "subject" to subject.toScope(),
                    "count" to events.size,
                    "comments" to events.map { NoteSupport.render(it, render, includeBody = false) },
                    "queried_relays" to relays.map { it.url },
                ),
            )
            return 0
        }
    }
}
