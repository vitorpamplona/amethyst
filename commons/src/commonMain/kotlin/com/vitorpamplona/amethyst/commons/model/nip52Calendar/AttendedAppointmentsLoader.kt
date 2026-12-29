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
package com.vitorpamplona.amethyst.commons.model.nip52Calendar

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.relayClient.calendars.CalendarAppointmentKinds
import com.vitorpamplona.amethyst.commons.relayClient.calendars.CalendarRsvpKinds
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Whether [this] holds an answer to an appointment, or an appointment: what a reminder is made from. */
fun Collection<Note>.hasCalendarNews(): Boolean = any { note -> note.event?.kind.let { it in CalendarRsvpKinds || it in CalendarAppointmentKinds } }

/**
 * Keeps the appointments an account said it attends in [LocalCache], which holds notes weakly and
 * starts empty: an app that has to remind of them without the Calendars screen having been opened
 * (a reloaded web page) would find none.
 */
class AttendedAppointmentsLoader(
    private val client: INostrClient,
    private val eventFinder: EventFinderFilterAssembler,
) {
    /** Each followed account's answers, kept here or the cache would drop them. */
    private val answersOf = HashMap<HexKey, Set<Note>>()

    /** Loads [account]'s answers and the appointments still ahead, with their changes, until cancelled. */
    suspend fun follow(account: Account): Unit =
        coroutineScope {
            launch { watchAnswers(account) }

            val changed = Channel<Unit>(Channel.CONFLATED)
            launch {
                merge(LocalCache.live.newEventBundles, LocalCache.live.deletedEventBundles)
                    .filter { it.hasCalendarNews() }
                    .collect { changed.trySend(Unit) }
            }

            val me = account.signer.pubKey
            // Each query holds its appointment.
            val watched = LinkedHashMap<Address, EventFinderQueryState>()
            try {
                while (true) {
                    val answers = acceptedAnswers(account)
                    answersOf[me] = answers
                    val wanted = appointmentsAhead(answers)
                    (watched.keys - wanted).forEach { address -> eventFinder.unsubscribe(watched.remove(address)) }
                    val added = (wanted - watched.keys).associateWith { EventFinderQueryState(LocalCache.getOrCreateAddressableNote(it), account) }
                    watched.putAll(added)
                    eventFinder.subscribe(added.values.toList())
                    withTimeoutOrNull(RECHECK_MS) { changed.receive() }
                }
            } finally {
                eventFinder.unsubscribe(watched.values.toList())
                answersOf.remove(me)
            }
        }

    /** The app's client files what arrives in the cache. */
    private suspend fun watchAnswers(account: Account) {
        val me = account.signer.pubKey
        val filter =
            ExplainedFilter(
                purpose = SubPurpose.ACCOUNT_DATA,
                accountPubKeys = listOf(me),
                authors = listOf(me),
                kinds = CalendarRsvpKinds,
                limit = MAX_ANSWERS,
            )
        account.outboxRelays.flow.collectLatest { relays ->
            if (relays.isEmpty()) return@collectLatest
            val subId = newSubId()
            client.subscribe(subId, relays.associateWith { listOf(filter) })
            try {
                awaitCancellation()
            } finally {
                client.unsubscribe(subId)
            }
        }
    }

    private fun acceptedAnswers(account: Account): Set<Note> =
        LocalCache.addressables.filterIntoSet(CalendarRSVPEvent.KIND, account.signer.pubKey) { _, note ->
            (note.event as? CalendarRSVPEvent)?.status() == RSVPStatusTag.STATUS.ACCEPTED
        }

    /** Those not known to have started: one that has not loaded yet may still be ahead. */
    private fun appointmentsAhead(answers: Set<Note>): Set<Address> {
        val now = TimeUtils.now()
        return answers
            .mapNotNull { it.event as? CalendarRSVPEvent }
            .sortedByDescending { it.createdAt }
            .mapNotNull { it.calendarEventAddress() }
            .filter { address ->
                val start =
                    LocalCache.addressables
                        .get(address)
                        ?.appointmentView()
                        ?.startSeconds
                start == null || start >= now
            }.take(MAX_ANSWERS)
            .toSet()
    }

    private companion object {
        const val MAX_ANSWERS = 200

        /** Nothing announces that an appointment has started. */
        const val RECHECK_MS = 15 * 60_000L
    }
}
