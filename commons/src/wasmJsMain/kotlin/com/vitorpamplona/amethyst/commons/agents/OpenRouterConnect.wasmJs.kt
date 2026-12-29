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

package com.vitorpamplona.amethyst.commons.agents

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js

private const val TAG = "OpenRouterConnect"

/**
 * A page has no loopback listener: OpenRouter sends its tab back to the site's `openrouter.html`,
 * which hands the answer to this tab over a `BroadcastChannel`, that only pages of this site hear.
 */
actual suspend fun IRoleBasedHttpClientBuilder.connectOpenRouter(
    donePageText: String,
    timeoutMs: Long,
    openBrowser: (String) -> Unit,
): OpenRouterConnectResult {
    val request = OpenRouterOAuth.newRequest(callbackPage())
    val answers = Channel<String>(Channel.UNLIMITED)
    val channel = listenForAnswers { answers.trySend(it) }
    val callback =
        try {
            openBrowser(request.authUrl)
            withTimeoutOrNull(timeoutMs) {
                var read: OpenRouterCallback
                // Another flow's answer (a stale tab) can't end this one.
                do {
                    read = OpenRouterOAuth.readCallback(request, OpenRouterOAuth.parseQuery(answers.receive().removePrefix("?")))
                } while (read == OpenRouterCallback.StateMismatch)
                confirmAnswer(channel, donePageText)
                read
            }
        } finally {
            closeChannel(channel)
        }
    return when (callback) {
        null -> OpenRouterConnectResult.TimedOut
        OpenRouterCallback.Denied -> OpenRouterConnectResult.Denied
        OpenRouterCallback.StateMismatch -> OpenRouterConnectResult.Failed
        is OpenRouterCallback.Code -> exchange(callback.code, request.verifier)
    }
}

private suspend fun IRoleBasedHttpClientBuilder.exchange(
    code: String,
    verifier: String,
): OpenRouterConnectResult =
    try {
        val response =
            ktorClientForMoney(OpenRouterOAuth.EXCHANGE_URL).post(OpenRouterOAuth.EXCHANGE_URL) {
                contentType(ContentType.Application.Json)
                setBody(OpenRouterOAuth.exchangeBody(code, verifier))
            }
        val key = if (response.status.isSuccess()) OpenRouterOAuth.parseKey(response.bodyAsText()) else null
        if (key != null) {
            OpenRouterConnectResult.Connected(key)
        } else {
            Log.w(TAG) { "Code exchange failed: HTTP ${response.status.value}" }
            OpenRouterConnectResult.Failed
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Code exchange failed", e)
        OpenRouterConnectResult.Failed
    }

private fun callbackPage(): String = js("new URL('openrouter.html', globalThis.location.href).href")

private external interface AnswerChannel : JsAny

private fun listenForAnswers(onAnswer: (String) -> Unit): AnswerChannel =
    js(
        """(() => {
            const channel = new BroadcastChannel('amethyst-openrouter')
            channel.onmessage = event => { if (event.data && typeof event.data.query === 'string') onAnswer(event.data.query) }
            return channel
        })()""",
    )

/** The other tab shows [text] and stops asking. */
private fun confirmAnswer(
    channel: AnswerChannel,
    text: String,
): Unit = js("{ channel.postMessage({ done: text }); }")

private fun closeChannel(channel: AnswerChannel): Unit = js("{ channel.close(); }")
