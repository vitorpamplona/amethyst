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

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46RequestListener
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import kotlinx.coroutines.channels.Channel

/**
 * What a running bunker says about its clients: a line on stderr per request, and with [full]
 * (`--log-requests`) the request itself. Requests are queued as they are answered and written by [run],
 * which starts after the address is out, so the first line of stdout is always the address.
 */
class BunkerLog(
    private val state: Nip46SignerState,
    private val full: Boolean,
    private val onPaired: (HexKey) -> Unit = {},
) : Nip46RequestListener {
    private class Serviced(
        val request: BunkerRequest,
        val client: HexKey,
        val error: String?,
    )

    private val queue = Channel<Serviced>(Channel.UNLIMITED)

    /** The apps known so far and the name each gave. */
    private val names = HashMap<HexKey, String?>()

    override fun onServiced(
        request: BunkerRequest,
        clientPubKey: HexKey,
        error: String?,
    ) {
        queue.trySend(Serviced(request, clientPubKey, error))
    }

    /** Names the apps already paired. */
    suspend fun start() {
        val paired = state.pairedClients()
        paired.forEach { names[it.pubKey] = it.info.name }
        if (paired.isNotEmpty()) System.err.println("[bunker] ${paired.size} paired app(s): ${paired.joinToString { nameOf(it.pubKey, it.info.name) }}")
    }

    /** Writes each request as it comes, until cancelled. */
    suspend fun run() {
        for (serviced in queue) write(serviced)
    }

    /** What was answered and not written yet, once [run] is over. */
    fun drain() {
        while (true) write(queue.tryReceive().getOrNull() ?: return)
    }

    private fun write(serviced: Serviced) {
        val (method, kind) = serviced.request.method to (serviced.request as? BunkerRequestSign)?.event?.kind
        val connect = serviced.request as? BunkerRequestConnect
        if (connect != null && serviced.error == null) {
            val isNew = serviced.client !in names
            names[serviced.client] = connect.clientMetadata?.name ?: names[serviced.client]
            if (isNew) {
                System.err.println("[bunker] paired with ${who(serviced.client)}")
                onPaired(serviced.client)
            }
        }
        System.err.println("[bunker] ${printable(method)}${kind?.let { " kind:$it" }.orEmpty()} from ${who(serviced.client)} -> ${serviced.error?.let { printable(it) } ?: "ok"}")
        if (!full) return

        val request =
            mapOf(
                "type" to "request",
                "method" to method,
                "kind" to kind,
                "client_pubkey" to serviced.client,
                "client_name" to names[serviced.client],
                "ok" to (serviced.error == null),
                "error" to serviced.error,
                "params" to paramsOf(serviced.request),
            )
        if (Output.mode == Output.Mode.TEXT) System.err.println("[bunker]   ${CliJson.encode(request["params"])}") else Output.emit(request)
    }

    private fun who(client: HexKey) = nameOf(client, names[client])

    companion object {
        const val REDACTED = "[redacted]"

        /** The request's parameters, without a pairing secret: it would let whoever reads the log pair. */
        fun paramsOf(request: BunkerRequest): List<String> =
            if (request.method == BunkerRequestConnect.METHOD_NAME) {
                request.params.mapIndexed { index, value -> if (index == 1 && value.isNotEmpty()) REDACTED else value }
            } else {
                request.params.toList()
            }

        /** `6efe970e… (name)`. The name is the client's own claim. */
        fun nameOf(
            clientPubKey: HexKey,
            name: String?,
        ): String = "${clientPubKey.take(8)}…" + printable(name).ifEmpty { null }?.let { " ($it)" }.orEmpty()

        /** Text a client or relay chose, as one short line: its control characters would drive the terminal. */
        fun printable(
            text: String?,
            maxLength: Int = 80,
        ): String =
            text
                .orEmpty()
                .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }
                .trim()
                .take(maxLength)
    }
}
