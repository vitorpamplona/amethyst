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
package com.vitorpamplona.amethyst.commons.devtools

import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CloseCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RelayTrafficLogTest {
    private class FakeRelay(
        override val url: NormalizedRelayUrl,
    ) : IRelayClient {
        override fun connect() {}

        override fun needsToReconnect() = false

        override fun connectAndSyncFiltersIfDisconnected(ignoreRetryDelays: Boolean) {}

        override fun isConnected() = true

        override fun sendOrConnectAndSync(cmd: Command) {}

        override fun sendIfConnected(cmd: Command) {}

        override fun disconnect() {}
    }

    private val watched = FakeRelay(NormalizedRelayUrl("wss://watched.example/"))
    private val other = FakeRelay(NormalizedRelayUrl("wss://other.example/"))

    @Test
    fun recordsOnlyTheWatchedRelayBothWays() =
        runTest {
            val log = RelayTrafficLog(watched.url)

            log.onSent(watched, "[\"CLOSE\",\"a\"]", CloseCmd("a"), success = true)
            log.onSent(other, "[\"CLOSE\",\"b\"]", CloseCmd("b"), success = true)
            log.onIncomingMessage(watched, "[\"EOSE\",\"a\"]", EoseMessage("a"))
            log.onIncomingMessage(other, "[\"EOSE\",\"b\"]", EoseMessage("b"))

            val frames = log.frames.value
            assertEquals(listOf(FrameDirection.SENT, FrameDirection.RECEIVED), frames.map { it.direction })
            assertEquals(listOf("CLOSE", "EOSE"), frames.map { it.label })
        }

    @Test
    fun pausedDropsFramesAndCapKeepsTheNewest() =
        runTest {
            val log = RelayTrafficLog(watched.url, maxFrames = 3)

            log.setPaused(true)
            log.onIncomingMessage(watched, "[\"EOSE\",\"x\"]", EoseMessage("x"))
            assertTrue(log.frames.value.isEmpty())

            log.setPaused(false)
            for (i in 1..5) log.onIncomingMessage(watched, "[\"EOSE\",\"$i\"]", EoseMessage("$i"))
            assertEquals(listOf("[\"EOSE\",\"3\"]", "[\"EOSE\",\"4\"]", "[\"EOSE\",\"5\"]"), log.frames.value.map { it.text })
        }

    @Test
    fun failedSendBecomesASystemFrame() {
        val log = RelayTrafficLog(watched.url)
        log.onSent(watched, "[\"CLOSE\",\"a\"]", CloseCmd("a"), success = false)
        assertEquals(
            ConsoleSystemEvent.SEND_FAILED,
            log.frames.value
                .single()
                .system,
        )
    }
}
