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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip90DVMs.DvmHeartbeatRegistry
import com.vitorpamplona.amethyst.commons.model.nip90DVMs.DvmReplyRegistry
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip90Dvms.dvmHeartbeat.DvmHeartbeatEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A DVM counts as alive on Discover when its heartbeat is fresh or its key answered a request
 * within [DVM_REPLY_MAX_AGE_SECONDS]. Both registries are process-wide objects, so every test uses
 * its own keys. Boundaries are derived from the constant; [theReplyWindowIsAnHour] names its value.
 */
class DvmLivenessTest {
    private val now = 1_760_000_000L

    private val window = DVM_REPLY_MAX_AGE_SECONDS.toLong()

    @Test
    fun theReplyWindowIsAnHour() {
        assertEquals(3600, DVM_REPLY_MAX_AGE_SECONDS, "the reply window was decided as one hour")
    }

    private fun announcement(
        pubKey: HexKey,
        dTag: String,
    ) = AppDefinitionEvent(
        id = pubKey.take(16) + dTag.padEnd(48, '0').take(48),
        pubKey = pubKey,
        createdAt = now - 86_400,
        tags = arrayOf(arrayOf("d", dTag), arrayOf("k", "5300")),
        content = """{"name":"DVM"}""",
        sig = "b".repeat(128),
    )

    @Test
    fun aRecentReplyWithNoHeartbeatPassesTheGate() {
        val app = announcement("a1".repeat(32), "feed")
        DvmReplyRegistry.record(app.pubKey, now - 60, now)

        assertFalse(LocalCache.hasFreshDvmHeartbeat(app, now), "no beat")
        assertTrue(LocalCache.isDvmAlive(app, now), "a reply 60s old is a sign of life")
    }

    @Test
    fun aReplyOlderThanTheWindowDoesNotPassTheGate() {
        val app = announcement("a2".repeat(32), "feed")
        DvmReplyRegistry.record(app.pubKey, now - window - 1, now)

        assertFalse(LocalCache.isDvmAlive(app, now), "one second past the window is stale")
        assertTrue(LocalCache.isDvmAlive(app, now - 1), "exactly the window's age is still fresh")
    }

    @Test
    fun neitherABeatNorAReplyMeansNoLiveness() {
        assertFalse(LocalCache.isDvmAlive(announcement("a3".repeat(32), "feed"), now))
    }

    @Test
    fun aFreshHeartbeatStillPassesWithNoReply() {
        val app = announcement("a4".repeat(32), "feed")
        DvmHeartbeatRegistry.record(Address(DvmHeartbeatEvent.KIND, app.pubKey, app.dTag()), now - 120)

        assertNull(DvmReplyRegistry.latestAt(app.pubKey))
        assertTrue(LocalCache.isDvmAlive(app, now))
    }

    @Test
    fun aReplyVouchesForEveryAnnouncementOfItsKeyAndNoOther() {
        val key = "a5".repeat(32)
        val trending = announcement(key, "trending-24h")
        val latest = announcement(key, "latest")
        val otherKey = announcement("a6".repeat(32), "trending-24h")

        DvmReplyRegistry.record(key, now - 5, now)

        assertTrue(LocalCache.isDvmAlive(trending, now))
        assertTrue(LocalCache.isDvmAlive(latest, now))
        assertFalse(LocalCache.isDvmAlive(otherKey, now), "a reply by one key says nothing of another")
    }

    @Test
    fun theRecordKeepsTheNewestReplyAndNeverMovesBack() {
        val key = "a7".repeat(32)
        DvmReplyRegistry.record(key, now - 30, now)
        DvmReplyRegistry.record(key, now - 600, now)

        assertEquals(now - 30, DvmReplyRegistry.latestAt(key))
    }

    @Test
    fun aFutureReplyIsClampedToNow() {
        val key = "a8".repeat(32)
        DvmReplyRegistry.record(key, now + 7_200, now)

        assertEquals(now, DvmReplyRegistry.latestAt(key))
        assertFalse(
            LocalCache.isDvmAlive(announcement(key, "feed"), now + window + 1),
            "a wrong clock cannot keep a DVM alive past the window",
        )
    }

    @Test
    fun aRecordRevivesOnlyWhenItMakesTheKeyFresh() {
        val key = "a9".repeat(32)
        assertFalse(DvmReplyRegistry.record(key, now - window - 100, now), "a stale first reply revives nothing")
        assertTrue(DvmReplyRegistry.record(key, now - 10, now), "a fresh one after a stale one revives")
        assertFalse(DvmReplyRegistry.record(key, now - 5, now), "already fresh: no second rebuild")
        assertTrue(DvmReplyRegistry.record(key, now + window + 100, now + window + 100), "stale again by then, and fresh again")
    }

    @Test
    fun theBadgeRule() {
        // The badge reads the heartbeat's window (DvmHeartbeatEvent.MAX_AGE_SECONDS, 900 s), not the reply's.
        assertFalse(isDvmMayBeDown(latestBeatAt = 0L, now = now), "never seen a beat: not badged")
        assertFalse(isDvmMayBeDown(latestBeatAt = now - 900, now = now), "seen and fresh: not badged")
        assertTrue(isDvmMayBeDown(latestBeatAt = now - 901, now = now), "seen and stale: badged")
    }
}
