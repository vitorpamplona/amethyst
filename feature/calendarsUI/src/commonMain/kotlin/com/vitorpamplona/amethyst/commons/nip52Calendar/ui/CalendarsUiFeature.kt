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
package com.vitorpamplona.amethyst.commons.nip52Calendar.ui

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.calendars.CalendarFeeds
import com.vitorpamplona.amethyst.commons.calendars.CalendarsFeature
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCalendarCollectionEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCalendarDateSlotEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCalendarRSVPEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCalendarTimeSlotEvent
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.CalendarCollectionsScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.CalendarReminderSettingsScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.CalendarsScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.create.NewCalendarCollectionScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.create.NewCalendarEventScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.datasource.CalendarsFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.detail.CalendarEventDetailScreen
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent

/**
 * NIP-52 calendars in the shared shell: the Calendars and Calendar lists screens, the event detail,
 * the composers and reminder settings, the four calendar feed cards, and the two tabs' bottom-bar
 * preload (one subscription serves both).
 */
object CalendarsUiFeature : AmethystUiFeature {
    override val headless = CalendarsFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composerArgs<Route.NewCalendarEvent>(ComposerSize.FORM) { NewCalendarEventScreen(nav, accountViewModel) }
        composerArgs<Route.EditCalendarEvent>(ComposerSize.FORM) {
            NewCalendarEventScreen(nav, accountViewModel, editKind = it.kind, editPubKeyHex = it.pubKeyHex, editDTag = it.dTag)
        }
        composableFromEnd<Route.Calendars> { CalendarsScreen(accountViewModel, nav) }
        composableFromEnd<Route.CalendarCollections> { CalendarCollectionsScreen(accountViewModel, nav) }
        composableFromEnd<Route.CalendarReminderSettings> { CalendarReminderSettingsScreen(nav) }
        composableFromEndArgs<Route.CalendarEventDetail> {
            CalendarEventDetailScreen(it.kind, it.pubKeyHex, it.dTag, accountViewModel, nav)
        }
        composerArgs<Route.NewCalendarCollection>(ComposerSize.FORM) { NewCalendarCollectionScreen(nav, accountViewModel, it.dTag) }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<CalendarTimeSlotEvent> { RenderCalendarTimeSlotEvent(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<CalendarDateSlotEvent> { RenderCalendarDateSlotEvent(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<CalendarCollectionEvent> { RenderCalendarCollectionEvent(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<CalendarRSVPEvent> { RenderCalendarRSVPEvent(it.baseNote, it.accountViewModel, it.nav) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.CALENDARS || item == NavBarItem.CALENDAR_COLLECTIONS

    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        // The same REQ fetches appointments, calendars and RSVPs, whichever tab is pinned.
        CalendarsFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = states.feature<CalendarFeeds>().let { listOf(it.appointments, it.collections) }
}
