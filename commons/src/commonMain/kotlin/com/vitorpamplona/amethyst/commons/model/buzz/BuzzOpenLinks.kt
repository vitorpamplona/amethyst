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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * Links a Buzz user can open: the relay's own https front, `https://<host>/open/channel/<id>`, whose
 * page hands the channel to the Buzz app (block/buzz `web/src/features/open/open-link.ts`). The inverse
 * of [com.vitorpamplona.quartz.buzz.links.BuzzOpenLink.parse], which reads these back into a channel.
 * A `ws://` relay (dev and test) serves its front over `http://`.
 */
object BuzzOpenLinks {
    /** The `/open/channel/<id>` link of [channelId] on [relay], or null for a url that is not ws(s). */
    fun channel(
        relay: NormalizedRelayUrl,
        channelId: String,
    ): String? {
        val url = relay.url
        val scheme =
            when {
                url.startsWith("wss://") -> "https://"
                url.startsWith("ws://") -> "http://"
                else -> return null
            }
        val host = url.substringAfter("://").substringBefore('/').ifEmpty { return null }
        return "$scheme$host/open/channel/$channelId"
    }
}
