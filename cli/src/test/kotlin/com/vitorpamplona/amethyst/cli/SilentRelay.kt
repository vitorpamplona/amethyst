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

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.Collections
import kotlin.concurrent.thread

/** Completes the WebSocket handshake of every connection, then reads and never answers. */
internal class SilentRelay : HandWrittenRelay({ emptyList() })

/** Answers a REQ with [answers], given its subscription id, checking nothing: for what no honest relay sends. */
internal class ScriptedRelay(
    answers: (subId: String) -> Iterable<String>,
) : HandWrittenRelay({ frame -> SUB_ID.find(frame)?.let { answers(it.groupValues[1]) } ?: emptyList() }) {
    private companion object {
        val SUB_ID = Regex("^\\[\\s*\"REQ\"\\s*,\\s*\"([^\"]+)\"")
    }
}

/** Answers an EVENT `OK true` when [takes] its id, and is silent otherwise. */
internal class TakingRelay(
    takes: (id: String) -> Boolean,
) : HandWrittenRelay({ frame ->
        EVENT_ID
            .find(frame)
            ?.groupValues
            ?.get(1)
            ?.takeIf(takes)
            ?.let { listOf("[\"OK\",\"$it\",true,\"\"]") }
            .orEmpty()
    }) {
    private companion object {
        val EVENT_ID = Regex("^\\[\\s*\"EVENT\".*?\"id\"\\s*:\\s*\"([0-9a-f]{64})\"")
    }
}

internal abstract class HandWrittenRelay(
    private val answers: (frame: String) -> Iterable<String>,
) : AutoCloseable {
    /** Every text frame this relay was sent. */
    val received: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val sockets = Collections.synchronizedList(mutableListOf<Socket>())
    val url = "ws://127.0.0.1:${server.localPort}/"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                sockets.add(socket)
                thread(isDaemon = true) { serve(socket) }
            }
        }
    }

    private fun serve(socket: Socket) {
        val _ =
            runCatching {
                val raw = DataInputStream(socket.getInputStream())
                val key =
                    generateSequence { readHeader(raw) }
                        .takeWhile { it.isNotEmpty() }
                        .toList()
                        .firstNotNullOfOrNull { line -> line.takeIf { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }?.substringAfter(':')?.trim() }
                val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest("${key}258EAFA5-E914-47DA-95CA-C5AB0DC85B11".toByteArray()))
                socket.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
                socket.getOutputStream().flush()
                while (true) readFrame(raw)?.also(received::add)?.let { frame -> answers(frame).forEach { writeFrame(socket.getOutputStream(), it) } }
            }
    }

    override fun close() {
        server.close()
        synchronized(sockets) { sockets.forEach { val _ = runCatching { it.close() } } }
    }

    private fun readHeader(input: DataInputStream): String {
        val line = StringBuilder()
        while (true) {
            val c = input.readByte().toInt().toChar()
            if (c == '\n') return line.toString().trimEnd('\r')
            line.append(c)
        }
    }

    /** The text of one client frame; null for any other kind of frame. */
    private fun readFrame(input: DataInputStream): String? {
        val opcode = input.readUnsignedByte() and 0x0F
        val length =
            when (val short = input.readUnsignedByte() and 0x7F) {
                126 -> input.readUnsignedShort()
                127 -> input.readLong().toInt()
                else -> short
            }
        val mask = ByteArray(4).also(input::readFully)
        val payload = ByteArray(length).also(input::readFully)
        for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        return if (opcode == 1) payload.decodeToString() else null
    }

    private fun writeFrame(
        output: OutputStream,
        text: String,
    ) {
        val bytes = text.encodeToByteArray()
        val frame = DataOutputStream(output)
        frame.writeByte(0x81)
        if (bytes.size < 126) {
            frame.writeByte(bytes.size)
        } else {
            frame.writeByte(126)
            frame.writeShort(bytes.size)
        }
        frame.write(bytes)
        frame.flush()
    }
}
