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

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReport
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent

/** Whether this platform can read a Buzz workspace's moderation queue; the menu hides it where it cannot. */
expect val buzzReportsQueueSupported: Boolean

/**
 * Reads the moderation queue of the Buzz workspace at [relay] (`GET /moderation/reports`, NIP-98
 * signed by [httpAuth]; owners and admins only). [status] narrows it (`open`, `resolved`,
 * `dismissed`); null returns every report. Throws with the relay's error when it refuses.
 */
expect suspend fun IRoleBasedHttpClientBuilder.fetchBuzzReports(
    relay: NormalizedRelayUrl,
    status: String?,
    limit: Int,
    httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent,
): List<BuzzReport>
