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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAnswer
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomPaymentException
import com.vitorpamplona.amethyst.commons.service.upload.BlossomRequestException
import java.io.IOException

/** What a server said, as the keys every Blossom verb reports it under. */
internal fun BlossomAnswer.fields(): Map<String, Any?> = mapOf("status" to status, "reason" to reason).filterValues { it != null }

/** A request [server] refused, or that never reached it, as this verb's error. Anything else is not ours to name. */
internal fun blossomError(
    e: Exception,
    server: String,
): Int =
    when (e) {
        is BlossomRequestException -> Output.error("http_error", e.message, mapOf("server" to server, "status" to e.status, "reason" to e.reason))
        is BlossomPaymentException -> Output.error("payment_required", e.message, mapOf("server" to server, "status" to 402))
        is IOException -> Output.error("http_error", "could not reach $server: ${e.message ?: e::class.simpleName}", mapOf("server" to server, "unreachable" to true))
        else -> throw e
    }

/** The bytes came and could not be written to [path]: this machine's fault, not the server's. */
internal fun writeFailed(
    path: String?,
    e: Throwable,
): Int = Output.error("write_failed", "could not write to $path: ${e.message ?: e::class.simpleName}", mapOf("path" to path))

/** Whether this run has an account that can sign, so a read a server refuses may be tried again signed. */
internal val Context.canSign: Boolean get() = !anonymous && signer.isWriteable()

/**
 * [ask] without a token, and once more with a `t=get` one when the server answers 401 or 403 and the
 * account can sign. The token names [hash] and the host of [url], so it opens nothing else.
 */
internal suspend fun <T : BlossomAnswer> Context.askSigned(
    hash: String,
    url: String,
    ask: suspend (authHeader: String?) -> T,
): T {
    val open = ask(null)
    if (!open.isAuthRefusal || !canSign) return open
    prepare()
    return ask(BlossomAuth.createGetAuth(hash, "Get $hash", signer, servers = listOf(url)))
}
