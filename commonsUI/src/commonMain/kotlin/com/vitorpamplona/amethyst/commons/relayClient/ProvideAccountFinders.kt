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
package com.vitorpamplona.amethyst.commons.relayClient

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.vitorpamplona.amethyst.commons.relayClient.event.LocalEventFinder
import com.vitorpamplona.amethyst.commons.relayClient.user.LocalUserFinder
import com.vitorpamplona.amethyst.commons.relayClient.user.LocalUserFinderAccount
import com.vitorpamplona.amethyst.commons.ui.screen.LocalHiddenWordsFlow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Provides the account's finders that shared composables reach for through the no-arg
 * `observeUser*` / `EventFinderFilterAssemblerSubscription(note)` overloads, which error() when
 * unprovided. [com.vitorpamplona.amethyst.commons.ui.app.AmethystApp] wraps the whole app in it;
 * anything that renders notes in a composition of its own (a consent window or sheet, a headless
 * watcher) must wrap itself.
 */
@Composable
fun ProvideAccountFinders(
    accountViewModel: AccountViewModel,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalUserFinder provides accountViewModel.dataSources().userFinder,
        LocalUserFinderAccount provides accountViewModel.account,
        LocalEventFinder provides accountViewModel.dataSources().eventFinder,
        LocalHiddenWordsFlow provides accountViewModel.account.hiddenUsers.flow,
        content = content,
    )
}
