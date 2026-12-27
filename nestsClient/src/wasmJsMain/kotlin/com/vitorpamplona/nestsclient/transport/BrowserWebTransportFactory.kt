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

package com.vitorpamplona.nestsclient.transport

import com.vitorpamplona.nestsclient.BrowserException
import com.vitorpamplona.nestsclient.JsBytes
import com.vitorpamplona.nestsclient.JsPromise
import com.vitorpamplona.nestsclient.await
import com.vitorpamplona.nestsclient.moq.lite.MoqLiteAlpn
import com.vitorpamplona.nestsclient.toByteArray
import com.vitorpamplona.nestsclient.toJsBytes
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.JsArray
import kotlin.js.JsString
import kotlin.js.js
import kotlin.js.toJsArray
import kotlin.js.toJsString

/**
 * [WebTransportFactory] on the browser's own `WebTransport`: a page has no UDP socket for quic-kmp.
 *
 * Where the browser has no usable `WebTransport`, or the network blocks UDP, the session runs over a
 * WebSocket to the same address instead, with `@moq/qmux` carrying the streams, as the moq web client
 * does. `WebTransport` gets a [SOCKET_DELAY_MS] head start, unless the socket won the last time.
 *
 * A usable `WebTransport` is one that can name the sub-protocol it wants (without it the relay
 * answers with an older moq-lite that this client does not speak). Firefox's drops the streams a
 * server opens, which is how a relay asks a speaker for audio, so it is not used there.
 */
class BrowserWebTransportFactory(
    private val subProtocols: List<String> = listOf(MoqLiteAlpn.LITE_04, MoqLiteAlpn.LITE_03),
    private val connectTimeoutMillis: Long = 10_000L,
) : WebTransportFactory {
    override suspend fun connect(
        authority: String,
        path: String,
        bearerToken: String?,
    ): WebTransportSession {
        if (bearerToken != null) {
            throw WebTransportException(WebTransportException.Kind.NotImplemented, "A page cannot add headers to a WebTransport request")
        }
        val session =
            withTimeoutOrNull(connectTimeoutMillis) { open("https://$authority$path", authority) }
                ?: throw WebTransportException(
                    WebTransportException.Kind.HandshakeFailed,
                    "No answer from $authority within ${connectTimeoutMillis}ms",
                )
        Log.i(TAG) { "Connected to $authority over ${if (session.isWebSocket) "a WebSocket" else "WebTransport"} (${session.negotiatedSubProtocol ?: "no sub-protocol"})" }
        return session
    }

    private suspend fun open(
        url: String,
        authority: String,
    ): BrowserWebTransportSession =
        suspendCancellableCoroutine { continuation ->
            val attempt =
                startConnecting(
                    url = url,
                    protocols = subProtocols.map { it.toJsString() }.toJsArray(),
                    socketDelayMs = if (authority in socketWon) 0 else SOCKET_DELAY_MS,
                    onOpen = { transport, isWebSocket ->
                        if (isWebSocket) socketWon += authority
                        val session = BrowserWebTransportSession(transport, isWebSocket)
                        // Cancelled between the browser's answer and now: nobody will close it.
                        if (continuation.isActive) continuation.resume(session) { _, _, _ -> closeTransport(transport, 0, "") } else closeTransport(transport, 0, "")
                    },
                    onFailed = { reason ->
                        if (continuation.isActive) {
                            // A browser doesn't say why, not even whether the relay refused the token.
                            continuation.resumeWithException(WebTransportException(WebTransportException.Kind.HandshakeFailed, "$authority: $reason"))
                        }
                    },
                )
            continuation.invokeOnCancellation { stopConnecting(attempt) }
        }

    private companion object {
        const val TAG = "BrowserWebTransport"

        /** What the moq web client waits before it tries a WebSocket too. */
        const val SOCKET_DELAY_MS = 500

        /** Relays a WebSocket reached first in this visit: UDP is blocked on the way, most likely. */
        val socketWon = mutableSetOf<String>()
    }
}

/** A `WebTransport`, or `@moq/qmux`'s `Session`, which has the same members. */
private external interface JsTransport : JsAny

/** A stream's halves: `reader`, `writer`, or both. */
private external interface JsStream : JsAny

