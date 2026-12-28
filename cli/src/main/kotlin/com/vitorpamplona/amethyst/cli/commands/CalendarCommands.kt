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
import com.vitorpamplona.amethyst.commons.calendars.actions.CalendarTemplates
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent

/**
 * `amy calendar <rsvp|add|remove>` — NIP-52 answers and calendar edits, built by commons'
 * [CalendarTemplates] (the app's RSVP row and "Add to calendar" sheet).
 */
object CalendarCommands {
    val USAGE: String =
        """
        |amy calendar — NIP-52 calendars
        |
        |  calendar rsvp APPOINTMENT accepted|declined|tentative [--note TEXT]
        |                                       your one RSVP (kind 31925) to an appointment
        |  calendar add CALENDAR APPOINTMENT    put an appointment in one of your calendars (31924)
        |  calendar remove CALENDAR APPOINTMENT take it out
        |
        |APPOINTMENT is an naddr1… or 31922|31923:<pubkey>:<d>; CALENDAR an naddr1…,
        |31924:<pubkey>:<d>, or the d tag of one of yours. --relay URL[,URL] overrides the targets.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "calendar",
            tail,
            "calendar <rsvp|add|remove>",
            mapOf(
                "rsvp" to { rest -> rsvp(dataDir, rest) },
                "add" to { rest -> membership(dataDir, rest, add = true) },
                "remove" to { rest -> membership(dataDir, rest, add = false) },
            ),
            help = USAGE,
        )

    private suspend fun rsvp(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = ActionSupport.address(args.positional(0, "appointment")) ?: return Output.error("bad_args", "APPOINTMENT is an naddr1… or kind:pubkey:d")
        val status = CalendarTemplates.parseStatus(args.positional(1, "status")) ?: return Output.error("bad_args", "status is accepted, declined or tentative")
        val note = args.flag("note").orEmpty()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The revision answered, when it can be found; an RSVP to an unseen appointment still names its address.
            val appointment = ActionSupport.load(ctx, ref, args)
            val template = CalendarTemplates.rsvp(ref.address, appointment?.id, ref.relays.firstOrNull(), status, note)
            val targets = RawEventSupport.relayFlag(args).ifEmpty { ctx.outboxRelays() + ref.relays }
            RawEventSupport.rejectUnknown(args)
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(
                ctx,
                signed,
                targets,
                mapOf("kind" to signed.kind, "appointment" to ref.address.toValue(), "status" to status.value, "address" to signed.address().toValue()),
            )
        }
    }

    private suspend fun membership(
        dataDir: DataDir,
        rest: Array<String>,
        add: Boolean,
    ): Int {
        val args = Args(rest)
        val calendarArg = args.positional(0, "calendar")
        val appointment = ActionSupport.address(args.positional(1, "appointment")) ?: return Output.error("bad_args", "APPOINTMENT is an naddr1… or kind:pubkey:d")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val calRef =
                RawEventSupport.resolveAddress(calendarArg, CalendarCollectionEvent.KIND, ctx.identity.pubKeyHex)
                    ?: return@use Output.error("bad_args", "CALENDAR is an naddr1…, 31924:<pubkey>:<d> or your calendar's d tag")
            if (calRef.address.pubKeyHex != ctx.identity.pubKeyHex) return@use Output.error("bad_args", "you can only edit your own calendars")
            val calendar = ActionSupport.load(ctx, calRef, args) as? CalendarCollectionEvent ?: return@use Output.error("not_found", "no calendar at ${calRef.address.toValue()}")
            val template = CalendarTemplates.toggle(calendar, appointment.address, add) ?: return@use Output.error("no_change", if (add) "already in that calendar" else "not in that calendar")
            val targets = RawEventSupport.publishTargets(ctx, args)
            RawEventSupport.rejectUnknown(args)
            val signed = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(
                ctx,
                signed,
                targets,
                mapOf("kind" to signed.kind, "calendar" to signed.address().toValue(), "appointments" to signed.calendarEventAddresses().size),
            )
        }
    }
}
