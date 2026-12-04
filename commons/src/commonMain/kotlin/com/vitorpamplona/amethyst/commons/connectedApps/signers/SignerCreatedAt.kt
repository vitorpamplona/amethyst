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
package com.vitorpamplona.amethyst.commons.connectedApps.signers

import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The `created_at` bound for every surface that signs an event with a time the requesting app
 * chose (NIP-07 `signEvent`, NIP-46 `sign_event`, NIP-5F). A far-future timestamp makes the signed
 * version win every replaceable/addressable comparison until that date, so an overwrite of a
 * profile or an article could never be undone by a later edit. Past timestamps stay allowed:
 * apps legitimately re-sign drafts and imports with their original time.
 */
object SignerCreatedAt {
    /** Clock skew tolerated between the app and this device. */
    const val MAX_FUTURE_SKEW_SECONDS: Long = 10 * 60L

    const val TOO_FAR_IN_FUTURE: String = "created_at is too far in the future"

    fun isAcceptable(
        createdAt: Long,
        now: Long = TimeUtils.now(),
    ): Boolean = createdAt <= now + MAX_FUTURE_SKEW_SECONDS
}
