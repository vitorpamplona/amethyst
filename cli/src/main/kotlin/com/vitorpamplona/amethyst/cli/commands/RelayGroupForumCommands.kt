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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.actions.notes.EventIdPrefix
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.composer.EditorTemplate
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup.buildRelayGroupThreadsHistoryFilters
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.onlyFrom
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.withoutStoredDeletions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip7DThreads.ThreadEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A NIP-29 group's forum: kind-11 topics and the kind-1111 comments under them. Everything is read
 * from and sent to the group's host relay alone. The filters, the topic and the comment are the ones
 * of the app's Threads tab and note composer.
 */
object RelayGroupForumCommands {
    /** `relaygroup topics ADDRESS`: newest first. */
    suspend fun topics(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup topics ${GroupArg.USAGE} [--limit N] [--until TS] [--no-profiles] [--timeout S]")
        val limit = args.intFlag("limit", 50, min = 1)
        val until = args.untilFlag()
        val names = !args.bool("no-profiles")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                refuseBuzz(target)
                when (val read = read(ctx, target, listOf(topicsFilter(target, limit, until)), timeoutMs)) {
                    is Read.Failed -> {
                        read.failure.report(target.relay, "the topics of ${target.id}")
                    }

                    is Read.Events -> {
                        val topics = read.events.filterIsInstance<ThreadEvent>().take(limit)
                        val profiles = RelayGroupReadCommands.profiles(ctx, topics.map { it.pubKey }, names, timeoutMs)
                        Output.emit(target.fields() + mapOf("count" to topics.size, "topics" to topics.map { topicJson(it) + mapOf("author_name" to profiles.profileOf(it.pubKey)?.bestName()) }))
                        0
                    }
                }
            }
        }
    }

    /** `relaygroup topic ADDRESS ID|PREFIX`: the topic and its comments, laid out as `notes thread` does. */
    suspend fun topic(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup topic ${GroupArg.USAGE} ID|PREFIX [--limit N] [--timeout S]"
        val group = GroupArg.read(args, usage)
        val ref = EventName.parse(args.positionalOrNull(group.next) ?: throw BadArgs(usage))
        val limit = args.intFlag("limit", 500, min = 1)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                refuseBuzz(target)
                when (val found = findTopic(ctx, target, ref, timeoutMs)) {
                    is Found.No -> {
                        found.exitCode
                    }

                    is Found.Topic -> {
                        val host = NoteSupport.access(ctx).onlyFrom(target.relay)
                        val thread =
                            ThreadCommand.load(ctx, host, LocatedEvent(found.topic, setOf(target.relay), "relays"), limit, timeoutMs)
                                ?: return@on Output.error("not_found", "topic ${found.topic.id} was deleted")
                        Output.emit(target.fields() + mapOf("title" to found.topic.title()) + thread)
                        0
                    }
                }
            }
        }
    }

    /** `relaygroup topic-post ADDRESS --title T [BODY]`. */
    suspend fun post(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("edit"))
        val usage = "relaygroup topic-post ${GroupArg.USAGE} --title T [BODY|-] [--file PATH|--edit] [--dry-run] [--timeout S]"
        val group = GroupArg.read(args, usage)
        val titleFlag = args.flag("title")?.trim()
        val textArg = TextArg.at(args, group.next)
        val edit = args.bool("edit")
        val dryRun = args.bool("dry-run")
        val timeoutMs = args.timeoutMs(8)
        listOf("subject", "zap-split", "zapraiser").firstOrNull { args.flag(it) != null }?.let { throw BadArgs("--$it: a group topic has none") }
        val flags = NotePostFlags.parse(args, allowPoll = false)
        if (titleFlag == null && !edit) throw BadArgs(usage)
        if (titleFlag != null && titleFlag.isEmpty()) throw BadArgs("--title is blank")
        args.rejectUnknown()

        val title: String
        val body: String
        if (edit) {
            EditorCompose.check(textArg)
            val what = if (titleFlag == null) "The first line is the topic's title, the rest its text." else "Write the text of \"$titleFlag\"."
            val written = EditorCompose.edit(EditorTemplate.page("$what\nWrite above this line and save. Leave it empty to post nothing."))?.let(EditorTemplate::read) ?: return EditorCompose.aborted()
            val (first, more) = EditorTemplate.titleAndBody(written)
            title = titleFlag ?: first
            body = if (titleFlag == null) more else written
        } else {
            title = titleFlag.orEmpty()
            body = textArg.orNull().orEmpty().trim()
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                refuseBuzz(target)
                val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
                val channel = notes.cache.getOrCreateRelayGroupChannel(target.groupId)
                ChatSupport.load(ctx, notes, RelayGroupReadCommands.timelineFilters(target.groupId, PREVIOUS_WINDOW), timeoutMs)
                notes.loadMentions(body)
                val base = NotePostOptions(body, subject = title, groupThreadId = target.id, groupPrevious = channel.previousEventRefs(ctx.identity.pubKeyHex))
                val template: EventTemplate<out Event> = NotePostBuilder(notes.cache, emojiTags = flags::emojiTags).build(flags.applyTo(base, ctx, notes)) ?: return@on Output.error("bad_args", "nothing to post")
                val (signed, _) = PostCommand.signMined(ctx, flags, template) ?: return@on 124
                NoteOutput.send(ctx, signed, setOf(target.relay), dryRun, postedFields(target, signed) + mapOf("title" to title))
            }
        }
    }

    /** `relaygroup topic-comment ADDRESS ID|PREFIX [TEXT…] [--reply-to ID|PREFIX]`. */
    suspend fun comment(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("edit"))
        val usage = "relaygroup topic-comment ${GroupArg.USAGE} ID|PREFIX [TEXT…|-] [--file PATH|--edit] [--reply-to ID|PREFIX] [--dry-run] [--timeout S]"
        val group = GroupArg.read(args, usage)
        val ref = EventName.parse(args.positionalOrNull(group.next) ?: throw BadArgs(usage))
        val replyTo = args.flag("reply-to")?.let { EventName.parse(it) }
        val textArg = TextArg.words(args, group.next + 1)
        val edit = args.bool("edit")
        val dryRun = args.bool("dry-run")
        val timeoutMs = args.timeoutMs(8)
        if (args.flag("subject") != null) throw BadArgs("--subject: a comment has none")
        val flags = NotePostFlags.parse(args, allowPoll = false)
        args.rejectUnknown()
        if (edit) EditorCompose.check(textArg)
        var text = if (edit) "" else textArg.orStdin("comment text")
        if (!edit && text.isBlank()) throw BadArgs("comment text must not be blank")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                refuseBuzz(target)
                val topic =
                    when (val found = findTopic(ctx, target, ref, timeoutMs)) {
                        is Found.No -> return@on found.exitCode
                        is Found.Topic -> found.topic
                    }
                val filter = Filter(kinds = listOf(CommentEvent.KIND), tags = mapOf("E" to listOf(topic.id), "h" to listOf(target.id)), limit = COMMENT_WINDOW)
                val comments =
                    when (val read = read(ctx, target, listOf(filter), timeoutMs)) {
                        // Without them a comment on the topic itself still says what it should.
                        is Read.Failed -> if (replyTo != null || edit) return@on read.failure.report(target.relay, "the comments of ${topic.id}") else emptyList()

                        is Read.Events -> read.events.sortedBy { it.createdAt }
                    }
                var parent: Event = topic
                if (replyTo != null) {
                    val matches = replyTo.of(comments + topic)
                    if (matches.size != 1) return@on notOne(matches, replyTo, "comment")
                    parent = matches.first()
                }
                if (edit) {
                    val shown = if (replyTo != null) listOf(parent) else listOf<Event>(topic) + comments
                    val names = RelayGroupReadCommands.profiles(ctx, shown.map { it.pubKey }, true, timeoutMs)
                    val quoted = shown.map { EditorTemplate.Quoted(it.id, names.profileOf(it.pubKey)?.bestName() ?: it.pubKey.take(8), (listOfNotNull((it as? ThreadEvent)?.title()) + it.content).joinToString("\n")) }
                    val edited = EditorCompose.edit(EditorTemplate.conversation(quoted, "Write under the message you answer and save. Leave them alone to post nothing.")) ?: return@on EditorCompose.aborted()
                    when (val answer = EditorTemplate.readAnswer(edited, quoted)) {
                        is EditorTemplate.Answer.Nothing -> {
                            return@on EditorCompose.aborted()
                        }

                        is EditorTemplate.Answer.InSeveralPlaces -> {
                            return@on Output.error("bad_args", "you wrote under more than one message; a comment answers one. Nothing was posted")
                        }

                        is EditorTemplate.Answer.To -> {
                            text = answer.text
                            parent = shown.first { it.id == answer.parentId }
                        }
                    }
                }

                val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
                notes.addAll((comments + topic).map { target.relay to it })
                val parentNote = notes.add(parent, setOf(target.relay)) ?: return@on Output.error("not_found", "${parent.id} was deleted")
                notes.addUsers(NoteSupport.addressedPeople(parent), fetchMissing = true)
                notes.loadMentions(text)
                val options = flags.applyTo(ReplyActions.replyOptions(parentNote, text, notes.cache), ctx, notes)
                val template = NotePostBuilder(notes.cache, emojiTags = flags::emojiTags).build(options) ?: return@on Output.error("bad_args", "nothing to post")
                val (signed, _) = PostCommand.signMined(ctx, flags, template) ?: return@on 124
                NoteOutput.send(ctx, signed, setOf(target.relay), dryRun, postedFields(target, signed) + mapOf("topic_id" to topic.id, "parent_id" to parent.id))
            }
        }
    }

    private fun postedFields(
        target: GroupTarget,
        signed: Event,
    ) = target.fields() + mapOf("event_id" to signed.id, "kind" to signed.kind, "created_at" to signed.createdAt, "content" to signed.content, "tags" to signed.tags.map { it.toList() })

    private fun topicJson(topic: ThreadEvent) =
        mapOf(
            "event_id" to topic.id,
            "title" to (
                topic.title() ?: topic.content
                    .lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    ?.trim()
            ),
            "pubkey" to topic.pubKey,
            "created_at" to topic.createdAt,
            "content" to topic.content,
        )

    /** A Buzz relay's forum is another protocol, with verbs of its own. */
    private suspend fun refuseBuzz(target: GroupTarget) {
        if (BuzzRelayDialect.isBuzz(target.relay) || BuzzRelayDialect.looksLikeBuzzRelay(target.relay, target.relayInfo())) {
            throw BadArgs("${target.relay.url} is a Buzz relay: its forum is `amy buzz forum`")
        }
    }

    private fun topicsFilter(
        target: GroupTarget,
        limit: Int,
        until: Long? = null,
    ): Filter =
        // The app's page of the tab, topics alone: with the comments in it, a limit would count those.
        buildRelayGroupThreadsHistoryFilters(target.groupId, listOf(target.relay), { until ?: (TimeUtils.now() + 1) }, limit)
            .first()
            .filter
            .copy(kinds = listOf(ThreadEvent.KIND))

    private sealed interface Read {
        class Events(
            val events: List<Event>,
        ) : Read

        class Failed(
            val failure: RelayReadFailure,
        ) : Read
    }

    /** What the host holds of [filters] in this group, newest first; unfinished and empty is a failure. */
    private suspend fun read(
        ctx: Context,
        target: GroupTarget,
        filters: List<Filter>,
        timeoutMs: Long,
    ): Read {
        val result = ctx.drainResult(mapOf(target.relay to filters), timeoutMs)
        val ours = result.events.map { it.second }.filter { event -> event.groupId() == target.id && filters.any { it.match(event) } }
        val live = NoteSupport.access(ctx).withoutStoredDeletions(ours.distinctBy { it.id })
        val failure = RelayReadFailure.of(result, target.relay)
        return if (failure != null) Read.Failed(failure) else Read.Events(live.sortedByDescending { it.createdAt })
    }

    private sealed interface Found {
        class Topic(
            val topic: ThreadEvent,
        ) : Found

        /** Already reported. */
        class No(
            val exitCode: Int,
        ) : Found
    }

    private suspend fun findTopic(
        ctx: Context,
        target: GroupTarget,
        name: EventName,
        timeoutMs: Long,
    ): Found {
        val filter = if (name.isPrefix) topicsFilter(target, TOPIC_WINDOW) else Filter(ids = listOf(name.text), kinds = listOf(ThreadEvent.KIND), tags = mapOf("h" to listOf(target.id)))
        return when (val read = read(ctx, target, listOf(filter), timeoutMs)) {
            is Read.Failed -> {
                Found.No(read.failure.report(target.relay, "the topics of ${target.id}"))
            }

            is Read.Events -> {
                val matches = name.of(read.events).filterIsInstance<ThreadEvent>()
                if (matches.size == 1) Found.Topic(matches.first()) else Found.No(notOne(matches, name, "topic"))
            }
        }
    }

    private fun notOne(
        matches: List<Event>,
        name: EventName,
        what: String,
    ): Int {
        if (matches.isNotEmpty()) return Output.error("ambiguous_id", "${matches.size} events start with ${name.text}; give more of the id", mapOf("matches" to matches.map { it.id }))
        val where = if (name.isPrefix) " among the newest ${if (what == "topic") TOPIC_WINDOW else COMMENT_WINDOW}" else ""
        return Output.error("not_found", "no $what ${name.text} in this group$where")
    }

    /** An event named by its id, a code of it or the start of its id. */
    private class EventName(
        val text: String,
        val isPrefix: Boolean,
    ) {
        fun of(events: List<Event>): List<Event> = if (isPrefix) EventIdPrefix.matches(events, text) else events.filter { it.id == text }.distinctBy { it.id }

        companion object {
            fun parse(input: String): EventName {
                val text = input.trim()
                if (EventIdPrefix.isPrefix(text)) return EventName(text.lowercase(), true)
                val id = ChatSupport.eventId(text) ?: throw BadArgs("not an event id, nor the first ${EventIdPrefix.MIN_LENGTH} or more characters of one: $input")
                return EventName(id, false)
            }
        }
    }

    private const val PREVIOUS_WINDOW = 50
    private const val TOPIC_WINDOW = 500
    private const val COMMENT_WINDOW = 500
}
