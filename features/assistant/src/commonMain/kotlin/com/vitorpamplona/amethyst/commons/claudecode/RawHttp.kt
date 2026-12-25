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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder

/** A request the Blossom tools send as given: [headers] in order, [body] with its [contentType]. */
class RawRequest(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>> = emptyList(),
    val body: ByteArray? = null,
    val contentType: String? = null,
)

/** What came back, with at most the first maxBytes of the body; [truncated] when there was more. */
class RawResponse(
    val code: Int,
    val message: String,
    val contentType: String?,
    val headers: List<Pair<String, String>>,
    val body: ByteArray?,
    val truncated: Boolean,
)

/**
 * Sends [request] on the app's own HTTP client for its role: [upload] for anything that writes,
 * the image role for reads (Tor where the user routes those through it). Cancelling the caller
 * cancels the call, body read included. Throws okio's IOException when the server can't be reached.
 */
expect suspend fun IRoleBasedHttpClientBuilder.sendRaw(
    request: RawRequest,
    upload: Boolean,
    maxBytes: Int,
): RawResponse
