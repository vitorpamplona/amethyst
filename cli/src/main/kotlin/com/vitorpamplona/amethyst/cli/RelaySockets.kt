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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayLogger
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** How amy dials relays: `--connect-timeout` (or `AMY_CONNECT_TIMEOUT`) and `--trace-relays`. Set once per run, before any client exists. */
object RelaySockets {
    const val TIMEOUT_ENV = "AMY_CONNECT_TIMEOUT"

    /** Seconds a relay gets for each step of a connection, or null when nobody asked for other than the defaults. */
    private var chosenSecs: Long? = null
    private var trace = false

    fun configure(
        connectTimeout: String?,
        traceRelays: Boolean,
        env: String? = System.getenv(TIMEOUT_ENV),
    ) {
        chosenSecs = connectTimeout?.let { seconds(it, "--connect-timeout") } ?: env?.takeIf { it.isNotBlank() }?.let { seconds(it, TIMEOUT_ENV) }
        trace = traceRelays
        if (trace) Log.minLevel = LogLevel.DEBUG
    }

    private fun seconds(
        raw: String,
        what: String,
    ): Long = raw.trim().toLongOrNull()?.takeIf { it in 1..3600 } ?: throw BadArgs("$what expects seconds, from 1 to 3600, got '$raw'")

    /** The TCP timeout, for a client whose own default is [defaultSecs]. */
    fun connectSecs(defaultSecs: Long): Long = chosenSecs ?: defaultSecs

    /**
     * [http] as the client that opens relay sockets. OkHttp's connect timeout ends with the TCP
     * connection, so a relay that accepts it and never finishes the TLS or websocket handshake is
     * held to the read timeout instead: the same seconds, when they were asked for. Once a socket is
     * open OkHttp drops that timeout, and [http] itself keeps its own for downloads.
     */
    fun over(http: OkHttpClient): OkHttpClient {
        val secs = chosenSecs ?: return http
        return http
            .newBuilder()
            .connectTimeout(secs, TimeUnit.SECONDS)
            .readTimeout(secs, TimeUnit.SECONDS)
            .build()
    }

    /** Prints every message [client] exchanges to stderr, under `--trace-relays`. */
    fun traced(client: NostrClient): NostrClient {
        if (trace) {
            val _ = RelayLogger(client, debugSending = true, debugReceiving = true)
        }
        return client
    }
}
