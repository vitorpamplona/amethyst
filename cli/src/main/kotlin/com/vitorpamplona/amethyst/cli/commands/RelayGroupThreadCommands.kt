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
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.forum.ForumCommentEvent
import com.vitorpamplona.quartz.buzz.forum.ForumPostEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nip7DThreads.ThreadEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** A relay group's Threads tab: starting a kind-11 thread and listing them. */
internal object RelayGroupThreadCommands {
    /**
     * `relaygroup thread RELAY GID TEXT --title T`: what the note composer posts from a group's
     * Threads tab ([NotePostOptions.groupThreadId]), to the group's relay only.
     */
    suspend fun thread(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup thread RELAY GROUP_ID TEXT --title T [--cw REASON] [--expiration TS] [--geohash G] [--imeta 'URL k=v …|…'] [--pow BITS [--pow-timeout S]]"
        val groupId = RelayGroupSupport.groupId(args, usage)
        val text = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val title = args.flag("title")?.trim()
        if (title.isNullOrEmpty()) return Output.error("bad_args", "a thread needs --title")
        val warning = args.flag("cw")
        val expiration = args.flag("expiration")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--expiration must be a unix time") }
        val geohash = args.flag("geohash")?.let { RelayGroupSupport.geohashes(it).firstOrNull() }
        val attachments = ChatSupport.attachments(args)
        val pow = NotePostFlags.parsePow(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(3)
        val body = ChatSupport.withAttachmentUrls(text, attachments)
        if (body.isBlank()) return Output.error("bad_args", "thread text must not be blank")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (RelayGroupSupport.isBuzz(ctx, groupId.relayUrl)) return@use Output.error("bad_args", "Buzz keeps its threads in forum channels: use `amy buzz forum post`")
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            notes.tag(body)
            val emojis = ChatSupport.selectedEmojis(ctx, timeoutMs)
            val template =
                NotePostBuilder(notes.cache, emojiTags = { customEmojiTagsIn(it, emojis) }).build(
                    NotePostOptions(
                        message = body,
                        subject = title,
                        geohash = geohash,
                        contentWarning = warning,
                        expiration = expiration,
                        attachments = attachments,
                        groupThreadId = groupId.id,
                    ),
                ) ?: return@use Output.error("runtime", "could not build the thread")
            val signed = ChatSupport.signMined(ctx, template, pow) ?: return@use 124
            val ack = ctx.publish(signed, setOf(groupId.relayUrl))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return@use it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "group_id" to groupId.id,
                    "relay" to groupId.relayUrl.url,
                    "title" to title,
                    "tags" to signed.tags.map { it.toList() },
                ) + RawEventSupport.ackFields(ack),
            )
            0
        }
    }

    /** `relaygroup threads RELAY GID`: the group's threads, newest first, each with how many answers and reactions it has. */
    suspend fun threads(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val groupId = RelayGroupSupport.groupId(args, "relaygroup threads RELAY GROUP_ID [--limit N] [--until TS] [--timeout S]")
        val limit = args.intFlag("limit", 50)
        if (limit < 1) return Output.error("bad_args", "--limit must be positive")
        val until = args.flag("until")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--until must be a unix time") }
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            RelayGroupSupport.isBuzz(ctx, groupId.relayUrl)
            val relay = groupId.relayUrl
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val inGroup = mapOf(GroupIdTag.TAG_NAME to listOf(groupId.id))
            // The app's thread filter mixes threads and answers under one limit; here the limit counts threads.
            val roots = Filter(kinds = listOf(ThreadEvent.KIND, ForumPostEvent.KIND), tags = inGroup, until = until ?: (TimeUtils.now() + 1), limit = limit)
            val result = ctx.drainAllPages(mapOf(relay to listOf(roots)), idleTimeoutMs = timeoutMs)
            notes.addAll(result)
            val threads = result.map { it.second }.filter { it is ThreadEvent || it is ForumPostEvent }.distinctBy { it.id }
            if (threads.isNotEmpty()) {
                val ids = threads.map { it.id }
                val filters =
                    listOf(
                        Filter(kinds = listOf(CommentEvent.KIND), tags = mapOf("E" to ids)),
                        Filter(kinds = listOf(ForumCommentEvent.KIND, ReactionEvent.KIND, DeletionRequestEvent.KIND), tags = mapOf("e" to ids)),
                    )
                notes.addAll(ctx.drainAllPages(mapOf(relay to filters), idleTimeoutMs = timeoutMs))
            }
            val channel = notes.cache.getOrCreateRelayGroupChannel(groupId)
            val shown = channel.threads.value.take(limit)
            val renderCtx = ChatSupport.renderContext(ctx, shown, timeoutMs)
            Output.emit(
                mapOf(
                    "group_id" to groupId.id,
                    "relay" to relay.url,
                    "count" to shown.size,
                    "threads" to
                        shown.map { note ->
                            ChatSupport.messageJson(note, renderCtx) - "reply_to" +
                                mapOf("title" to (note.event as? ThreadEvent)?.title(), "reply_count" to answers(notes, note.idHex))
                        },
                ),
            )
            0
        }
    }

    /** Every answer under the thread [id], nested ones included. */
    private fun answers(
        notes: OneShotNoteCache,
        id: String,
    ): Int {
        val seen = HashSet<String>()

        fun visit(noteId: String) {
            notes.cache
                .getNoteIfExists(noteId)
                ?.replies
                ?.forEach { if (it.event != null && seen.add(it.idHex)) visit(it.idHex) }
        }
        visit(id)
        return seen.size
    }
}
