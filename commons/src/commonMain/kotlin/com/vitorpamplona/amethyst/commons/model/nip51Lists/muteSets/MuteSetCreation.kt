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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/** What creating a mute set and subscribing to it (`Account.createMuteSetAndSubscribe`) produced. */
sealed interface MuteSetCreation {
    /** Nothing was signed or sent; [reason] says why (a blank title). */
    data class NotCreated(
        val reason: MuteSetEditResult<MuteSetEvent>,
    ) : MuteSetCreation

    /**
     * [set] was signed and sent. [subscription] is the second write: signed and sent, or
     * [MuteSetSubscriptionResult.Failed] when the signer refused or timed out. The set is never
     * withdrawn because of it, so an editor opens the new set with "Hide these for me too" off and
     * shows the signer error.
     */
    data class Created(
        val set: MuteSetEvent,
        val subscription: MuteSetSubscriptionResult,
    ) : MuteSetCreation {
        val subscribed: Boolean get() = subscription is MuteSetSubscriptionResult.Signed
    }
}
