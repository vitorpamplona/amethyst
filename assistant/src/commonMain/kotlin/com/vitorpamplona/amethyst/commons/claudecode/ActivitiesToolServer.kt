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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.rsvpDTagFor
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import com.vitorpamplona.quartz.nip52Calendar.appt.day.locations as dayLocations
import com.vitorpamplona.quartz.nip52Calendar.appt.day.summary as daySummary
import com.vitorpamplona.quartz.nip52Calendar.appt.time.locations as timeLocations
import com.vitorpamplona.quartz.nip52Calendar.appt.time.summary as timeSummary

/**
 * The things people do together on Nostr beyond notes: publish a calendar event and RSVP to one,
 * follow everyone in a follow pack, add or remove an emoji pack, and show or hide a badge on the
 * profile. Each action runs what the app's own button runs and asks the user every time
 * ([ALWAYS_ASK]); read_badges, which lists the badges awarded to the user, runs without asking.
 * Live stream chat is amethyst-messages' (a stream is a conversation there), and browsing calendar
 * events, audio rooms, follow packs, badges and the rest is read_feed's.
 */
class ActivitiesToolServer(
    private val accountOf: () -> Account,
) : HostToolServer,
    ApprovalCards,
    UndoableTools {
    private val undoLog = UndoLog(NAME)

    override fun undoOf(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = undoLog.undoOf(tool, arguments)

    override fun takeUndo(
        tool: String,
        arguments: JsonObject,
    ): UndoStep? = undoLog.takeUndo(tool, arguments)

    constructor(accountViewModel: BaseAccountViewModel) : this({ accountViewModel.account })

    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountOf()

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in ALWAYS_ASK && !account.isWriteable()) return readOnlyRefusal()
        return undoLog.record(tool, arguments) { run(tool, arguments) }
    }

    private suspend fun run(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult =
        when (tool) {
            CREATE_EVENT -> createEvent(arguments)
            RSVP -> rsvp(arguments)
            FOLLOW_PACK -> followPack(arguments)
            ADD_EMOJI_PACK -> emojiPack(arguments, add = true)
            REMOVE_EMOJI_PACK -> emojiPack(arguments, add = false)
            READ_BADGES -> readBadges(arguments)
            ACCEPT_BADGE -> badge(arguments, accept = true)
            REMOVE_BADGE -> badge(arguments, accept = false)
            else -> HostToolResult("No tool named $tool", isError = true)
        }

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        val target by lazy { titledCard(arguments.string(targetArgOf(tool))) }
        return when (tool) {
            CREATE_EVENT -> {
                val zone = zoneOf(arguments) ?: arguments.string("time_zone").orEmpty()

                fun shown(text: String?) = text?.trim()?.takeIf { it.isNotEmpty() }?.let { verbatim(if (timeOf(it) is CalendarTime.Local) "$it ($zone)" else it) }
                cardOf(
                    phrase(CardKey.CALENDAR_CREATE, quoted(arguments.string("title").orEmpty().trim()), shown(arguments.string("start")) ?: phrase(CardKey.AN_UNCLEAR_TIME)),
                    shown(arguments.string("end"))?.let { phrase(CardKey.CALENDAR_ENDS, it) },
                    arguments.string("location")?.takeIf { it.isNotBlank() }?.let { phrase(CardKey.CALENDAR_LOCATION, verbatim(it.trim())) },
                    arguments.string("summary")?.takeIf { it.isNotBlank() }?.let { phrase(CardKey.EVENT_CONTENT, verbatim(it.trim())) },
                )
            }

            RSVP -> {
                when (statusOf(arguments.string("status"))) {
                    RSVPStatusTag.STATUS.ACCEPTED -> cardOf(phrase(CardKey.RSVP_ACCEPTED, target))
                    RSVPStatusTag.STATUS.DECLINED -> cardOf(phrase(CardKey.RSVP_DECLINED, target))
                    RSVPStatusTag.STATUS.TENTATIVE -> cardOf(phrase(CardKey.RSVP_TENTATIVE, target))
                    null -> null
                }
            }

            FOLLOW_PACK -> {
                val pack = account.cachedNote(arguments.string("pack"))
                val event = pack?.event
                if (event == null || !isPack(event)) {
                    cardOf(phrase(CardKey.FOLLOW_PACK_ALL, target))
                } else {
                    cardOf(counted(CardCountKey.FOLLOW_PACK, newPeopleIn(event).size, target))
                }
            }

            ADD_EMOJI_PACK -> {
                cardOf(phrase(CardKey.EMOJI_PACK_ADD, target))
            }

            REMOVE_EMOJI_PACK -> {
                cardOf(phrase(CardKey.EMOJI_PACK_REMOVE, target))
            }

            ACCEPT_BADGE -> {
                cardOf(phrase(CardKey.BADGE_ACCEPT, badgeCard(arguments)))
            }

            REMOVE_BADGE -> {
                cardOf(phrase(CardKey.BADGE_REMOVE, badgeCard(arguments)))
            }

            else -> {
                null
            }
        }
    }

    // ---- calendar ----

    private suspend fun createEvent(arguments: JsonObject): HostToolResult {
        val title = arguments.string("title")?.trim()?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give the event a title.", isError = true)
        val start = timeOf(arguments.string("start")) ?: return HostToolResult(TIME_HINT, isError = true)
        val endText = arguments.string("end")?.trim()?.takeIf { it.isNotEmpty() }
        val end = endText?.let { timeOf(it) ?: return HostToolResult(TIME_HINT, isError = true) }
        val summary = arguments.string("summary")?.trim()?.takeIf { it.isNotEmpty() }
        val location = arguments.string("location")?.trim()?.takeIf { it.isNotEmpty() }
        val zone = zoneOf(arguments) ?: return HostToolResult("Amethyst doesn't know the time zone “${arguments.string("time_zone")}”. Give an IANA name such as Europe/Lisbon.", isError = true)
        val offsetAt = { at: Long -> LocalClock.utcOffsetSeconds(zone, at) ?: 0L }

        val template =
            if (start is CalendarTime.Day) {
                val endDay = end?.let { it as? CalendarTime.Day ?: return HostToolResult("An all-day event ends on a day too (YYYY-MM-DD).", isError = true) }
                if (endDay != null && endDay.date < start.date) return HostToolResult("The event ends before it starts.", isError = true)
                CalendarDateSlotEvent.build(title = title, start = start.date.ymd(), end = endDay?.date?.ymd(), content = summary.orEmpty()) {
                    summary?.let { daySummary(it) }
                    location?.let { dayLocations(listOf(it)) }
                }
            } else {
                val startsAt = unixOf(start, offsetAt)
                val endsAt = end?.let { if (it is CalendarTime.Day) return HostToolResult("A timed event ends at a time too (YYYY-MM-DDTHH:MM).", isError = true) else unixOf(it, offsetAt) }
                if (endsAt != null && endsAt < startsAt) return HostToolResult("The event ends before it starts.", isError = true)
                CalendarTimeSlotEvent.build(title = title, start = startsAt, end = endsAt, startTzId = zone, endTzId = zone, content = summary.orEmpty()) {
                    summary?.let { timeSummary(it) }
                    location?.let { timeLocations(listOf(it)) }
                }
            }
        var published: Address? = null
        return act({ "Published the calendar event “$title”: ${published?.let { NAddress.create(it.kind, it.pubKeyHex, it.dTag, emptyList()) }}." }) {
            published = (account.signAndComputeBroadcast(template) as? AddressableEvent)?.address()
        }
    }

    private suspend fun rsvp(arguments: JsonObject): HostToolResult {
        val status = statusOf(arguments.string("status")) ?: return HostToolResult("`status` is accepted, declined or tentative.", isError = true)
        val note = findAddressable(arguments.string("event")) as? AddressableNote ?: return unknownNote(arguments.string("event"))
        val event = note.event
        if (event !is CalendarTimeSlotEvent && event !is CalendarDateSlotEvent) return HostToolResult("That isn't a calendar event. read_calendar_events lists them.", isError = true)
        val target = note.address
        val relay = note.relays.firstOrNull()
        val template =
            CalendarRSVPEvent.build(
                calendarEventAddress = ATag(target, relay),
                status = status,
                calendarEventId = ETag(event.id, relay, target.pubKeyHex),
                calendarEventAuthor = PTag(target.pubKeyHex),
                dTag = rsvpDTagFor(target),
            )
        return act({ "Answered “${ReadingToolServer.titleOf(event) ?: noteIdOf(note)}”: ${status.value}." }) { account.signAndComputeBroadcast(template) }
    }

    // ---- packs ----

    private suspend fun followPack(arguments: JsonObject): HostToolResult {
        val pack = account.findNote(arguments.string("pack")) ?: return unknownNote(arguments.string("pack"))
        val event = pack.event
        if (event == null || !isPack(event)) return HostToolResult("That isn't a follow pack or a people list. read_feed with feed=follow_packs lists packs.", isError = true)
        val people = newPeopleIn(event)
        val name = ReadingToolServer.titleOf(event)?.let { "“$it”" } ?: noteIdOf(pack)
        if (people.isEmpty()) return HostToolResult("You already follow everyone in $name.")
        return act({ "Followed ${plural(people.size, "person", "people")} from $name." }) { account.follow(people.map { account.cache.getOrCreateUser(it) }) }
    }

    private suspend fun emojiPack(
        arguments: JsonObject,
        add: Boolean,
    ): HostToolResult {
        val pack = findAddressable(arguments.string("pack")) ?: return unknownNote(arguments.string("pack"))
        val event = pack.event as? EmojiPackEvent ?: return HostToolResult("That isn't an emoji pack (kind ${EmojiPackEvent.KIND}).", isError = true)
        val name = "“${event.titleOrName() ?: event.dTag()}”"
        // Right after login the list may not be here yet: asked first, so "not in your list" is true.
        if (account.emoji.getEmojiList() == null) {
            account.fetchIntoCache(account.outboxRelays.flow.value + account.lookupRelays(), Filter(kinds = listOf(EmojiListEvent.KIND), authors = listOf(account.signer.pubKey), limit = 1))
        }
        val has =
            pack is AddressableNote && pack.address.toValue() in
                account.emoji
                    .getEmojiList()
                    ?.emojiPackIds()
                    .orEmpty()
        if (add && has) return HostToolResult("$name is already in your emoji list.")
        if (!add && !has) return HostToolResult("$name isn't in your emoji list.")
        return if (add) {
            var added = false
            val result = act({ if (added) "Added the emoji pack $name." else "" }) { added = account.addEmojiPack(pack) }
            if (!result.isError && !added) HostToolResult("Not done: your emoji list hasn't loaded and no relay said whether you have one, so adding would replace it. Try again in a moment.", isError = true) else result
        } else {
            act({ "Removed the emoji pack $name." }) { account.removeEmojiPack(pack) }
        }
    }

    // ---- badges ----

    private suspend fun readBadges(arguments: JsonObject): HostToolResult {
        val me = account.signer.pubKey
        val limit = limitOf(arguments, DEFAULT_BADGES, MAX_BADGES)
        val awardsFilter = Filter(kinds = listOf(BadgeAwardEvent.KIND), tags = mapOf("p" to listOf(me)), limit = limit)
        account.fetchIntoCache(account.lookupRelays() + account.notificationRelays.flow.value, awardsFilter)
        loadMyBadges(force = true)
        val awards =
            withContext(Dispatchers.Default) {
                account.cache
                    .findNotesMatching(listOf(awardsFilter), account.hiddenUsers.flow.value)
                    .mapNotNull { it.event as? BadgeAwardEvent }
                    .filter { me in it.awardeeIds() }
                    .sortedByDescending { it.createdAt }
                    .take(limit)
            }
        if (awards.isEmpty()) return HostToolResult("No badges have been awarded to you on the relays the app reads.")
        val missing =
            awards
                .flatMap { it.awardDefinition() }
                .filter { account.cache.getAddressableNoteIfExists(it)?.event == null }
                .distinct()
                .take(MAX_BADGES)
        if (missing.isNotEmpty()) {
            val filters = missing.map { Filter(kinds = listOf(it.kind), authors = listOf(it.pubKeyHex), tags = mapOf("d" to listOf(it.dTag)), limit = 1) }
            account.loadIntoCache(account.lookupRelays().associateWith { filters })
        }
        val accepted = acceptedAwardIds()
        return HostToolResult(
            "Badges awarded to you (shown on your profile: yes/no):\n\n" +
                awards.joinToString("\n") { award ->
                    val definition = definitionOf(award)
                    val name = definition?.name() ?: award.awardDefinition().firstOrNull()?.dTag ?: "a badge"
                    val from = account.cache.getOrCreateUser(award.pubKey).toBestDisplayName()
                    "${noteIdOf(award)} · “$name” from $from · ${agoOf(award.createdAt)} · on profile: ${if (award.id in accepted) "yes" else "no"}"
                },
        )
    }

    private suspend fun badge(
        arguments: JsonObject,
        accept: Boolean,
    ): HostToolResult {
        val award = account.findNote(arguments.string("award"))?.event as? BadgeAwardEvent ?: return HostToolResult("Give the badge award's note1… id, from read_badges.", isError = true)
        if (account.signer.pubKey !in award.awardeeIds()) return HostToolResult("That badge wasn't awarded to the user.", isError = true)
        loadMyBadges(force = false)
        val shown = award.id in acceptedAwardIds()
        val name = definitionOf(award)?.name()?.let { "“$it”" } ?: "the badge"
        if (accept && shown) return HostToolResult("$name is already on your profile.")
        if (!accept && !shown) return HostToolResult("$name isn't on your profile.")
        if (!accept) return act({ "Took $name off your profile." }) { account.removeAcceptedBadge(award) }
        val definition = definitionOf(award) ?: loadDefinition(award) ?: return HostToolResult("Could not load the badge's definition, so it can't be shown yet.", isError = true)
        return act({ "Put $name on your profile." }) { account.addAcceptedBadge(award, definition) }
    }

    /** The user's profile badges, from the relays unless [force] is false and the cache has them. */
    private suspend fun loadMyBadges(force: Boolean) {
        val me = account.signer.pubKey
        val cached =
            account.cache.getAddressableNoteIfExists(ProfileBadgesEvent.createAddress(me))?.event != null ||
                account.cache.getAddressableNoteIfExists(AcceptedBadgeSetEvent.createAddress(me))?.event != null
        if (cached && !force) return
        account.fetchIntoCache(
            account.outboxRelays.flow.value + account.lookupRelays(),
            Filter(kinds = listOf(ProfileBadgesEvent.KIND, AcceptedBadgeSetEvent.KIND), authors = listOf(me), limit = 2),
        )
    }

    /**
     * The note [text] names, filed by address when it is an addressable event: a calendar event or
     * a pack named by its nevent1… id is the same one the app's lists and RSVPs point at.
     */
    private suspend fun findAddressable(text: String?): Note? {
        val note = account.findNote(text) ?: return null
        if (note is AddressableNote) return note
        val event = note.event as? AddressableEvent ?: return note
        return account.cache.getAddressableNoteIfExists(event.address())?.takeIf { it.event != null } ?: note
    }

    private fun acceptedAwardIds(): Set<String> {
        val me = account.signer.pubKey
        val profile = account.cache.getAddressableNoteIfExists(ProfileBadgesEvent.createAddress(me))?.event as? ProfileBadgesEvent
        val old = account.cache.getAddressableNoteIfExists(AcceptedBadgeSetEvent.createAddress(me))?.event as? AcceptedBadgeSetEvent
        return (profile?.badgeAwardEvents() ?: old?.badgeAwardEvents()).orEmpty().map { it.eventId }.toSet()
    }

    private fun definitionOf(award: BadgeAwardEvent): BadgeDefinitionEvent? = award.awardDefinition().firstNotNullOfOrNull { account.cache.getAddressableNoteIfExists(it)?.event as? BadgeDefinitionEvent }

    private suspend fun loadDefinition(award: BadgeAwardEvent): BadgeDefinitionEvent? {
        val address = award.awardDefinition().firstOrNull() ?: return null
        account.fetchIntoCache(account.lookupRelays(), Filter(kinds = listOf(address.kind), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag)), limit = 1))
        return definitionOf(award)
    }

    private fun badgeCard(arguments: JsonObject): CardText {
        val award = account.cachedNote(arguments.string("award"))?.event as? BadgeAwardEvent
        award?.let { definitionOf(it)?.name() }?.let { return quoted(it) }
        // The definition isn't here yet: its d tag is the badge's id, often its name in a slug.
        award?.awardDefinition()?.firstOrNull()?.let { return quoted(it.dTag) }
        return titledCard(arguments.string("award"))
    }

    // ---- shared ----

    private fun newPeopleIn(event: Event): List<String> {
        val me = account.signer.pubKey
        return event.tags
            .taggedUserIds()
            .distinct()
            .filter { it != me && !account.isFollowing(it) }
            .take(MAX_PACK)
    }

    private suspend fun act(
        done: () -> String,
        action: suspend () -> Unit,
    ): HostToolResult =
        try {
            withContext(Dispatchers.IO) { action() }
            // Undoable with the call's own input: each of these changes just what it names.
            markChanged()
            HostToolResult(done())
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignerExceptions) {
            HostToolResult("The signer didn't sign it (${e.message ?: e::class.simpleName}). Nothing was sent.", isError = true)
        } catch (e: UserNoticeException) {
            noticeRefusal(e, PRIVATE_REFUSAL)
        } catch (e: Exception) {
            Log.w(TAG, "An activity failed", e)
            HostToolResult("It failed: ${e.message ?: e::class.simpleName}.", isError = true)
        }

    /** A note for a card: its title quoted when it has one (a calendar event, a pack, a badge), else the note card. */
    private fun titledCard(text: String?): CardText {
        val note = account.cachedNote(text)
        note?.event?.let { ReadingToolServer.titleOf(it) }?.let { return quoted(it) }
        // Not loaded yet: an address still says which one by its d tag.
        if (note?.event == null) (noteRefOf(text) as? NoteRef.Addr)?.let { return quoted(it.address.dTag) }
        return noteCard(note)
    }

    /** The zone [arguments]' wall-clock times are in: its time_zone when the platform knows it, else the device's; null for an unknown one. */
    private fun zoneOf(arguments: JsonObject): String? {
        val given = arguments.string("time_zone")?.trim()?.takeIf { it.isNotEmpty() } ?: return LocalClock.zoneId()
        return given.takeIf { LocalClock.utcOffsetSeconds(it, TimeUtils.now()) != null }
    }

    /** A day, or a moment written with or without its offset from UTC. */
    sealed interface CalendarTime {
        data class Day(
            val date: SearchDate,
        ) : CalendarTime

        /** A wall-clock time on [date], in the device's time zone. */
        data class Local(
            val date: SearchDate,
            val secondOfDay: Int,
        ) : CalendarTime

        data class At(
            val unixSeconds: Long,
        ) : CalendarTime
    }

    companion object {
        const val NAME = "amethyst-activities"
        const val CREATE_EVENT = "create_calendar_event"
        const val RSVP = "rsvp_to_calendar_event"
        const val FOLLOW_PACK = "follow_everyone_in_pack"
        const val ADD_EMOJI_PACK = "add_emoji_pack"
        const val REMOVE_EMOJI_PACK = "remove_emoji_pack"
        const val READ_BADGES = "read_badges"
        const val ACCEPT_BADGE = "show_badge_on_profile"
        const val REMOVE_BADGE = "remove_badge_from_profile"
        private const val TAG = "ActivitiesToolServer"

        private const val DEFAULT_BADGES = 30
        private const val MAX_BADGES = 100
        private const val MAX_PACK = 500
        private const val DAY = 86_400L
        private const val PRIVATE_REFUSAL = "Not done: it would name a private note on public relays."
        private const val TIME_HINT = "Give times as YYYY-MM-DD for an all-day event, or YYYY-MM-DDTHH:MM in the user's time zone (or with Z or ±HH:MM)."

        val READ_ONLY_TOOLS = listOf(READ_BADGES)

        val ALWAYS_ASK = setOf(CREATE_EVENT, RSVP, FOLLOW_PACK, ADD_EMOJI_PACK, REMOVE_EMOJI_PACK, ACCEPT_BADGE, REMOVE_BADGE)

        private fun targetArgOf(tool: String) =
            when (tool) {
                RSVP -> "event"
                ACCEPT_BADGE, REMOVE_BADGE -> "award"
                else -> "pack"
            }

        private fun isPack(event: Event) = event is StarterPackEvent || event is FollowSetEvent

        fun statusOf(text: String?): RSVPStatusTag.STATUS? {
            val wanted = text?.trim()?.lowercase() ?: return null
            return when (wanted) {
                "going", "yes" -> RSVPStatusTag.STATUS.ACCEPTED
                "not going", "no" -> RSVPStatusTag.STATUS.DECLINED
                "maybe" -> RSVPStatusTag.STATUS.TENTATIVE
                else -> RSVPStatusTag.STATUS.entries.firstOrNull { it.value == wanted }
            }
        }

        /**
         * What [text] names: `YYYY-MM-DD` a day; `YYYY-MM-DDTHH:MM[:SS]` a wall-clock time in the
         * device's zone; the same followed by `Z` or `±HH:MM` a moment. Null for anything else.
         */
        fun timeOf(text: String?): CalendarTime? {
            val s = text?.trim()?.replace(' ', 'T') ?: return null
            if (s.length == 10) return SearchDate.parse(s)?.let { CalendarTime.Day(it) }
            if (s.length < 16 || s[10] != 'T') return null
            val date = SearchDate.parse(s.substring(0, 10)) ?: return null
            val rest = s.substring(11)
            val clockEnd = rest.indexOfFirst { it == 'Z' || it == 'z' || it == '+' || it == '-' }.let { if (it < 0) rest.length else it }
            val clock = rest.substring(0, clockEnd).split(':')
            if (clock.size !in 2..3 || clock.any { it.length != 2 || !it.all(Char::isDigit) }) return null
            val (h, m) = clock[0].toInt() to clock[1].toInt()
            val sec = clock.getOrNull(2)?.toInt() ?: 0
            if (h > 23 || m > 59 || sec > 59) return null
            val secondOfDay = h * 3600 + m * 60 + sec
            val zone = rest.substring(clockEnd)
            if (zone.isEmpty()) return CalendarTime.Local(date, secondOfDay)
            val offset =
                if (zone.equals("Z", ignoreCase = true)) {
                    0
                } else {
                    val parts = zone.substring(1).split(':')
                    if (parts.size != 2 || parts.any { it.length != 2 || !it.all(Char::isDigit) }) return null
                    val minutes = parts[0].toInt() * 60 + parts[1].toInt()
                    if (minutes > 18 * 60) return null
                    (if (zone[0] == '-') -minutes else minutes) * 60
                }
            return CalendarTime.At(date.daysFromEpoch() * DAY + secondOfDay - offset)
        }

        /**
         * The unix second [time] names. A wall-clock time takes the zone's offset at that moment:
         * the offset read at the naive UTC reading, then read again where that lands, so a time
         * on the far side of a clock change gets that side's offset.
         */
        fun unixOf(
            time: CalendarTime,
            offsetAt: (Long) -> Long = LocalClock::utcOffsetSeconds,
        ): Long =
            when (time) {
                is CalendarTime.At -> {
                    time.unixSeconds
                }

                is CalendarTime.Day -> {
                    time.date.daysFromEpoch() * DAY - offsetAt(time.date.daysFromEpoch() * DAY)
                }

                is CalendarTime.Local -> {
                    val naive = time.date.daysFromEpoch() * DAY + time.secondOfDay
                    naive - offsetAt(naive - offsetAt(naive))
                }
            }

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val NAADDR = "naddr1…, nostr:naddr1… or its note1…/nevent1… id"

        val TOOLS =
            listOf(
                HostTool(
                    CREATE_EVENT,
                    "Publishes a calendar event (NIP-52) as the user: an all-day event when start is a day (YYYY-MM-DD), else a timed one (YYYY-MM-DDTHH:MM, in time_zone, else the user's own zone, unless it ends in Z or ±HH:MM). Give time_zone for an event elsewhere, as people write its local time. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"title":{"type":"string"},"start":{"type":"string"},"end":{"type":"string"},"location":{"type":"string"},"summary":{"type":"string","description":"What it is about"},"time_zone":{"type":"string","description":"The IANA zone the times are in, such as Europe/Lisbon"}},"required":["title","start"]}""",
                    ),
                ),
                HostTool(
                    RSVP,
                    "Answers a calendar event's invitation publicly: accepted (going), declined (not going) or tentative (maybe). A new answer replaces the user's earlier one. The user approves it.",
                    schema("""{"type":"object","properties":{"event":{"type":"string","description":"The calendar event: $NAADDR"},"status":{"type":"string","enum":["accepted","declined","tentative"]}},"required":["event","status"]}"""),
                ),
                HostTool(
                    FOLLOW_PACK,
                    "Follows everyone in a follow pack or people list whom the user doesn't follow yet, in one change to their follow list. The user approves it.",
                    schema("""{"type":"object","properties":{"pack":{"type":"string","description":"The follow pack: $NAADDR"}},"required":["pack"]}"""),
                ),
                HostTool(
                    ADD_EMOJI_PACK,
                    "Adds an emoji pack to the user's emoji list, so its emoji show in their reactions and composer. The user approves it.",
                    schema("""{"type":"object","properties":{"pack":{"type":"string","description":"The emoji pack: $NAADDR"}},"required":["pack"]}"""),
                ),
                HostTool(REMOVE_EMOJI_PACK, "Removes an emoji pack from the user's emoji list. The user approves it.", schema("""{"type":"object","properties":{"pack":{"type":"string","description":"The emoji pack: $NAADDR"}},"required":["pack"]}""")),
                HostTool(
                    READ_BADGES,
                    "Lists the badges awarded to the user, newest first, with each award's id, the badge's name, who gave it and whether it is on their profile.",
                    schema("""{"type":"object","properties":{"limit":{"type":"integer","minimum":1,"maximum":$MAX_BADGES}}}"""),
                ),
                HostTool(
                    ACCEPT_BADGE,
                    "Shows a badge awarded to the user on their profile (accepts it). The user approves it.",
                    schema("""{"type":"object","properties":{"award":{"type":"string","description":"The award's note1… id, from read_badges"}},"required":["award"]}"""),
                ),
                HostTool(
                    REMOVE_BADGE,
                    "Takes a badge off the user's profile. The user approves it.",
                    schema("""{"type":"object","properties":{"award":{"type":"string","description":"The award's note1… id, from read_badges"}},"required":["award"]}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can do things together with others as the user (amethyst-activities): publish a calendar event and RSVP to one, " +
                        "follow everyone in a follow pack, add or remove emoji packs, and show or hide the badges others gave them (read_badges lists them). " +
                        "To browse calendar events, audio rooms, follow packs, badges, music, podcasts or the marketplace, use read_feed with that screen's feed id. " +
                        "A live stream's chat is a conversation in amethyst-messages. Each action is approved on a card.",
            )
    }
}
