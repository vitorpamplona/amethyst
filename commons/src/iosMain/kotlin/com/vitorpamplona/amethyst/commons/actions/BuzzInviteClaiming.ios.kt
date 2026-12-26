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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent

// No HTTP client in commons on iOS yet (minting has none either): the invite opens in the browser.
actual val buzzInviteClaimSupported: Boolean = false

actual suspend fun IRoleBasedHttpClientBuilder.fetchBuzzJoinPolicy(httpBase: String): BuzzJoinPolicy? = throw UnsupportedOperationException("fetchBuzzJoinPolicy: no HTTP client on iOS yet; check buzzInviteClaimSupported")

actual suspend fun IRoleBasedHttpClientBuilder.claimBuzzInvite(
    httpBase: String,
    code: String,
    policy: BuzzJoinPolicy?,
    ageConfirmed: Boolean,
    httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent,
): BuzzInviteClaimResult = throw UnsupportedOperationException("claimBuzzInvite: no HTTP client on iOS yet; check buzzInviteClaimSupported")
