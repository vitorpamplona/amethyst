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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.event.EventFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.components.LoadNote
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.layouts.DisappearingScaffold
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.dal.ThreadFeedViewModel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.datasources.ThreadFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

@Composable
fun ThreadScreen(
    noteId: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (noteId == null) return

    val feedViewModel: ThreadFeedViewModel =
        rememberViewModel(
            key = noteId + "NostrThreadFeedViewModel",
            factory = ThreadFeedViewModel.Factory(accountViewModel.account, noteId),
        )
    val display = LocalDisplaySettings.current

    WatchLifecycleAndUpdateModel(feedViewModel)
    ThreadFilterAssemblerSubscription(noteId, accountViewModel)

    LoadNote(noteId) {
        if (it != null) {
            // this will force loading every post from this thread.
            EventFinderFilterAssemblerSubscription(it, accountViewModel)
        }
    }

    DisappearingScaffold(
        isInvertedLayout = false,
        allowBarHide = false,
        topBar = {
            ThreadTopBar(
                viewModel = feedViewModel,
                accountViewModel = accountViewModel,
                nav = nav,
            )
        },
        floatingButton =
            if (display.threadFabEnabled) {
                { ThreadProgressiveFab(viewModel = feedViewModel, noteId = noteId) }
            } else {
                null
            },
        accountViewModel = accountViewModel,
    ) {
        ThreadFeedView(noteId, feedViewModel, accountViewModel, nav)
    }
}
