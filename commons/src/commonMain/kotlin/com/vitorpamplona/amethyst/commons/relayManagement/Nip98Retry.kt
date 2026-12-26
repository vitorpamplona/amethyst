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
package com.vitorpamplona.amethyst.commons.relayManagement

import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay

/** One HTTP answer to a NIP-98 signed call: its status code and body. */
class SignedAnswer(
    val code: Int,
    val body: String,
)

/**
 * Sends a NIP-98 signed call, signing it again once if the relay answers 401. A NIP-98 token's id
 * is the hash of its second, URL, method and payload, so two identical calls in the same second
 * (a status read right after another) carry the same id, and a relay that takes each token once
 * refuses the second as a replay. The retry waits for the next second, so it signs a new id.
 * [send] signs and sends one attempt.
 */
suspend fun sendSigned(send: suspend () -> SignedAnswer): SignedAnswer {
    val first = send()
    if (first.code != 401) return first
    delay(1_050 - TimeUtils.nowMillis() % 1_000)
    return send()
}

/** The error a 401 shows: the relay's own reason when it gave one. */
fun unauthorized(body: String): String = "Unauthorized: " + body.trim().take(200).ifEmpty { "relay rejected authentication" }
