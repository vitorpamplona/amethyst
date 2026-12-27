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
import com.vitorpamplona.amethyst.commons.model.PinnedRumor
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotPollRumors
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentItem
import com.vitorpamplona.marmot.foundation.appEvents.MarmotCustomEmoji
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageReferences
import com.vitorpamplona.marmot.foundation.appEvents.MarmotPolls
import com.vitorpamplona.marmot.foundation.appEvents.MarmotReport
import com.vitorpamplona.marmot.foundation.appEvents.MarmotReportDismissal
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.TimeUtils

object MessageCommands {
    val USAGE: String =
        """
        |amy marmot message — MLS group messaging
        |
        |  marmot message send GID TEXT               publish kind:9 inner event into the group
        |  marmot message reply GID EVENT_ID TEXT     publish kind:9 replying to an inner event (q tag)
        |  marmot message list GID [--limit N]        dump decrypted inner events (default --limit 50;
        |    [--since T] [--before T] [--author USER]  --limit 0 = unlimited; T: unix seconds or a span
        |    [--kind N[,N]]                            back from now such as 2h)
        |  marmot message show GID EVENT_ID           one message with its edits, reactions, replies,
        |                                              reports and poll results
        |  marmot message watch GID|--all             print each new event as it arrives, one JSON object a
        |    [--kind N[,N]] [--messages]               line, until --timeout or Ctrl-C; --messages leaves out
        |    [--timeout SECS]                          reactions, edits, deletions, votes and reports
        |  marmot message edit GID EVENT_ID TEXT      publish kind:1009 replacing a message's text
        |  marmot message react GID EVENT_ID EMOJI    publish kind:7 reaction targeting an inner event; a
        |                                              :shortcode: of your emoji packs goes as an encrypted picture
        |  marmot message unreact GID EVENT_ID [EMOJI]
        |                                             take back your reaction (or all of them) to a message
        |  marmot message delete GID EVENT_ID…        publish kind:5 deletion targeting inner events
        |  marmot message poll GID QUESTION OPTION OPTION… [--multiple] [--ends-at UNIX]
        |                                             publish a kind:1068 poll (2–10 options, ids "0".."9")
        |  marmot message vote GID POLL_ID OPTION_ID… publish a kind:1018 vote; replaces your earlier vote
        |  marmot message poll-results GID POLL_ID    the counted votes, per option and per voter
        |  marmot message withdraw GID POLL_ID        publish a kind:1018 withdrawal of your vote (MDK 0.24);
        |                                              refused once the poll has closed
        |  marmot message report GID EVENT_ID REASON [--text EXPLANATION]
        |                                             publish a kind:1984 report of a message (REASON: nudity,
        |                                              malware, profanity, illegal, spam, impersonation, other)
        |  marmot message dismiss-reports GID REPORT_ID… [--text EXPLANATION]
        |                                             publish a kind:1985 dismissal of reports (admins only)
        |  marmot message agent-item GID --tags JSON [--version-of EVENT_ID] CONTENT
        |                                             publish an agent item (kind:1201), or with --version-of a
        |                                              kind:1009 version of one; JSON is the item's tag array
        |  marmot message agent-request GID AGENT_PUBKEY --details JSON [--item EVENT_ID] [--text CONTENT]
        |                                             publish a kind:1202 answer or control for an agent
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "message",
            tail,
            "message <send|reply|list|show|watch|edit|react|unreact|delete|poll|vote|withdraw|poll-results|report|dismiss-reports|agent-item|agent-request> …",
            mapOf(
                "send" to { rest -> send(dataDir, rest) },
                "reply" to { rest -> reply(dataDir, rest) },
                "list" to { rest -> MessageReadCommands.list(dataDir, rest) },
                "show" to { rest -> MessageReadCommands.show(dataDir, rest) },
                "watch" to { rest -> MessageReadCommands.watch(dataDir, rest) },
                "edit" to { rest -> edit(dataDir, rest) },
                "react" to { rest -> react(dataDir, rest) },
                "unreact" to { rest -> unreact(dataDir, rest) },
                "delete" to { rest -> delete(dataDir, rest) },
                "poll" to { rest -> poll(dataDir, rest) },
                "vote" to { rest -> vote(dataDir, rest) },
                "poll-results" to { rest -> MessageReadCommands.pollResults(dataDir, rest) },
                "withdraw" to { rest -> withdraw(dataDir, rest) },
                "report" to { rest -> report(dataDir, rest) },
                "dismiss-reports" to { rest -> dismissReports(dataDir, rest) },
                "agent-item" to { rest -> agentItem(dataDir, rest) },
                "agent-request" to { rest -> agentRequest(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 2) return Output.error("bad_args", "message send <gid> <text> (quote a text with spaces)")
        val text = rest[1]
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            // The app's composer path: tagged (each mentioned member gets its `p`), custom emoji
            // attached encrypted (MarmotSendSupport).
            val tagged = MarmotSendSupport.tag(ctx, text)
            val rumor = ctx.marmot.buildTextRumor(tagged.message, mentions = tagged.mentions)
            val sent = MarmotSendSupport.send(ctx, gid, rumor, text)
            RawEventSupport.publishGuard(sent.ack, sent.outbound.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to sent.rumor.id,
                    "outer_event_id" to sent.outbound.signedEvent.id,
                    "kind" to sent.rumor.kind,
                    "emoji_not_attached" to sent.emojiNotAttached,
                ) + RawEventSupport.ackFields(sent.ack),
            )
            return 0
        }
    }

    /**
     * Replace a prior message's text. `message edit <gid> <event_id> <text>`
     *
     * The edit only lands for readers if this account wrote the target — every
     * receiver re-checks that against the message it holds — so the same check
     * runs here rather than publishing something that will be ignored.
     */
    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 3) return Output.error("bad_args", "message edit <gid> <target_event_id> <text> (quote a text with spaces)")
        val targetId = rest[1]
        val replacement = rest[2]
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val target =
                findStoredInnerEvent(ctx, gid, targetId)
                    ?: return Output.error("not_found", "no stored message $targetId in group $gid")
            if (target.pubKey != ctx.identity.pubKeyHex) {
                return Output.error("not_author", "only the author of $targetId may replace its text")
            }

            // The app's edit: the tagged text, its custom emoji attached as a message's are.
            val tagged = MarmotSendSupport.tag(ctx, replacement)
            val rumor = ctx.marmot.buildMessageEditRumor(target.id, tagged.message)
            val sent = MarmotSendSupport.send(ctx, gid, rumor, replacement)
            RawEventSupport.publishGuard(sent.ack, sent.outbound.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to sent.rumor.id,
                    "outer_event_id" to sent.outbound.signedEvent.id,
                    "kind" to sent.rumor.kind,
                    "target_event_id" to target.id,
                    "content" to tagged.message,
                ) + RawEventSupport.ackFields(sent.ack),
            )
            return 0
        }
    }

    private suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 3) return Output.error("bad_args", "message react <gid> <target_event_id> <emoji>")
        val targetId = rest[1]
        val emoji = rest[2]
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val target =
                findStoredInnerEvent(ctx, gid, targetId)
                    ?: return Output.error("not_found", "no stored message $targetId in group $gid")
            // The app's rule: the same reaction twice is one reaction.
            myReactions(ctx, gid, target.id).firstOrNull { sameReaction(it.content, emoji) }?.let { held ->
                Output.emit(
                    mapOf("group_id" to gid, "inner_event_id" to held.id, "kind" to held.kind, "target_event_id" to target.id, "reaction" to emoji, "already_reacted" to true),
                )
                return 0
            }
            val sent = MarmotSendSupport.react(ctx, gid, target, emoji)
            RawEventSupport.publishGuard(sent.ack, sent.outbound.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to sent.rumor.id,
                    "outer_event_id" to sent.outbound.signedEvent.id,
                    "kind" to sent.rumor.kind,
                    "target_event_id" to target.id,
                    "reaction" to emoji,
                    "already_reacted" to false,
                    "emoji_not_attached" to sent.emojiNotAttached,
                ) + RawEventSupport.ackFields(sent.ack),
            )
            return 0
        }
    }

    /** This account's reactions to [targetId] that it has not taken back. */
    private suspend fun myReactions(
        ctx: Context,
        gid: String,
        targetId: String,
    ): List<Event> {
        val rows = MarmotMessageRows.load(ctx, gid)
        return rows.events.filter { it.pubKey == ctx.identity.pubKeyHex && it.id !in rows.deleted && MarmotMessageReferences.reactionTarget(it) == targetId }
    }

    /** A custom emoji is the same reaction by its shortcode: each one carries its own copy of the picture. */
    private fun sameReaction(
        held: String,
        asked: String,
    ): Boolean = held == asked || MarmotCustomEmoji.reactionShortcode(asked)?.let { it == MarmotCustomEmoji.reactionShortcode(held) } == true

    /** `message unreact <gid> <event_id> [emoji]`: retract this account's reaction, or every one without an emoji. */
    private suspend fun unreact(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size !in 2..3) return Output.error("bad_args", "message unreact <gid> <target_event_id> [emoji]")
        val emoji = rest.getOrNull(2)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val held = myReactions(ctx, gid, rest[1]).filter { emoji == null || sameReaction(it.content, emoji) }
            if (held.isEmpty()) return Output.error("not_found", "you have no ${emoji?.let { "$it " } ?: ""}reaction to ${rest[1]} in group $gid")
            val sent = MarmotSendSupport.deliver(ctx, gid, PinnedRumor(ctx.marmot.buildDeletionRumor(held), null), keepUnsent = false)
            RawEventSupport.publishGuard(sent.ack, sent.outbound.signedEvent.id)?.let { return it }
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to sent.rumor.id,
                    "outer_event_id" to sent.outbound.signedEvent.id,
                    "kind" to sent.rumor.kind,
                    "target_event_id" to rest[1],
                    "removed" to held.map { mapOf("event_id" to it.id, "reaction" to it.content) },
                ) + RawEventSupport.ackFields(sent.ack),
            )
            return 0
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size < 2) return Output.error("bad_args", "message delete <gid> <target_event_id> [target_event_id ...]")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val targetIds = rest.drop(1)
            val targets =
                targetIds.map { id ->
                    findStoredInnerEvent(ctx, gid, id)
                        ?: return Output.error("not_found", "no stored message $id in group $gid")
                }

            // Someone else's chat message can only be removed by an admin, with
            // a kind 4891 (`features/content-moderation.md`), as White Noise does.
            // A kind 5 is the author's own retraction.
            val others = targets.filter { it.pubKey != ctx.identity.pubKeyHex }
            if (others.isNotEmpty() && (targets.size != 1 || !ctx.marmot.canAdminDelete(gid, others[0]))) {
                return Output.error("forbidden", "only a group admin can delete another member's chat message, one at a time")
            }
            val bundle =
                if (others.isEmpty()) {
                    ctx.marmot.buildDeletionMessage(gid, targets)
                } else {
                    ctx.marmot.buildAdminDeletionMessage(gid, others[0].id)
                }
            val relays = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
            val ack = ctx.publish(bundle.outbound.signedEvent, relays)
            RawEventSupport.publishGuard(ack, bundle.outbound.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to bundle.innerEvent.id,
                    "outer_event_id" to bundle.outbound.signedEvent.id,
                    "kind" to bundle.innerEvent.kind,
                    "target_event_ids" to targets.map { it.id },
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /**
     * Reply to a message in the group. `message reply <gid> <event_id> <text>`
     *
     * The same kind:9 the app's composer sends for a reply: a `q` tag naming the parent and its
     * author, built by MarmotManager.buildTextMessage.
     */
    private suspend fun reply(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 3) return Output.error("bad_args", "message reply <gid> <target_event_id> <text> (quote a text with spaces)")
        val targetId = rest[1]
        val text = rest[2]
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val target =
                findStoredInnerEvent(ctx, gid, targetId)
                    ?: return Output.error("not_found", "no stored message $targetId in group $gid")
            val tagged = MarmotSendSupport.tag(ctx, text)
            val rumor = ctx.marmot.buildTextRumor(tagged.message, replyToEventId = target.id, replyToAuthorPubKey = target.pubKey, mentions = tagged.mentions)
            val sent = MarmotSendSupport.send(ctx, gid, rumor, text)
            RawEventSupport.publishGuard(sent.ack, sent.outbound.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to sent.rumor.id,
                    "outer_event_id" to sent.outbound.signedEvent.id,
                    "kind" to sent.rumor.kind,
                    "reply_to" to target.id,
                    "emoji_not_attached" to sent.emojiNotAttached,
                ) + RawEventSupport.ackFields(sent.ack),
            )
            return 0
        }
    }

    /**
     * Ask the group a question. `message poll <gid> <question> <option> <option>… [--multiple] [--ends-at UNIX]`
     *
     * Options get the ids "0".."9" in the order given; `message vote` takes those ids.
     */
    private suspend fun poll(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("multiple"), valueFlags = setOf("ends-at"))
        val multiple = args.bool("multiple")
        val endsAt = args.flag("ends-at")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--ends-at takes unix seconds, got '$it'") }
        args.rejectUnknown()
        val positional = args.positional
        if (positional.size < 4) return Output.error("bad_args", "message poll <gid> <question> <option> <option>… [--multiple] [--ends-at UNIX]")
        val question = positional[1]
        val options = positional.drop(2)
        val type = if (multiple) MarmotPolls.PollType.MULTIPLE_CHOICE else MarmotPolls.PollType.SINGLE_CHOICE

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(positional[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            // As the app's composer: mentions in the question and options become links with a `p` each,
            // and custom emoji go as encrypted pictures of the poll.
            val texts = (listOf(question) + options).map { MarmotSendSupport.tag(ctx, it) }
            var reason: MarmotPolls.BuildError? = null
            val poll =
                MarmotPollRumors.poll(
                    ctx.identity.pubKeyHex,
                    texts.first().message,
                    texts.drop(1).map { it.message },
                    type,
                    endsAt,
                    mentions = texts.flatMap { it.mentions }.distinctBy { it.pubKey },
                    onError = { reason = it },
                ) ?: return Output.error("bad_args", pollErrorText(reason))
            val sent = MarmotSendSupport.send(ctx, gid, poll, (listOf(question) + options).joinToString(" "), maxTotalTags = MarmotPolls.MAX_TAGS)
            RawEventSupport.publishGuard(sent.ack, sent.outbound.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to sent.rumor.id,
                    "outer_event_id" to sent.outbound.signedEvent.id,
                    "kind" to sent.rumor.kind,
                    "poll" to MarmotMessageRows.pollFields(MarmotPolls.parsePoll(sent.rumor)!!),
                    "emoji_not_attached" to sent.emojiNotAttached,
                ) + RawEventSupport.ackFields(sent.ack),
            )
            return 0
        }
    }

    /**
     * Vote on a poll in the group. `message vote <gid> <poll_event_id> <option_id>…`
     *
     * A vote is the voter's whole selection and replaces any earlier one; the poll must still be
     * open and the selection must fit its type (one id for a single-choice poll).
     */
    private suspend fun vote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size < 3) return Output.error("bad_args", "message vote <gid> <poll_event_id> <option_id>…")
        val pollId = rest[1]
        val optionIds = rest.drop(2)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val poll =
                findStoredInnerEvent(ctx, gid, pollId)
                    ?: return Output.error("not_found", "no stored message $pollId in group $gid")
            val definition =
                MarmotPolls.parsePoll(poll)
                    ?: return Output.error("not_a_poll", "$pollId is not a poll this client can read")
            val now = TimeUtils.now()
            val revision = MarmotPolls.nextRevision(ctx.identity.pubKeyHex, poll.id, now, storedResponses(ctx, gid), withdrawal = false)
            val rumor =
                MarmotPollRumors.vote(ctx.identity.pubKeyHex, poll, optionIds, now, revision)
                    ?: return Output.error(
                        "bad_selection",
                        "can't vote ${optionIds.joinToString(",")} on $pollId: the poll is closed or the selection does not fit it " +
                            "(options ${definition.options.joinToString(",") { it.id }}, ${definition.type.nip88})",
                    )
            val bundle = ctx.marmot.buildGroupMessage(gid, rumor)
            ctx.marmot.persistDecryptedMessage(gid, rumor.toJson(), bundle.epoch)
            val targets = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
            val ack = ctx.publish(bundle.signedEvent, targets)
            RawEventSupport.publishGuard(ack, bundle.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to rumor.id,
                    "outer_event_id" to bundle.signedEvent.id,
                    "kind" to rumor.kind,
                    "poll_id" to poll.id,
                    "options" to MarmotPolls.parseResponse(rumor)?.second,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /**
     * Withdraw this account's vote on a poll. `message withdraw <gid> <poll_event_id>`
     *
     * MDK 0.24's withdrawal, which White Noise reads: a kind 1018 with the poll's `e` tag and a
     * positive `marmot-poll-revision`, and no `response`. The account then has no vote and may vote
     * again while the poll is open. Refused (`poll_closed`) once the poll has closed, and when one
     * of this account's responses is stamped after now, since the withdrawal would not win (the
     * app's `withdrawMarmotPollVote` refuses the same cases).
     */
    private suspend fun withdraw(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size < 2) return Output.error("bad_args", "message withdraw <gid> <poll_event_id>")
        val pollId = rest[1]
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val poll =
                findStoredInnerEvent(ctx, gid, pollId)
                    ?: return Output.error("not_found", "no stored message $pollId in group $gid")
            MarmotPolls.parsePoll(poll) ?: return Output.error("not_a_poll", "$pollId is not a poll this client can read")
            val me = ctx.identity.pubKeyHex
            val now = TimeUtils.now()
            val mine = storedResponses(ctx, gid).filter { it.pubKey == me }
            if (mine.any { it.createdAt > now }) {
                return Output.error("poll_closed", "can't withdraw on $pollId: a vote of yours is dated in the future")
            }
            val revision = MarmotPolls.nextRevision(me, poll.id, now, mine, withdrawal = true)
            val rumor =
                MarmotPollRumors.withdraw(me, poll, now, revision)
                    ?: return Output.error("poll_closed", "can't withdraw on $pollId: the poll has closed")
            val bundle = ctx.marmot.buildGroupMessage(gid, rumor)
            ctx.marmot.persistDecryptedMessage(gid, rumor.toJson(), bundle.epoch)
            val targets = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
            val ack = ctx.publish(bundle.signedEvent, targets)
            RawEventSupport.publishGuard(ack, bundle.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "inner_event_id" to rumor.id,
                    "outer_event_id" to bundle.signedEvent.id,
                    "kind" to rumor.kind,
                    "poll_id" to poll.id,
                    "revision" to revision,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** The poll responses (kind 1018) stored for [gid]: what [MarmotPolls.nextRevision] reads. */
    private suspend fun storedResponses(
        ctx: Context,
        gid: String,
    ): List<Event> =
        ctx.marmot
            .loadStoredMessages(gid)
            .mapNotNull { Event.fromJsonOrNull(it) }
            .filter { it.kind == MarmotPolls.KIND_POLL_RESPONSE }

    /**
     * Report another member's message to the group. `message report <gid> <event_id> <reason> [--text …]`
     *
     * A kind 1984 every member sees, with who sent it; it hides nothing by itself. The reasons are
     * NIP-56's, the only ones MDK reads.
     */
    private suspend fun report(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("text"))
        val text = args.flag("text").orEmpty()
        args.rejectUnknown()
        val positional = args.positional
        if (positional.size != 3) return Output.error("bad_args", "message report <gid> <event_id> <reason> [--text EXPLANATION]")
        val reason =
            MarmotReport.Reason.parse(positional[2])
                ?: return Output.error("bad_args", "reason must be one of ${MarmotReport.Reason.entries.joinToString(",") { it.code }}")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(positional[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val target =
                findStoredInnerEvent(ctx, gid, positional[1])
                    ?: return Output.error("not_found", "no stored message ${positional[1]} in group $gid")
            val rumor = ctx.marmot.buildReportRumor(target, reason, text)
            return publishRumor(ctx, gid, rumor, "report" to mapOf("target" to target.id, "target_author" to target.pubKey, "reason" to reason.code))
        }
    }

    /**
     * Dismiss reports as an admin. `message dismiss-reports <gid> <report_id>… [--text …]`
     *
     * A kind 1985 receivers honour only from an admin of the epoch it is sent in.
     */
    private suspend fun dismissReports(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("text"))
        val text = args.flag("text").orEmpty()
        args.rejectUnknown()
        val positional = args.positional
        if (positional.size < 2) return Output.error("bad_args", "message dismiss-reports <gid> <report_id>… [--text EXPLANATION]")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(positional[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            if (!ctx.marmot.isGroupAdmin(gid)) return Output.error("not_admin", "only a group admin may dismiss reports")
            val rumor =
                ctx.marmot.buildReportDismissalRumor(positional.drop(1), text)
                    ?: return Output.error("bad_args", "give 1 to ${MarmotReportDismissal.MAX_REPORTS} report event ids")
            return publishRumor(ctx, gid, rumor, "dismisses" to positional.drop(1))
        }
    }

    /**
     * Send an agent item as this account. `message agent-item <gid> --tags JSON [--version-of ID] CONTENT`
     *
     * For a bot or harness acting as an agent: the first event is a kind 1201, and each later
     * state a kind 1009 version of it with the whole item again and a higher `v`. Refused when
     * receivers could not read it as an item, since they would show it as an unreadable row.
     */
    private suspend fun agentItem(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("tags", "version-of"))
        val tagsJson = args.flag("tags")
        val versionOf = args.flag("version-of")
        args.rejectUnknown()
        val positional = args.positional
        val usage = "message agent-item <gid> --tags JSON [--version-of EVENT_ID] CONTENT"
        if (positional.isEmpty() || tagsJson == null) return Output.error("bad_args", usage)
        val tags =
            try {
                CliJson.parseTagArray(tagsJson)
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", "--tags is not a JSON array of string arrays: ${e.message}")
            }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(positional[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            if (versionOf != null) {
                val first =
                    findStoredInnerEvent(ctx, gid, versionOf)
                        ?: return Output.error("not_found", "no stored message $versionOf in group $gid")
                if (first.kind != MarmotAgentItem.KIND || first.pubKey != ctx.marmot.signer.pubKey) {
                    return Output.error("bad_args", "--version-of must name an agent item this account sent")
                }
            }
            val rumor =
                ctx.marmot.buildAgentItemRumor(tags, positional.drop(1).joinToString(" "), versionOf)
                    ?: return Output.error("bad_args", "the tags are not a readable agent item (agents-in-chats.md, \"Tags\")")
            return publishRumor(ctx, gid, rumor, "version_of" to versionOf)
        }
    }

    /**
     * Answer or control an agent. `message agent-request <gid> <agent> --details JSON [--item ID] [--text …]`
     *
     * A kind 1202: not a chat row, and it changes nothing until the agent settles it.
     */
    private suspend fun agentRequest(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("details", "item", "text"))
        val details = args.flag("details")
        val item = args.flag("item")
        val text = args.flag("text").orEmpty()
        args.rejectUnknown()
        val positional = args.positional
        if (positional.size != 2 || details == null) {
            return Output.error("bad_args", "message agent-request <gid> <agent_pubkey> --details JSON [--item EVENT_ID] [--text CONTENT]")
        }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(positional[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val agent = ctx.requireUserHex(positional[1])
            val rumor =
                ctx.marmot.buildAgentRequestRumor(agent, details, item, text)
                    ?: return Output.error("bad_args", "an agent could not read it: --details must be a JSON object with an action")
            return publishRumor(ctx, gid, rumor, "agent_request" to mapOf("agent" to agent, "item" to item))
        }
    }

    /** Seal [rumor] into [gid], keep our own copy, publish it to the group's relays and print the result. */
    private suspend fun publishRumor(
        ctx: Context,
        gid: String,
        rumor: Event,
        extra: Pair<String, Any?>,
    ): Int {
        val bundle = ctx.marmot.buildGroupMessage(gid, rumor)
        ctx.marmot.persistDecryptedMessage(gid, rumor.toJson(), bundle.epoch)
        val targets = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
        val ack = ctx.publish(bundle.signedEvent, targets)
        RawEventSupport.publishGuard(ack, bundle.signedEvent.id)?.let { return it }
        Output.emit(
            mapOf(
                "group_id" to gid,
                "inner_event_id" to rumor.id,
                "outer_event_id" to bundle.signedEvent.id,
                "kind" to rumor.kind,
                extra,
            ) + RawEventSupport.ackFields(ack),
        )
        return 0
    }

    private fun pollErrorText(reason: MarmotPolls.BuildError?): String =
        when (reason) {
            MarmotPolls.BuildError.InvalidQuestion -> "the question is empty, too long or has control characters"
            MarmotPolls.BuildError.InvalidOptionCount -> "a poll takes ${MarmotPolls.MIN_OPTIONS} to ${MarmotPolls.MAX_OPTIONS} options"
            MarmotPolls.BuildError.InvalidOptionLabel -> "an option is empty, too long or has control characters"
            MarmotPolls.BuildError.InvalidDeadline -> "--ends-at must be in the future and within 30 days"
            else -> "the poll breaks the Marmot poll profile"
        }

    /**
     * Scan the group's persisted inner-message log for an event matching
     * [targetId] and reconstruct the full `Event`. Required by `react` and
     * `delete` because the NIP-25 / NIP-09 templates need the target's
     * `pubKey` + `kind` for p-tag / k-tag, not just the id.
     */
    private suspend fun findStoredInnerEvent(
        ctx: Context,
        nostrGroupId: String,
        targetId: String,
    ): Event? {
        for (line in ctx.marmot.loadStoredMessages(nostrGroupId)) {
            val parsed = Event.fromJsonOrNull(line) ?: continue
            if (parsed.id == targetId) return parsed
        }
        return null
    }
}
