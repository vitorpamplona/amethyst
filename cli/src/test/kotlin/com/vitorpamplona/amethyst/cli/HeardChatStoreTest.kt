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

import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The day of ephemeral chat amy keeps, so a message it heard can still be answered. */
class HeardChatStoreTest {
    private val root = createTempDirectory("amy-heard").toFile()
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example")!!

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun store(hasAccount: Boolean = true) = HeardChatStore(DataDir(root, root.resolve("events"), "test", SecretStore.from("plaintext", null), hasAccount))

    private fun message(
        id: Char,
        createdAt: Long,
    ) = relay to Event(id.toString().repeat(64), "f".repeat(64), createdAt, 23333, arrayOf(arrayOf("d", "room")), "hi $id", "0".repeat(128))

    @Test
    fun keepsTheLastDayOncePerMessageAndPerChat() {
        val now = TimeUtils.now()
        store().add("a", listOf(message('1', now - 10), message('2', now - 2 * TimeUtils.ONE_DAY)))
        store().add("a", listOf(message('1', now - 10), message('3', now - 20)))
        store().add("b", listOf(message('4', now)))

        val read = store().read("a")
        assertEquals(listOf("hi 3", "hi 1"), read.map { it.second.content })
        assertEquals(relay, read.first().first)
        assertEquals(listOf("hi 4"), store().read("b").map { it.second.content })
    }

    @Test
    fun messagesDatedAheadDoNotPushOutTheRealOnes() {
        val now = TimeUtils.now()
        store().add("a", listOf(message('1', now - 10)))
        val ahead = (1..HeardChatStore.MAX_PER_CHAT).map { i -> relay to Event(i.toString().padStart(64, '0'), "f".repeat(64), now + TimeUtils.ONE_DAY + i, 23333, arrayOf(arrayOf("d", "room")), "later", "0".repeat(128)) }
        store().add("a", ahead + message('2', now))
        assertEquals(listOf("hi 1", "hi 2"), store().read("a").map { it.second.content })
    }

    @Test
    fun writersAtTheSameTimeLoseNothing() {
        val now = TimeUtils.now()
        "123456789abcdef"
            .map { id -> thread { store().add("a", listOf(message(id, now - 100 + id.code))) } }
            .forEach { it.join() }
        assertEquals(15, store().read("a").size)
    }

    @Test
    fun anAccountlessRunKeepsNothing() {
        store(hasAccount = false).add("a", listOf(message('1', TimeUtils.now())))
        assertEquals(emptyList(), store(hasAccount = false).read("a"))
        assertFalse(root.resolve("heard-chats").exists())
    }
}
