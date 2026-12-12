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
package com.vitorpamplona.amethyst.commons.service

import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.http_bucket_forbidden
import com.vitorpamplona.amethyst.commons.resources.http_bucket_login
import com.vitorpamplona.amethyst.commons.resources.http_bucket_not_found
import com.vitorpamplona.amethyst.commons.resources.http_bucket_payment
import com.vitorpamplona.amethyst.commons.resources.http_bucket_server_down
import com.vitorpamplona.amethyst.commons.resources.http_bucket_too_big
import com.vitorpamplona.amethyst.commons.resources.http_bucket_unsupported
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import org.jetbrains.compose.resources.StringResource

/**
 * HTTP failures as the six things a person can act on (log in, pay, ask for access, check the link,
 * send something smaller, wait for the server) plus "the server can't handle this" for protocol
 * mismatches, each with a glyph. The code itself stays next to the words for a bug report.
 */
enum class HttpStatusBucket(
    val symbol: MaterialSymbol,
    val label: StringResource,
) {
    LOGIN_NEEDED(MaterialSymbols.Key, Res.string.http_bucket_login),
    PAYMENT(MaterialSymbols.Paid, Res.string.http_bucket_payment),
    NOT_ALLOWED(MaterialSymbols.Block, Res.string.http_bucket_forbidden),
    NOT_FOUND(MaterialSymbols.QuestionMark, Res.string.http_bucket_not_found),
    TOO_BIG(MaterialSymbols.Storage, Res.string.http_bucket_too_big),
    SERVER_DOWN(MaterialSymbols.CloudOff, Res.string.http_bucket_server_down),
    UNSUPPORTED(MaterialSymbols.Construction, Res.string.http_bucket_unsupported),
}

class HttpStatusMessages {
    companion object {
        fun bucketFor(statusCode: Int = 0): HttpStatusBucket? =
            when (statusCode) {
                401, 407, 511 -> HttpStatusBucket.LOGIN_NEEDED
                402 -> HttpStatusBucket.PAYMENT
                403 -> HttpStatusBucket.NOT_ALLOWED
                404, 410 -> HttpStatusBucket.NOT_FOUND
                413, 414, 507 -> HttpStatusBucket.TOO_BIG
                408, 500, 502, 503, 504 -> HttpStatusBucket.SERVER_DOWN
                in 400..499, in 500..599 -> HttpStatusBucket.UNSUPPORTED
                else -> null
            }

        fun resourceIdFor(statusCode: Int = 0): StringResource? = bucketFor(statusCode)?.label

        /** "Not allowed (HTTP 403)", or null for a code that is not an HTTP error. */
        suspend fun describe(statusCode: Int): String? = resourceIdFor(statusCode)?.let { loadStringRes(it) + " (HTTP $statusCode)" }
    }
}
