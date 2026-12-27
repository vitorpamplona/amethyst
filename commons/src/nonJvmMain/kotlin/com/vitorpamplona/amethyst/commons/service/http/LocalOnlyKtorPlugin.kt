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

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import kotlinx.io.IOException

/**
 * Refuses any request, WebSocket upgrades included, to a host [LocalOnlyNetwork] does not allow,
 * before it is sent: what OkHttp's `LocalOnlyInterceptor` does on the JVM. Every iOS client
 * ([darwinHttpClient]) installs it, so a local-only test run stays on its relays' hosts and
 * loopback even though the simulator shares the Mac's network. Passes everything when the gate is off.
 */
val LocalOnlyKtorPlugin =
    createClientPlugin("LocalOnlyNetwork") {
        // On Send, not onRequest: a redirect is sent again without going back through the
        // request pipeline, and this sees it too.
        on(Send) { request ->
            val host = request.url.host
            if (!LocalOnlyNetwork.allowsHost(host)) {
                throw IOException("Local-only run: $host is not one of the local relays' hosts")
            }
            proceed(request)
        }
    }
