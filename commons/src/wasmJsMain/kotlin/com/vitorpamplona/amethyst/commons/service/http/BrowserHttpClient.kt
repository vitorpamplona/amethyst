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
package com.vitorpamplona.amethyst.commons.service.http

import io.ktor.client.HttpClient
import io.ktor.client.engine.js.Js
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.io.IOException

/**
 * A client on the browser's `fetch` and `WebSocket`: the build function the web app hands
 * [DualKtorClients], as iOS hands it `darwinHttpClient`.
 *
 * A page cannot choose a proxy, so there is no Tor route: a SOCKS port gets [torUnavailableClient],
 * whose every request fails, never a direct client.
 */
fun browserHttpClient(socksPort: Int?): HttpClient =
    if (socksPort != null) {
        torUnavailableClient()
    } else {
        HttpClient(Js) {
            install(WebSockets)
            // No timeouts of its own: it only lets a request set one (the assistant's long completions).
            install(HttpTimeout)
            install(fetchFailuresAsIOException)
        }
    }

/**
 * Ktor's Js engine throws a failed `fetch` (offline, or an answer without CORS headers, which look the
 * same to a page) as a [kotlin.Error], which no `catch (e: Exception)` around a request would catch.
 * It is an [IOException] here, as on every other engine.
 */
private val fetchFailuresAsIOException =
    createClientPlugin("FetchFailuresAsIOException") {
        on(Send) { request ->
            try {
                proceed(request)
            } catch (e: Exception) {
                throw e
            } catch (e: Throwable) {
                throw IOException("Could not reach ${request.url.host}: offline, or the server does not allow web pages to read it", e)
            }
        }
    }
