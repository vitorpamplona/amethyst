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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.service.http

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop

private const val PROBE_TIMEOUT_MS = 4_000

/** A `no-cors` request comes back "opaque": the page learns that the server answered, and nothing else. */
actual suspend fun answersButHidesFromPages(url: String): Boolean =
    suspendCancellableCoroutine { continuation ->
        fetchOpaque(url, PROBE_TIMEOUT_MS) { answered -> if (continuation.isActive) continuation.resume(answered) }
    }

private fun fetchOpaque(
    url: String,
    timeoutMs: Int,
    onDone: (Boolean) -> Unit,
): Unit =
    js(
        """{
            const stop = new AbortController()
            const timer = setTimeout(() => stop.abort(), timeoutMs)
            fetch(url, { method: 'HEAD', mode: 'no-cors', cache: 'no-store', credentials: 'omit', signal: stop.signal })
                .then(() => true, () => false)
                .then(answered => { clearTimeout(timer); onDone(answered) })
        }""",
    )
