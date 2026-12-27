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
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.IcsExport
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.calendarEndSeconds
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.calendarStartSeconds
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.computeFollowsGoing
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.latestRsvpAnswers
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.upcomingFirstCalendarOrder
import com.vitorpamplona.amethyst.commons.relayClient.calendars.makeCalendarsFilter
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import java.io.File
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * `amy calendar …` — NIP-52 events, calendars and answers, built by commons' [CalendarTemplates] (the
 * app's event and calendar editors, its RSVP row and its "Add to calendar" sheet) and listed with
 * the Calendar screen's own filters and order.
 */
object CalendarCommands {
    val USAGE: String =
        """
        |amy calendar — NIP-52 calendars
        |
        |  calendar list [SCOPE] [--upcoming|--calendars]   events (31922/31923), next one first;
        |                                       --calendars lists calendars (31924) instead
        |  calendar show APPOINTMENT|CALENDAR   one event with its RSVPs, or a calendar with its events
        |  calendar rsvps APPOINTMENT           who answered, and what
        |  calendar going [--mine] [--within MIN]   upcoming events the people you follow (or, with
        |                                       --mine, you) are going to; --within: starting that soon
        |  calendar export APPOINTMENT|CALENDAR [--out FILE]   as an .ics file
        |
        |  calendar event create --title T --start WHEN [--end WHEN]
        |  calendar event edit APPOINTMENT      change only the flags given; --end= clears a field
        |      [--title T] [--start WHEN] [--end WHEN] [--tz ZONE] [--summary S] [--content TEXT]
        |      [--location A|B] [--image URL] [--hashtags a,b] [--participants USER,USER] [--geohash G]
        |  calendar create --title T [--description D] [--events APPOINTMENT,…]
        |  calendar edit CALENDAR [--title T] [--description D]
        |  calendar add CALENDAR APPOINTMENT    put an appointment in one of your calendars (31924)
        |  calendar remove CALENDAR APPOINTMENT take it out
        |  calendar rsvp APPOINTMENT accepted|declined|tentative [--note TEXT]
        |                                       your one RSVP (kind 31925) to an appointment
        |
        |SCOPE is one of --mine, --following (the default), --global, --author USER, --hashtag T or
        |--geohash G, with [--limit N] [--timeout SECS].
        |WHEN is YYYY-MM-DD for an all-day event (the end day is not part of it), else unix seconds,
        |2026-10-01T18:00 in --tz (default: this machine's zone; in an edit, the event's own), or 2026-10-01T18:00+02:00.
        |APPOINTMENT is an naddr1… or 31922|31923:<pubkey>:<d>; CALENDAR an naddr1…,
        |31924:<pubkey>:<d>, or the d tag of one of yours. --relay URL[,URL] overrides the relays.
        """.trimMargin()

