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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.drss

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.drss.DrssFeature
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavFamily
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.note.types.DrssEpisodeAudio
import com.vitorpamplona.amethyst.commons.ui.note.types.DrssHeardBadge
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssEventList
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssFeedList
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssListFolder
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssListenProgress
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssProvenance
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssProvenanceFolder
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssReadWriteLists
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderDrssShow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.drss.eventList.DrssEventListEvent
import com.vitorpamplona.quartz.drss.feedList.DrssFeedListEvent
import com.vitorpamplona.quartz.drss.listFolder.DrssListFolderEvent
import com.vitorpamplona.quartz.drss.listenProgress.DrssListenProgressAppDataEvent
import com.vitorpamplona.quartz.drss.listenProgress.DrssListenProgressEvent
import com.vitorpamplona.quartz.drss.provenance.DrssProvenanceEvent
import com.vitorpamplona.quartz.drss.provenance.DrssProvenanceFolderEvent
import com.vitorpamplona.quartz.drss.readWriteLists.DrssReadWriteListsEvent
import com.vitorpamplona.quartz.drss.show.DrssShowEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent

/**
 * drss.io's reader in the shared shell: the lists organizer, listening queue and history, the
 * follow-into, save-to, collect-to and record-provenance pickers and the show editor; the cards of
 * drss's kinds, drawn the way drss draws them (types/Drss.kt); and, on a long-form episode, the heard
 * badge on its card and the player in its thread.
 *
 * The note menu's drss actions stay in the core (`NoteActionSections`): they read `Account.drss`
 * and open these screens through their `Route.Drss*`.
 */
object DrssUiFeature : AmethystUiFeature {
    override val headless = DrssFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEnd<Route.DrssLists> { DrssListsScreen(accountViewModel, nav) }
        composableFromEnd<Route.DrssListen> { DrssListenScreen(accountViewModel, nav) }
        composableFromEnd<Route.DrssHistory> { DrssHistoryScreen(accountViewModel, nav) }
        composableFromEndArgs<Route.DrssFollowInto> { DrssFollowIntoScreen(it.pubKeyHex, accountViewModel, nav) }
        composableFromEndArgs<Route.DrssSaveTo> { DrssSaveToScreen(it.articleAddress, accountViewModel, nav) }
        composableFromEndArgs<Route.DrssCollectTo> { DrssCollectToScreen(it.eventId, accountViewModel, nav) }
        composableFromEndArgs<Route.DrssRecordProvenance> { DrssRecordProvenanceScreen(it.articleAddress, accountViewModel, nav) }
        composerArgs<Route.DrssShowEdit>(ComposerSize.FORM, NavFamily.END) { DrssShowEditScreen(it.showAddress, accountViewModel, nav) }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<DrssListenProgressAppDataEvent> { RenderDrssListenProgress(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DrssListenProgressEvent> { RenderDrssListenProgress(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DrssShowEvent> { RenderDrssShow(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DrssListFolderEvent> { RenderDrssListFolder(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DrssFeedListEvent> { RenderDrssFeedList(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DrssEventListEvent> { RenderDrssEventList(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DrssProvenanceEvent> { RenderDrssProvenance(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<DrssProvenanceFolderEvent> { RenderDrssProvenanceFolder(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DrssReadWriteListsEvent> { RenderDrssReadWriteLists(it.baseNote, it.accountViewModel, it.nav) }
    }

    @Composable
    override fun LongFormExtras(
        note: AddressableNote,
        event: LongFormContentEvent,
        inThread: Boolean,
        accountViewModel: AccountViewModel,
    ) {
        if (inThread) {
            DrssEpisodeAudio(note, event, accountViewModel)
        } else {
            DrssHeardBadge(note, event, accountViewModel, Modifier.padding(top = 8.dp))
        }
    }
}
