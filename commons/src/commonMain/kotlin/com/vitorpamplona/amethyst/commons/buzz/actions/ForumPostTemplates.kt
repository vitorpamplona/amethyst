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
package com.vitorpamplona.amethyst.commons.buzz.actions

import com.vitorpamplona.quartz.buzz.forum.ForumPostEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration

/**
 * Buzz forum posts (kind 45001, the root of a forum thread) as the app's forum composer builds
 * them. Pure: the callers sign and send.
 */
object ForumPostTemplates {
    /**
     * Null when the body is blank. [body] is the already-tagged text (mentions as `nostr:`) and
     * [mentions] the pubkeys it cites. A non-null [contentWarning] marks the post sensitive (NIP-36;
     * blank for no reason) and a non-null [expiration] asks relays to drop it at that unix time
     * (NIP-40).
     */
    fun forumPost(
        channelId: String,
        body: String,
        mentions: List<HexKey> = emptyList(),
        contentWarning: String? = null,
        expiration: Long? = null,
    ): EventTemplate<ForumPostEvent>? {
        val text = body.trim()
        if (text.isEmpty()) return null
        return ForumPostEvent.build(channelId, text, mentions = mentions) {
            contentWarning?.let { contentWarning(it) }
            expiration?.let { expiration(it) }
        }
    }
}
