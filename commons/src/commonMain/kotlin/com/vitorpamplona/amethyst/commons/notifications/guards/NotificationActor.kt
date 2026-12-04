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
package com.vitorpamplona.amethyst.commons.notifications.guards

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent

/**
 * Who a notification-worthy [event] is from: the person whose action it reports. For a NIP-57
 * zap receipt that is the zap request's author (the receipt itself is signed by the wallet's
 * LNURL server); for everything else it is the event's own author. A private zap's real sender
 * is only known after decrypting, which the zap composer checks on its own.
 */
fun notificationActorOf(event: Event): HexKey =
    when (event) {
        is ZapReceiptEvent -> event.zapRequest?.pubKey ?: event.pubKey
        else -> event.pubKey
    }

/**
 * True when [event] must not notify because the person behind it ([notificationActorOf]) is
 * hidden by the account (muted, blocked, or on a mute list it follows).
 */
fun isFromHiddenActor(
    event: Event,
    isHidden: (HexKey) -> Boolean,
): Boolean = isHidden(notificationActorOf(event))
