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
package com.vitorpamplona.amethyst.service.notifications

import com.vitorpamplona.amethyst.commons.notifications.guards.BroadcastEventIntake
import com.vitorpamplona.amethyst.commons.notifications.guards.NotificationRateLimiter
import com.vitorpamplona.amethyst.commons.notifications.guards.WakeUpGate

/**
 * The process-wide guards of the push pipeline, shared by the receivers that feed events in and
 * the dispatcher that turns them into notifications. Main process only: the `:napplet` sandbox
 * never sees an event.
 */
object NotificationGuards {
    /** Which WakeUps may wake the device ([PushWrapDecryptor] vouches for the push server's). */
    val wakeUps = WakeUpGate()

    /** How many notifications senders, and strangers together, may post. */
    val rateLimiter = NotificationRateLimiter()

    /** Size and rate caps on Pokey's unauthenticated broadcasts. */
    val broadcasts = BroadcastEventIntake()
}