private class BrowserWebTransportSession(
    private val transport: JsTransport,
    val isWebSocket: Boolean,
) : WebTransportSession {
    private var open = true

    init {
        onTransportClosed(transport) { reason ->
            if (open) Log.w("BrowserWebTransport") { "The session ended: $reason" }
            open = false
        }
    }

    override val isOpen: Boolean get() = open

    override val negotiatedSubProtocol: String? = negotiatedProtocol(transport).ifEmpty { null }

    private val uniStreams: JsAny by lazy { incomingUniReader(transport) }
    private val bidiStreams: JsAny by lazy { incomingBidiReader(transport) }
    private val datagrams: JsAny? by lazy { datagramReader(transport) }

    override suspend fun openBidiStream(): WebTransportBidiStream = BrowserStream(orPeerClosed { createBidiStream(transport).await() }!!)

    /** [bestEffort] can't be asked for: a browser's streams are always reliable. */
    override suspend fun openUniStream(bestEffort: Boolean): WebTransportWriteStream = BrowserStream(orPeerClosed { createUniStream(transport).await() }!!)

    override fun incomingUniStreams(): Flow<WebTransportReadStream> = streamsOf { nextUniStream(uniStreams).await() }

    override fun incomingBidiStreams(): Flow<WebTransportBidiStream> = streamsOf { nextBidiStream(bidiStreams).await() }

    /** The streams a peer opens, until the session ends: that ends the flow, it is no error. */
    private fun streamsOf(next: suspend () -> JsStream?): Flow<BrowserStream> =
        flow {
            while (true) {
                val stream =
                    try {
                        next()
                    } catch (e: BrowserException) {
                        Log.d("BrowserWebTransport") { "No more streams: ${e.message}" }
                        null
                    } ?: break
                emit(BrowserStream(stream))
            }
        }

    override suspend fun sendDatagram(payload: ByteArray): Boolean = writeDatagram(transport, payload.toJsBytes())

    override fun incomingDatagrams(): Flow<ByteArray> =
        flow {
            val reader = datagrams ?: return@flow
            while (true) {
                val datagram =
                    try {
                        readChunk(reader).await()
                    } catch (_: BrowserException) {
                        null
                    } ?: break
                emit(datagram.toByteArray())
            }
        }

    override suspend fun close(
        code: Int,
        reason: String,
    ) {
        if (!open) return
        open = false
        closeTransport(transport, code, reason)
    }
}

/** One stream: each half is used only where the browser's stream has it. */
private class BrowserStream(
    private val stream: JsStream,
) : WebTransportBidiStream {
    override fun incoming(): Flow<ByteArray> =
        flow {
            val reader = streamReader(stream)
            var ended = false
            try {
                while (true) {
                    val chunk = orPeerClosed { readChunk(reader).await() } ?: break
                    emit(chunk.toByteArray())
                }
                ended = true
            } finally {
                // Nobody reads the rest: the peer may stop sending it.
                if (!ended) cancelReading(stream, 0.0)
            }
        }

    override suspend fun write(chunk: ByteArray) {
        // Waits while the peer's flow control does.
        orPeerClosed { writeChunk(stream, chunk.toJsBytes()).await() }
    }

    override suspend fun finish() = finishWriting(stream)

    override suspend fun reset(errorCode: Long) = abortWriting(stream, errorCode.toDouble())

    override suspend fun stopSending(errorCode: Long) = cancelReading(stream, errorCode.toDouble())

    override fun setPriority(priority: Int) = setSendOrder(stream, priority)
}

private inline fun <T> orPeerClosed(call: () -> T): T =
    try {
        call()
    } catch (e: BrowserException) {
        throw WebTransportException(WebTransportException.Kind.PeerClosed, e.message ?: "The stream ended", e)
    }

/**
 * Opens the first of a `WebTransport` and, after [socketDelayMs] or once that failed, a WebSocket
 * session. Exactly one callback is called, unless [stopConnecting] came first.
 */
private fun startConnecting(
    url: String,
    protocols: JsArray<JsString>,
    socketDelayMs: Int,
    onOpen: (transport: JsTransport, isWebSocket: Boolean) -> Unit,
    onFailed: (String) -> Unit,
): JsAny =
    js(
        """(() => {
            const attempt = { settled: false, opening: new Set() }
            const quiet = transport => { try { transport.close() } catch (e) {} }
            const errors = []
            const Native = globalThis.WebTransport
            const usable = Native && 'protocol' in Native.prototype && !/firefox/i.test(globalThis.navigator.userAgent)
            let left = usable ? 2 : 1
            const failed = error => {
                errors.push(String(error && error.message || error))
                if (--left === 0 && !attempt.settled) {
                    attempt.settled = true
                    onFailed(errors.join('; '))
                }
            }
            const wait = (transport, isSocket) => {
                attempt.opening.add(transport)
                const ended = transport.closed.then(info => {
                    throw new Error('closed while connecting: ' + (info && (info.reason || info.closeCode)))
                })
                return Promise.race([transport.ready, ended]).then(() => {
                    attempt.opening.delete(transport)
                    if (attempt.settled) return quiet(transport)
                    // Over a socket the relay always names what it picked; without it, it is an older moq-lite.
                    if (isSocket && !transport.protocol) {
                        quiet(transport)
                        throw new Error('the relay speaks no moq-lite version this app knows')
                    }
                    attempt.settled = true
                    attempt.opening.forEach(quiet)
                    onOpen(transport, isSocket)
                })
            }
            let socketStarted = false
            const openSocket = () => {
                if (socketStarted || attempt.settled) return
                socketStarted = true
                import('@moq/qmux').then(qmux => {
                    if (attempt.settled) return
                    // Every framing the library knows, for each moq-lite version.
                    const versions = Object.fromEntries(protocols.map(protocol => [protocol, null]))
                    return wait(new qmux.Session(url, { protocols: protocols, versions: versions }), true)
                }).catch(failed)
            }
            if (usable) {
                Promise.resolve()
                    .then(() => wait(new Native(url, { allowPooling: false, congestionControl: 'low-latency', protocols: protocols }), false))
                    .catch(error => { failed(error); openSocket() })
            }
            setTimeout(openSocket, usable ? socketDelayMs : 0)
            return attempt
        })()""",
    )