    private const val VERBS = "calendar <list|show|rsvps|going|export|event|create|edit|add|remove|rsvp>"
    private val APPOINTMENT_KINDS = listOf(CalendarTimeSlotEvent.KIND, CalendarDateSlotEvent.KIND)
    private const val BAD_APPOINTMENT = "APPOINTMENT is an naddr1… or 31922|31923:<pubkey>:<d>"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "calendar",
            tail,
            VERBS,
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "rsvps" to { rest -> rsvps(dataDir, rest) },
                "going" to { rest -> going(dataDir, rest) },
                "export" to { rest -> export(dataDir, rest) },
                "event" to { rest ->
                    route(
                        "calendar event",
                        rest,
                        "calendar event <create|edit>",
                        mapOf(
                            "create" to { r -> createEvent(dataDir, r) },
                            "edit" to { r -> editEvent(dataDir, r) },
                        ),
                        help = USAGE,
                    )
                },
                "create" to { rest -> createCalendar(dataDir, rest) },
                "edit" to { rest -> editCalendar(dataDir, rest) },
                "rsvp" to { rest -> rsvp(dataDir, rest) },
                "add" to { rest -> membership(dataDir, rest, add = true) },
                "remove" to { rest -> membership(dataDir, rest, add = false) },
            ),
            help = USAGE,
        )

    // ---- reading

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args)
        val calendars = args.bool("calendars")
        val upcoming = args.bool("upcoming")
        require(!calendars || !upcoming) { "a calendar has no date: pass --upcoming or --calendars" }
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val found = scope.load(ctx, { makeCalendarsFilter(it, null) })
            val now = TimeUtils.now()
            val rows =
                if (calendars) {
                    found.addressables(listOf(CalendarCollectionEvent.KIND)).sortedByDescending { it.createdAt() ?: 0L }
                } else {
                    found
                        .addressables(APPOINTMENT_KINDS) { !upcoming || (it.calendarEndSeconds() ?: 0L) >= now }
                        .sortedWith(upcomingFirstCalendarOrder(now))
                }.take(scope.limit).mapNotNull { it.event }
            Output.emit(
                found.fields() +
                    mapOf(
                        "count" to rows.size,
                        (if (calendars) "calendars" else "events") to rows.map { row(it) },
                    ),
            )
            0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        withEvent(dataDir, rest) { ctx, args, event ->
            if (event is CalendarCollectionEvent) {
                val members = members(ctx, args, event)
                Output.emit(
                    row(event) +
                        mapOf(
                            "events" to members.map { row(it) },
                            "missing" to missing(event, members),
                        ),
                )
            } else {
                Output.emit(row(event) + ("rsvps" to answers(ctx, args, event as AddressableEvent)))
            }
            0
        }

    private suspend fun rsvps(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        withEvent(dataDir, rest) { ctx, args, event ->
            if (event !is AddressableEvent || event is CalendarCollectionEvent) return@withEvent Output.error("bad_args", BAD_APPOINTMENT)
            Output.emit(mapOf("appointment" to event.address().toValue()) + answers(ctx, args, event))
            0
        }

    /** Loads the one event or calendar the first positional names, once every flag is known to be good. */
    private suspend fun withEvent(
        dataDir: DataDir,
        rest: Array<String>,
        block: suspend (Context, Args, Event) -> Int,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "appointment or calendar")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val ref = anyRef(ctx, input) ?: return@use Output.error("bad_args", "$BAD_APPOINTMENT, or a calendar (31924)")
            val event = ActionSupport.load(ctx, ref, args) ?: return@use Output.error("not_found", "nothing at ${ref.address.toValue()}")
            block(ctx, args, event)
        }
    }

    private suspend fun going(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val scope = ListScope.parse(args, topics = false, places = false)
        val within = args.flag("within")?.let { requireNotNull(it.trim().toLongOrNull()?.takeIf { n -> n > 0 }) { "--within takes minutes" } }
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val now = TimeUtils.now()
            val found = scope.load(ctx, { makeCalendarsFilter(it, null) })
            val rsvps = found.addressables(listOf(CalendarRSVPEvent.KIND)).mapNotNull { it.event as? CalendarRSVPEvent }

            // Friends' answers point at events of people we may not follow: fetch the ones not loaded.
            val wanted = rsvps.mapNotNullTo(mutableSetOf()) { it.calendarEventAddress() }.filter { found.cache.getAddressableNoteIfExists(it)?.event == null }
            if (wanted.isNotEmpty()) {
                val relays = RawEventSupport.queryTargets(ctx, args) + rsvps.flatMap { rsvp -> rsvp.addressHints().map { it.relay } }
                loadAddresses(ctx, wanted, relays).forEach { found.loader.notes.add(it) }
            }
            val following = computeFollowsGoing(rsvps, { true }, { found.cache.getOrCreateAddressableNote(it) }, now)
            // About to start: neither running already nor later than asked, as the app's reminders pick.
            val soon = within?.let { now..now + it * 60 }
            val rows = following.upcoming.filter { going -> soon == null || going.appointment.calendarStartSeconds()?.let { it in soon } == true }.take(scope.limit)
            Output.emit(
                found.fields() +
                    mapOf(
                        "count" to rows.size,
                        "events" to rows.mapNotNull { going -> going.appointment.event?.let { row(it) + ("going" to going.attendees) } },
                        "missing" to following.unresolved.map { it.idHex },
                    ),
            )
            0
        }
    }

    private suspend fun export(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val out = args.flag("out")?.let(::File)
        val input = args.positional(0, "appointment or calendar")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val ref = anyRef(ctx, input) ?: return@use Output.error("bad_args", "$BAD_APPOINTMENT, or a calendar (31924)")
            val event = ActionSupport.load(ctx, ref, args) ?: return@use Output.error("not_found", "nothing at ${ref.address.toValue()}")
            val members = if (event is CalendarCollectionEvent) members(ctx, args, event) else listOf(event)
            val ics =
                if (event is CalendarCollectionEvent) {
                    IcsExport.calendarToIcs(event, members.map { (it as AddressableEvent).address() to it }, TimeUtils.now())
                } else {
                    IcsExport.appointmentToIcs(event, ref.address, TimeUtils.now())
                }
            val name = if (event is CalendarCollectionEvent) IcsExport.calendarFilename(event) else IcsExport.appointmentFilename(event, ref.address)
            out?.writeText(ics)
            Output.emit(
                mapOf(
                    "address" to ref.address.toValue(),
                    "events" to members.size,
                    "missing" to if (event is CalendarCollectionEvent) missing(event, members) else emptyList(),
                    "filename" to name,
                    "file" to out?.absolutePath,
                    "ics" to if (out == null) ics else null,
                ),
            )
            0
        }
    }

    // ---- writing

    private suspend fun createEvent(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val flags = EventFlags.read(args)
        val schedule = flags.schedule(null)
        require(!flags.title.isNullOrBlank()) { "--title is required" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = CalendarTemplates.appointment(flags.applyTo(CalendarTemplates.Appointment(title = ""), ctx), schedule)
            ActionSupport.sendLikeTheApp(ctx, template, relays) { row(it) }
        }
    }

    private suspend fun editEvent(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "appointment")
        val ref = appointmentRef(input) ?: return Output.error("bad_args", BAD_APPOINTMENT)
        val flags = EventFlags.read(args)
        require(!flags.isEmpty()) { "nothing to change: pass at least one of --title, --start, --end, --summary, …" }
        require(flags.title == null || flags.title.isNotBlank()) { "--title can't be blank" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (ref.address.pubKeyHex != ctx.identity.pubKeyHex) return@use Output.error("not_yours", "only the author can edit an event")
            val original = ActionSupport.load(ctx, ref, args) ?: return@use Output.error("not_found", "nothing at ${ref.address.toValue()}")
            val details = CalendarTemplates.detailsOf(original) ?: return@use Output.error("bad_args", BAD_APPOINTMENT)
            val template = CalendarTemplates.appointment(flags.applyTo(details, ctx), flags.schedule(CalendarTemplates.scheduleOf(original)), original)
            ActionSupport.sendLikeTheApp(ctx, template, relays) { row(it) }
        }
    }

    private suspend fun createCalendar(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val title = args.flag("title")
        require(!title.isNullOrBlank()) { "--title is required" }
        val description = args.flag("description").orEmpty()
        val events =
            args
                .flag("events")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.map { appointmentRef(it) ?: return Output.error("bad_args", "$BAD_APPOINTMENT: $it") }
                .orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ActionSupport.sendLikeTheApp(ctx, CalendarTemplates.calendar(title, description, events.map { it.address }), relays) { row(it) }
        }
    }

    private suspend fun editCalendar(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "calendar")
        val title = args.flag("title")
        val description = args.flag("description")
        require(title != null || description != null) { "nothing to change: pass --title or --description" }
        require(title == null || title.isNotBlank()) { "--title can't be blank" }
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return withOwnCalendar(dataDir, args, input) { ctx, calendar ->
            val template =
                CalendarTemplates.calendar(
                    title = title ?: calendar.title().orEmpty(),
                    description = description ?: calendar.content,
                    appointments = calendar.calendarEventAddresses(),
                    original = calendar,
                )
            ActionSupport.sendLikeTheApp(ctx, template, relays) { row(it) }
        }
    }

    private suspend fun membership(
        dataDir: DataDir,
        rest: Array<String>,
        add: Boolean,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "calendar")
        val appointment = appointmentRef(args.positional(1, "appointment")) ?: return Output.error("bad_args", BAD_APPOINTMENT)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return withOwnCalendar(dataDir, args, input) { ctx, calendar ->
            val template = CalendarTemplates.toggle(calendar, appointment.address, add) ?: return@withOwnCalendar Output.error("no_change", if (add) "already in that calendar" else "not in that calendar")
            ActionSupport.sendLikeTheApp(ctx, template, relays) {
                mapOf(
                    "kind" to it.kind,
                    "calendar" to (it as AddressableEvent).address().toValue(),
                    "appointments" to (it as CalendarCollectionEvent).calendarEventAddresses().size,
                )
            }
        }
    }

    private suspend fun withOwnCalendar(
        dataDir: DataDir,
        args: Args,
        input: String,
        block: suspend (Context, CalendarCollectionEvent) -> Int,
    ): Int =
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ref =
                RawEventSupport.resolveAddress(input, CalendarCollectionEvent.KIND, ctx.identity.pubKeyHex)
                    ?: return@use Output.error("bad_args", "CALENDAR is an naddr1…, 31924:<pubkey>:<d> or your calendar's d tag")
            if (ref.address.pubKeyHex != ctx.identity.pubKeyHex) return@use Output.error("bad_args", "you can only edit your own calendars")
            val calendar = ActionSupport.load(ctx, ref, args) as? CalendarCollectionEvent ?: return@use Output.error("not_found", "no calendar at ${ref.address.toValue()}")
            block(ctx, calendar)
        }

    private suspend fun rsvp(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = appointmentRef(args.positional(0, "appointment")) ?: return Output.error("bad_args", BAD_APPOINTMENT)
        val status = CalendarTemplates.parseStatus(args.positional(1, "status")) ?: return Output.error("bad_args", "status is accepted, declined or tentative")
        val note = args.flag("note").orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The revision answered, when it can be found; an RSVP to an unseen appointment still names its address.
            val appointment = ActionSupport.load(ctx, ref, args)
            val template = CalendarTemplates.rsvp(ref.address, appointment?.id, ref.relays.firstOrNull(), status, note)
            ActionSupport.sendLikeTheApp(ctx, template, relays, ref.relays + ctx.outboxRelays(), listOfNotNull(appointment)) {
                mapOf("appointment" to ref.address.toValue(), "status" to status.value, "address" to (it as AddressableEvent).address().toValue())
            }
        }
    }

    // ---- shared

    private fun appointmentRef(input: String): RawEventSupport.AddressRef? = ActionSupport.address(input)?.takeIf { it.address.kind in APPOINTMENT_KINDS }

    /** An appointment or a calendar; a bare word is the `d` tag of one of our own calendars. */
    private fun anyRef(
        ctx: Context,
        input: String,
    ): RawEventSupport.AddressRef? =
        appointmentRef(input)
            ?: if (ctx.anonymous) {
                ActionSupport.address(input)?.takeIf { it.address.kind == CalendarCollectionEvent.KIND }
            } else {
                RawEventSupport.resolveAddress(input, CalendarCollectionEvent.KIND, ctx.identity.pubKeyHex)
            }

    /** The events [calendar] lists that can be found, next one first. */
    private suspend fun members(
        ctx: Context,
        args: Args,
        calendar: CalendarCollectionEvent,
    ): List<Event> {
        val relays = RawEventSupport.queryTargets(ctx, args) + calendar.addressHints().map { it.relay }
        return loadAddresses(ctx, calendar.calendarEventAddresses().filter { it.kind in APPOINTMENT_KINDS }, relays)
            .sortedBy { startOf(it) }
    }

    private suspend fun loadAddresses(
        ctx: Context,
        addresses: Collection<Address>,
        relays: Set<NormalizedRelayUrl>,
    ): List<Event> {
        if (addresses.isEmpty()) return emptyList()
        val filters =
            addresses.groupBy { it.kind to it.pubKeyHex }.map { (who, list) ->
                Filter(kinds = listOf(who.first), authors = listOf(who.second), tags = mapOf("d" to list.map { it.dTag }))
            }
        ctx.drain(relays.associateWith { filters })
        val wanted = addresses.toSet()
        return filters
            .flatMap { ctx.store.query<Event>(it) }
            .filter { (it as? AddressableEvent)?.address() in wanted }
            .groupBy { (it as AddressableEvent).address() }
            .map { (_, versions) -> versions.maxBy { it.createdAt } }
    }

    private fun missing(
        calendar: CalendarCollectionEvent,
        found: List<Event>,
    ): List<String> {
        val have = found.mapTo(HashSet()) { (it as AddressableEvent).address() }
        return calendar.calendarEventAddresses().filterNot { it in have }.map { it.toValue() }
    }

    /** Everyone's newest answer to [event], from where answers are sent: its host's inbox and the relays we read. */
    private suspend fun answers(
        ctx: Context,
        args: Args,
        event: AddressableEvent,
    ): Map<String, Any?> {
        val filter = Filter(kinds = listOf(CalendarRSVPEvent.KIND), tags = mapOf("a" to listOf(event.address().toValue())))
        val rsvps = ActionSupport.collect<CalendarRSVPEvent>(ctx, args, filter, ActionSupport.inboxesOf(ctx, args, listOf(event.address().pubKeyHex)))
        val latest = latestRsvpAnswers(rsvps).values.sortedByDescending { it.createdAt }

        fun count(status: RSVPStatusTag.STATUS) = latest.count { it.status() == status }
        return mapOf(
            "count" to latest.size,
            "accepted" to count(RSVPStatusTag.STATUS.ACCEPTED),
            "tentative" to count(RSVPStatusTag.STATUS.TENTATIVE),
            "declined" to count(RSVPStatusTag.STATUS.DECLINED),
            "answers" to
                latest.map {
                    mapOf(
                        "pubkey" to it.pubKey,
                        "status" to it.status()?.value,
                        "note" to it.content.ifBlank { null },
                        "freebusy" to it.freebusy()?.value,
                        "created_at" to it.createdAt,
                        "event_id" to it.id,
                    )
                },
        )
    }

    private fun startOf(event: Event): Long =
        when (event) {
            is CalendarTimeSlotEvent -> event.start() ?: Long.MAX_VALUE
            is CalendarDateSlotEvent -> runCatching { LocalDate.parse(event.start()).atStartOfDay(ZoneId.systemDefault()).toEpochSecond() }.getOrDefault(Long.MAX_VALUE)
            else -> Long.MAX_VALUE
        }

    /** One event or calendar as every verb here prints it. */
    private fun row(event: Event): Map<String, Any?> {
        val address = (event as AddressableEvent).address()
        val common =
            mapOf(
                "id" to event.id,
                "kind" to event.kind,
                "address" to address.toValue(),
                "naddr" to ActionSupport.naddr(event),
                "author" to event.pubKey,
                "created_at" to event.createdAt,
            )
        return common +
            when (event) {
                is CalendarTimeSlotEvent -> {
                    mapOf("title" to event.title(), "all_day" to false, "start" to event.start(), "end" to event.end(), "start_tz" to event.startTzId(), "end_tz" to event.endTzId()) +
                        about(event, event.summary(), event.locations(), event.geohash(), event.image(), event.hashtags(), event.participantKeys())
                }

                is CalendarDateSlotEvent -> {
                    mapOf("title" to event.title(), "all_day" to true, "start_date" to event.start(), "end_date" to event.end()) +
                        about(event, event.summary(), event.locations(), event.geohash(), event.image(), event.hashtags(), event.participantKeys())
                }

                is CalendarCollectionEvent -> {
                    mapOf("title" to event.title(), "description" to event.content, "appointments" to event.calendarEventAddresses().map { it.toValue() })
                }

                else -> {
                    emptyMap()
                }
            }
    }

    private fun about(
        event: Event,
        summary: String?,
        locations: List<String>,
        geohash: String?,
        image: String?,
        hashtags: List<String>,
        participants: List<HexKey>,
    ) = mapOf(
        "summary" to summary,
        "content" to event.content,
        "locations" to locations,
        "geohash" to geohash,
        "image" to image,
        "hashtags" to hashtags.distinct(),
        "participants" to participants,
    )

    /** What `event create` and `event edit` can set; null is "not given", blank is "take it out". */
    private class EventFlags(
        val title: String?,
        val startText: String?,
        val endText: String?,
        val clearEnd: Boolean,
        val zone: ZoneId?,
        val summary: String?,
        val content: String?,
        val locations: List<String>?,
        val image: String?,
        val hashtags: List<String>?,
        val participants: List<String>?,
        val geohash: String?,
    ) {
        fun isEmpty() = !clearEnd && listOf(title, startText, endText, zone, summary, content, locations, image, hashtags, participants, geohash).all { it == null }

        suspend fun applyTo(
            details: CalendarTemplates.Appointment,
            ctx: Context,
        ) = details.copy(
            title = title ?: details.title,
            summary = summary ?: details.summary,
            description = content ?: details.description,
            locations = locations ?: details.locations,
            imageUrl = image ?: details.imageUrl,
            hashtags = hashtags ?: details.hashtags,
            participants = participants?.map { ctx.requireUserHex(it) } ?: details.participants,
            geohash = geohash ?: details.geohash,
        )

        /** The dates given, over [current]'s; checked the way the app's form does. */
        fun schedule(current: CalendarTemplates.Schedule?): CalendarTemplates.Schedule {
            // A bare local time is in the zone the event keeps, so an edit from elsewhere moves it by what was asked.
            val timedNow = current as? CalendarTemplates.Schedule.Timed
            val start = startText?.let { When.parse(it, "--start", zone ?: zoneOf(timedNow?.startTzId)) }
            val end = endText?.let { When.parse(it, "--end", zone ?: zoneOf(timedNow?.endTzId ?: timedNow?.startTzId)) }
            val from = start ?: current?.let { When.startOf(it) } ?: throw IllegalArgumentException("--start is required")
            val to = if (clearEnd) null else end ?: current?.let { When.endOf(it) }
            if (current != null) {
                val allDay = current is CalendarTemplates.Schedule.AllDay
                require((from is When.Day) == allDay) { "this is ${if (allDay) "an all-day" else "a timed"} event, and that can't change: create a new one instead" }
            }
            return when (from) {
                is When.Day -> {
                    require(to is When.Day?) { "--start is a day, so --end must be one too" }
                    require(zone == null) { "--tz is for timed events" }
                    require(to == null || !to.date.isBefore(from.date)) { "--end is before --start" }
                    CalendarTemplates.Schedule.AllDay(from.date.toString(), to?.date?.toString())
                }

                is When.Moment -> {
                    require(to is When.Moment?) { "--start is a time, so --end must be one too" }
                    require(to == null || to.seconds >= from.seconds) { "--end is before --start" }
                    val timed = current as? CalendarTemplates.Schedule.Timed
                    val startZone = zone?.id ?: if (timed != null) timed.startTzId else ZoneId.systemDefault().id
                    val endZone = zone?.id ?: if (timed != null) timed.endTzId else startZone
                    CalendarTemplates.Schedule.Timed(from.seconds, to?.seconds, startZone, endZone)
                }
            }
        }

        companion object {
            fun read(args: Args): EventFlags {
                val zone = args.flag("tz")?.let { runCatching { ZoneId.of(it.trim()) }.getOrNull() ?: throw IllegalArgumentException("--tz is an IANA zone such as Europe/Lisbon") }
                val end = args.flag("end")
                val geohash = args.flag("geohash")?.trim()?.lowercase()
                require(geohash.isNullOrEmpty() || GeoHashTag.isGeohash(geohash)) { "--geohash must be a geohash" }
                val start = args.flag("start")
                // A bad one is refused before anything is opened.
                start?.let { When.parse(it, "--start", zone) }
                end?.takeIf { it.isNotBlank() }?.let { When.parse(it, "--end", zone) }
                return EventFlags(
                    title = args.flag("title"),
                    startText = start,
                    endText = end?.takeIf { it.isNotBlank() },
                    clearEnd = end != null && end.isBlank(),
                    zone = zone,
                    summary = args.flag("summary"),
                    content = args.flag("content"),
                    locations = args.flag("location")?.let { words(it, '|') },
                    image = args.flag("image"),
                    hashtags = args.flag("hashtags")?.let { words(it, ',').map { tag -> tag.removePrefix("#") } },
                    participants = args.flag("participants")?.let { words(it, ',') },
                    geohash = geohash,
                )
            }

            /** Null (this machine's) without one, or when another client wrote one Java doesn't know. */
            private fun zoneOf(id: String?): ZoneId? = id?.let { runCatching { ZoneId.of(it) }.getOrNull() }

            private fun words(
                raw: String,
                separator: Char,
            ) = raw.split(separator).map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    /** A day, for an all-day event, or a moment. */
    private sealed interface When {
        class Day(
            val date: LocalDate,
        ) : When

        class Moment(
            val seconds: Long,
        ) : When

        companion object {
            fun parse(
                raw: String,
                flag: String,
                zone: ZoneId?,
            ): When {
                val text = raw.trim()
                require(!DAY_WITHOUT_DASHES.matches(text)) { "$flag: write the day $text as ${text.take(4)}-${text.substring(4, 6)}-${text.takeLast(2)}" }
                text.toLongOrNull()?.let { return Moment(it) }
                val local = zone ?: ZoneId.systemDefault()
                return attempt { Day(LocalDate.parse(text)) }
                    ?: attempt { Moment(OffsetDateTime.parse(text).toEpochSecond()) }
                    ?: attempt { Moment(Instant.parse(text).epochSecond) }
                    ?: attempt { Moment(LocalDateTime.parse(text.replace(' ', 'T')).atZone(local).toEpochSecond()) }
                    ?: throw IllegalArgumentException("$flag expects YYYY-MM-DD, YYYY-MM-DDTHH:MM or unix seconds, got '$raw'")
            }

            /** As unix seconds, eight digits are a day of 1970 to 1973. */
            private val DAY_WITHOUT_DASHES = Regex("""\d{8}""")

            private fun attempt(read: () -> When): When? =
                try {
                    read()
                } catch (_: DateTimeException) {
                    null
                }

            fun startOf(schedule: CalendarTemplates.Schedule): When? =
                when (schedule) {
                    is CalendarTemplates.Schedule.AllDay -> day(schedule.start)
                    is CalendarTemplates.Schedule.Timed -> Moment(schedule.start)
                }

            fun endOf(schedule: CalendarTemplates.Schedule): When? =
                when (schedule) {
                    is CalendarTemplates.Schedule.AllDay -> schedule.end?.let(::day)
                    is CalendarTemplates.Schedule.Timed -> schedule.end?.let(::Moment)
                }

            private fun day(iso: String) = attempt { Day(LocalDate.parse(iso)) }
        }
    }
}
