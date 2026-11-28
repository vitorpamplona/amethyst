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
package com.vitorpamplona.amethyst.commons.muteSets

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark

/**
 * Subscribe and Unsubscribe for the set at [address], in one tap and without a dialog: the
 * editor's "Hide these for me too", the card's button and the detail screen's. What the control
 * shows comes from the subscription list ([holds]), never from a local guess, so a failed write
 * leaves it as it was; the signer's error is thrown for [launchSigner] to report.
 */
@Stable
class MuteSetSubscriptionToggle(
    private val account: Account,
    private val address: Address,
    private val launchSigner: SignerLauncher,
) {
    private val switching = mutableStateOf(false)

    /** True from the tap until the write ends; a tap meanwhile does nothing. */
    val isSwitching by switching

    /** Whether [subscriptions] (the subscription list's entries) hold the set. */
    fun holds(subscriptions: List<AddressBookmark>) = subscriptions.any { it.address == address }

    /** Subscribes with the relay [relayHint] names, read when the write starts, or unsubscribes. */
    fun setSubscribed(
        subscribed: Boolean,
        relayHint: () -> NormalizedRelayUrl?,
    ) = switching.launchOnce(launchSigner) {
        val result =
            if (subscribed) {
                account.subscribeToMuteSet(address, relayHint())
            } else {
                account.unsubscribeFromMuteSet(address)
            }
        result.throwIfFailed()
    }
}