private fun stopConnecting(attempt: JsAny): Unit =
    js(
        """{
            attempt.settled = true
            attempt.opening.forEach(transport => { try { transport.close() } catch (e) {} })
        }""",
    )

private fun negotiatedProtocol(transport: JsTransport): String = js("transport.protocol || ''")

private fun onTransportClosed(
    transport: JsTransport,
    onClosed: (String) -> Unit,
): Unit = js("{ transport.closed.then(info => onClosed(info && (info.reason || String(info.closeCode)) || ''), error => onClosed(String(error))); }")

private fun closeTransport(
    transport: JsTransport,
    code: Int,
    reason: String,
): Unit = js("{ try { transport.close({ closeCode: code, reason: reason }) } catch (e) {} }")

private fun createBidiStream(transport: JsTransport): JsPromise<JsStream> = js("transport.createBidirectionalStream().then(stream => ({ reader: stream.readable.getReader(), writable: stream.writable, writer: stream.writable.getWriter() }))")

private fun createUniStream(transport: JsTransport): JsPromise<JsStream> = js("transport.createUnidirectionalStream().then(writable => ({ reader: null, writable: writable, writer: writable.getWriter() }))")

private fun incomingUniReader(transport: JsTransport): JsAny = js("transport.incomingUnidirectionalStreams.getReader()")

private fun incomingBidiReader(transport: JsTransport): JsAny = js("transport.incomingBidirectionalStreams.getReader()")

private fun nextUniStream(reader: JsAny): JsPromise<JsStream> = js("reader.read().then(next => next.done ? null : { reader: next.value.getReader(), writable: null, writer: null })")

private fun nextBidiStream(reader: JsAny): JsPromise<JsStream> = js("reader.read().then(next => next.done ? null : { reader: next.value.readable.getReader(), writable: next.value.writable, writer: next.value.writable.getWriter() })")

private fun streamReader(stream: JsStream): JsAny = js("stream.reader")

// A stream may hand over an empty chunk; the loop then reads on.
private fun readChunk(reader: JsAny): JsPromise<JsBytes> = js("reader.read().then(next => next.done ? null : next.value)")

private fun writeChunk(
    stream: JsStream,
    bytes: JsBytes,
): JsPromise<JsAny?> = js("stream.writer.write(bytes)")

// Not waited for: a browser may settle it only once the peer has every byte.
private fun finishWriting(stream: JsStream): Unit = js("{ stream.writer.close().catch(() => {}); }")

private fun abortWriting(
    stream: JsStream,
    code: Double,
): Unit =
    js(
        """{
            let reason
            try { reason = new WebTransportError('', { source: 'stream', streamErrorCode: code }) } catch (e) { reason = new Error('reset ' + code) }
            stream.writer.abort(reason).catch(() => {})
        }""",
    )

private fun cancelReading(
    stream: JsStream,
    code: Double,
): Unit =
    js(
        """{
            let reason
            try { reason = new WebTransportError('', { source: 'stream', streamErrorCode: code }) } catch (e) { reason = new Error('stop ' + code) }
            stream.reader.cancel(reason).catch(() => {})
        }""",
    )

private fun setSendOrder(
    stream: JsStream,
    priority: Int,
): Unit = js("{ if (stream.writable && 'sendOrder' in stream.writable) stream.writable.sendOrder = priority; }")

private fun datagramReader(transport: JsTransport): JsAny? = js("transport.datagrams && transport.datagrams.readable ? transport.datagrams.readable.getReader() : null")

private fun writeDatagram(
    transport: JsTransport,
    bytes: JsBytes,
): Boolean =
    js(
        """(() => {
            const datagrams = transport.datagrams
            const writable = datagrams && (datagrams.createWritable ? datagrams.createWritable() : datagrams.writable)
            if (!writable) return false
            const writer = writable.getWriter()
            writer.write(bytes).catch(() => {})
            writer.releaseLock()
            return true
        })()""",
    )
