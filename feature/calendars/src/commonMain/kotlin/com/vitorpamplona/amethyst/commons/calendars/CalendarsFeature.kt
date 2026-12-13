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
package com.vitorpamplona.amethyst.commons.calendars

import com.vitorpamplona.amethyst.commons.calendars.dal.CalendarAppointmentsFeedFilter
import com.vitorpamplona.amethyst.commons.calendars.dal.CalendarCollectionsFeedFilter
import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.calendars.CalendarsFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.HeldNotes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent

/** NIP-52 calendars (appointments, calendars, RSVPs): their feeds and relay subscription, plugged into the core. */
object CalendarsFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = CalendarDataSources(client)

    override fun feeds(states: AccountFeedContentStates) = CalendarFeeds(states)
}

/** The Calendars and Calendar lists screens' relay subscription (one, under the calendar follow list). */
class CalendarDataSources(
    client: INostrClient,
) : FeatureDataSources() {
    val calendars = CalendarsFilterAssembler(client)

    override val all = listOf(calendars)
}

/** One account's calendar feeds. */
class CalendarFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    /**
     * Every calendar RSVP (kind 31925) the account has seen, held while these feeds live. The
     * calendar subscription loads them for the "Friends going" lens, but its feed lists
     * appointments, not answers: without this the cache could let them go while that
     * subscription's cursors (on the calendar feed, which outlives the screen) said they were
     * loaded. Holds that subscription's cursors too. Made when the calendar opens.
     */
    val rsvps by lazy { HeldNotes(LocalCache, states.scope) { note -> note.event is CalendarRSVPEvent } }

    // Compares against the clock (upcoming / past), so it rebuilds on resume.
    val appointments = FeedContentState(CalendarAppointmentsFeedFilter(states.account), states.scope, LocalCache, lazy = true)
    val collections = FeedContentState(CalendarCollectionsFeedFilter(states.account), states.scope, LocalCache, lazy = true, refreshOnResume = false)

    override val feeds = listOf(appointments, collections)

    override val keptCurrent = listOf(states.keptCurrent(collections, states.account.liveCalendarsFollowLists))
}
