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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.model.PendingActions
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserIsFollowing
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** What the user's last tap on [key] asked for, while it is pending (see [PendingActions]). */
@Composable
fun observePendingAction(
    key: PendingActions.Key,
    accountViewModel: AccountViewModel,
): State<PendingActions.Entry?> {
    // Read from snapshot state, not collected: every card has four of these, and a tap is rare.
    val pendingActions = accountViewModel.pendingActions
    return remember(key, pendingActions) { derivedStateOf { pendingActions.entryShown(key) } }
}

/** Whether the follow button shows [user] as followed: the user's tap from the tap on, else the contact list. */
@Composable
fun observeShownFollowOf(
    user: User,
    accountViewModel: AccountViewModel,
): Boolean {
    val following by observeUserIsFollowing(accountViewModel.account.userProfile(), user, accountViewModel)
    val pending by observePendingAction(PendingActions.Key.Follow(user.pubkeyHex), accountViewModel)
    return PendingActions.shown(following, pending)
}

/** [this] (what the cache says) with the user's tap on [key] shown over it until the cache agrees. */
fun <T> Flow<T>.shownWithPending(
    accountViewModel: AccountViewModel,
    key: PendingActions.Key,
): Flow<T> = combine(this, accountViewModel.pendingActions.entryFlow(key)) { observed, entry -> PendingActions.shown(observed, entry) }.distinctUntilChanged()

/** What a button shows for [key] right now when the cache says [observed]. */
fun <T> AccountViewModel.shownNow(
    key: PendingActions.Key,
    observed: T,
): T = PendingActions.shown(observed, pendingActions.entryNow(key))

/** [observed] with the user's tap on [key] shown over it, for a state the screen already holds. */
@Composable
fun <T> observeShown(
    key: PendingActions.Key,
    observed: T,
    accountViewModel: AccountViewModel,
): T {
    val pending by observePendingAction(key, accountViewModel)
    return PendingActions.shown(observed, pending)
}
