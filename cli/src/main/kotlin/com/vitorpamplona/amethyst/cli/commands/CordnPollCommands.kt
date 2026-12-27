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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.cordn.CordnAnswerOutbound
import com.vitorpamplona.cordn.spec02Envelopes.CordnCalendar
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import com.vitorpamplona.cordn.spec02Envelopes.CordnPolls
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy cordn poll`, `vote`, `rsvp` and `calendar`: the messages people answer with a choice.
 *
 * All of them read the poll or event off this home's store, so a `fetch` comes first.
 */
internal object CordnPollCommands {
    suspend fun poll(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn poll",
            tail,
            "cordn poll <create|show>",
            help = CordnCommands.USAGE,
            routes =
                mapOf(
                    "create" to { rest -> create(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                ),
        )

    /** `cordn poll create --question Q --options A,B[,C…] [--multiple] [--ends WHEN]` */
    private suspend fun create(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val question = args.requireFlag("question")
        val options = CordnMessageCommands.commaList(args.flag("options"))
        val multiple = args.bool("multiple")
        val endsAt = args.flag("ends")?.let { NotePostFlags.parseWhen(it, "--ends") }
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)
        if (endsAt != null && endsAt <= TimeUtils.now()) return Output.error("bad_args", "--ends is in the past")

        val type = if (multiple) CordnPolls.Type.MULTIPLE else CordnPolls.Type.SINGLE
        val tags =
            try {
                CordnPolls.pollTags(question, options, type, endsAt)
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message ?: "not a poll")
            }

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            val sent = scope.manager.send(gid, question, CordnMessageKinds.POLL, tags)
            Output.emit(
                CordnMessageCommands.sentRow(scope, gid, sent) +
                    mapOf("options" to options.mapIndexed { index, label -> mapOf("id" to index.toString(), "label" to label) }),
            )
            0
        }
    }

    /** `cordn poll show --id POLL` — the options and their votes. */
    private suspend fun show(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val id = args.requireFlag("id")
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            CordnMessageCommands.stored(scope, gid, id)
            val tally =
                CordnMessageRows.load(scope, gid).tally(id)
                    ?: return@withSession Output.error("not_a_poll", "message $id is not a poll")
            Output.emit(mapOf("gid" to gid, "id" to id) + tally)
            0
        }
    }

    /** `cordn vote --id POLL --option ID[,ID…]` — the whole selection; it replaces an earlier vote. */
    suspend fun vote(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val id = args.requireFlag("id")
        val options = CordnMessageCommands.commaList(args.requireFlag("option")).distinct()
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)
        if (options.isEmpty()) return Output.error("bad_args", "--option needs an option id")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            val poll = CordnMessageCommands.stored(scope, gid, id).envelope
            val vote =
                try {
                    CordnAnswerOutbound.vote(poll, options)
                } catch (e: IllegalArgumentException) {
                    return@withSession Output.error("bad_args", e.message ?: "invalid vote")
                } ?: return@withSession Output.error("not_a_poll", "message $id is not a poll")
            val room = CordnMessageRows.load(scope, gid)
            if (room.tally(id)?.get("open") == false) return@withSession Output.error("poll_closed", "poll $id has ended; a vote now is not counted")

            val sent = scope.manager.send(gid, vote.content, vote.kind, vote.tags)
            Output.emit(CordnMessageCommands.sentRow(scope, gid, sent) + mapOf("poll" to CordnMessageRows.load(scope, gid).tally(id)))
            0
        }
    }

    /** `cordn rsvp --id EVENT --status accepted|tentative|declined` */
    suspend fun rsvp(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val id = args.requireFlag("id")
        val rawStatus = args.requireFlag("status")
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)
        val status =
            CordnCalendar.RsvpStatus.of(rawStatus)
                ?: return Output.error("bad_args", "--status takes ${CordnCalendar.RsvpStatus.entries.joinToString(", ") { it.wire }}")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            val event = CordnMessageCommands.stored(scope, gid, id)
            if (CordnCalendar.coordinateOf(event) == null) return@withSession Output.error("not_an_event", "message $id is not a calendar event")
            if (id in
                CordnMessageRows
                    .load(scope, gid)
                    .room.calendar.value.cancelled
            ) {
                return@withSession Output.error("event_cancelled", "event $id was cancelled")
            }

            val answer = CordnAnswerOutbound.rsvp(event.envelope, status)
            val sent = scope.manager.send(gid, answer.content, answer.kind, answer.tags)
            Output.emit(CordnMessageCommands.sentRow(scope, gid, sent) + mapOf("event" to CordnMessageRows.load(scope, gid).event(event)))
            0
        }
    }

    suspend fun calendar(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn calendar",
            tail,
            "cordn calendar <list>",
            help = CordnCommands.USAGE,
            routes = mapOf("list" to { rest -> calendarList(dataDir, rest) }),
        )

    /** `cordn calendar list [--gid GID]` — the room's events, each at its newest revision, with who is going. */
    private suspend fun calendarList(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        args.rejectUnknown("coordinator", "relay", "gid")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            val room = CordnMessageRows.load(scope, gid)
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "gid" to gid,
                    "events" to
                        room.messages
                            .filter { CordnMessageKinds.isCalendarEvent(it.envelope.kind) }
                            .map {
                                mapOf("id" to it.envelope.id, "kind" to it.envelope.kind, "sender" to it.envelope.pubKey, "cursor" to it.cursor) + room.event(it)
                            },
                ),
            )
            0
        }
    }
}
