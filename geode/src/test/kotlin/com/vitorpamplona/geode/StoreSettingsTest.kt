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
package com.vitorpamplona.geode

import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.SessionSink
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.time.Duration.Companion.milliseconds

/** What the operator's `[database]` and `[limits]` do to a running relay. */
class StoreSettingsTest {
    private fun event(
        n: Int,
        vararg tags: Array<String>,
    ): Event = EventFactory.create(n.toString(16).padStart(64, '0'), "a".repeat(64), 1_700_000_000L + n, 1, arrayOf(*tags), "", "0".repeat(128))

    @Test
    fun synchronousReachesTheDatabase() {
        val dir = Files.createTempDirectory("geode-sync").toFile()
        try {
            for ((mode, value) in listOf("OFF" to 0L, "NORMAL" to 1L, "FULL" to 2L)) {
                val config = StaticConfig.fromToml("[database]\nin_memory = false\nfile = \"${dir.path}/$mode.db\"\nsynchronous = \"$mode\"")
                (StoreFactory.open(config, relay = null, fullTextSearch = false) as EventStore).use { store ->
                    val set =
                        runBlocking {
                            store.store.pool.useWriter { db ->
                                db.prepare("PRAGMA synchronous").use {
                                    it.step()
                                    it.getLong(0)
                                }
                            }
                        }
                    assertEquals(value, set, mode)
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aFileThatIsNoDatabaseFailsAtBoot() {
        val file = Files.createTempFile("geode-bad", ".db").toFile()
        try {
            file.writeText("not a database, ".repeat(100))
            val store = StoreFactory.open(StaticConfig(), relay = null, fullTextSearch = false, dbOverride = file.path)
            assertFails { runBlocking { StoreMaintenance.open(store) } }
        } finally {
            file.delete()
        }
    }

    @Test
    fun expiredEventsAreSweptAndAFailureDoesNotStopTheSweep() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + Job())
            EventStore(dbName = null).use { store ->
                store.insert(event(1, arrayOf("expiration", "${System.currentTimeMillis() / 1000 + 1}")))
                store.insert(event(2))
                var runs = 0
                val _ =
                    StoreMaintenance.every(50.milliseconds, "test", scope) {
                        if (runs++ == 0) error("first run fails")
                        store.deleteExpiredEvents()
                    }
                withTimeout(10_000) { while (store.count(Filter(kinds = listOf(1))) != 1) delay(50) }
                scope.cancel()
            }
        }

    @Test
    fun limitsAreEnforcedAndAdvertised() {
        val url = "ws://127.0.0.1:7771/".normalizeRelayUrl()
        val limits = StaticConfig.fromToml("[limits]\nmax_limit = 3").limits.toRelayLimits()
        RelayEngine(url, limits = limits).use { relay ->
            val advertised = relay.info.document.limitation
            assertEquals(listOf(3, 3, 200, 1_000), listOf(advertised?.max_limit, advertised?.default_limit, advertised?.max_filters, advertised?.max_subscriptions))

            val frames = LinkedBlockingQueue<String>()
            val session =
                relay.server.connect(
                    object : SessionSink {
                        override fun message(message: Message) = raw(message.toJson())

                        override fun raw(json: String) {
                            frames.add(json)
                        }
                    },
                    // A session with no address is the relay's own, and not limited.
                    clientAddress = "127.0.0.1",
                )
            runBlocking {
                relay.store.batchInsert((1..5).map { event(it) })
                for (filter in listOf("{\"kinds\":[1]}", "{\"kinds\":[1],\"limit\":100}")) {
                    session.receive("[\"REQ\",\"s\",$filter]")
                    val events = generateSequence { frames.poll(10, TimeUnit.SECONDS) }.takeWhile { !it.startsWith("[\"EOSE\"") }.count()
                    assertEquals(3, events, filter)
                }
            }
        }
    }
}
