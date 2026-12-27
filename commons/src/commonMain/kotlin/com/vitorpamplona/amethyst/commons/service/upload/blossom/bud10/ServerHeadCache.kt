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
package com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10

import androidx.collection.LruCache

/** What one server answered about one blob, asked with a `HEAD`. */
sealed interface BlobAnswer {
    /** It doesn't hold the blob; [lasting] when it said so itself, rather than being busy or out of reach. */
    class Missing(
        val lasting: Boolean,
    ) : BlobAnswer

    /** It holds the blob. A header the platform couldn't read is null. */
    class Found(
        /** `type/subtype` only: a `; charset=binary` parameter must not fail a comparison. */
        val mimeType: String?,
        val size: Long?,
    ) : BlobAnswer

    /**
     * It answered, but a web page isn't allowed to read what: it sends no CORS headers. It may hold
     * the blob, and a link to it or a media element may work. Only a browser gets this.
     */
    data object Unreadable : BlobAnswer
}

/**
 * Asks servers whether they hold a blob and remembers what they said. [head] makes the request; its
 * `clientMimeType` picks the HTTP client (and its Tor rule) only.
 */
class ServerHeadCache(
    private val head: suspend (url: String, clientMimeType: String?) -> BlobAnswer,
) {
    private val cache = LruCache<String, BlobAnswer>(200)

    fun clear() = cache.evictAll()

    private suspend fun ask(
        url: String,
        clientMimeType: String?,
    ): BlobAnswer {
        cache[url]?.let { return it }
        val answer = head(url, clientMimeType)
        // Only a definitive answer is remembered. A 5xx, 429, auth challenge or outage is transient:
        // caching it would hide this server for the app's lifetime.
        val lasting =
            when (answer) {
                is BlobAnswer.Found -> true
                is BlobAnswer.Missing -> answer.lasting
                BlobAnswer.Unreadable -> false
            }
        if (lasting) cache.put(url, answer)
        return answer
    }

    /**
     * The blob's URL on [server] when it holds a file that fits what the URI says; null otherwise.
     * [onUnreadable] gets the URL of a server whose answer a web page can't read.
     */
    suspend fun urlIfServerHasFile(
        server: String,
        filename: String,
        expectedMimeType: String?,
        expectedSize: Long?,
        clientMimeType: String?,
        onUnreadable: (url: String) -> Unit = {},
    ): String? {
        val base = if (server.startsWith("http")) server else "https://$server"
        val url = base.removeSuffix("/") + "/" + filename

        return when (val answer = ask(url, clientMimeType)) {
            is BlobAnswer.Found -> {
                url.takeIf { fits(answer, expectedMimeType, expectedSize) }
            }

            is BlobAnswer.Missing -> {
                null
            }

            BlobAnswer.Unreadable -> {
                onUnreadable(url)
                null
            }
        }
    }

    private fun fits(
        found: BlobAnswer.Found,
        expectedMimeType: String?,
        expectedSize: Long?,
    ): Boolean {
        // Any match goes.
        if (expectedSize == null && expectedMimeType == null) return true
        // The size decides alone, where both sides know it.
        if (expectedSize != null && found.size != null) return found.size == expectedSize
        if (found.size == 0L) return false
        return expectedMimeType == null || found.mimeType.equals(expectedMimeType, ignoreCase = true)
    }
}
