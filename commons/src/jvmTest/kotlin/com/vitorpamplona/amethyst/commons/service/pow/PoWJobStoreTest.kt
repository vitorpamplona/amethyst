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
package com.vitorpamplona.amethyst.commons.service.pow

import com.vitorpamplona.amethyst.commons.model.PostRelayTarget
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PoWJobStoreTest {
    private val dir = Files.createTempDirectory("powjobs").toOkioPath()
    private val path = dir / "app" / PoWJobStore.FILE_NAME
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun cleanup() {
        scope.cancel()
        FileSystem.SYSTEM.deleteRecursively(dir)
    }

    private fun store() = PoWJobStore(path, scope)

    private fun job(
        id: String,
        account: String = "a",
        createdAt: Long = TimeUtils.now(),
    ) = PersistedPoWJob(id, account, kind = 1, difficulty = 20, templateJson = "{}", replayType = PersistedPoWJob.REPLAY_BROADCAST, createdAtSec = createdAt)

    @Test
    fun aPostStillMiningIsThereAtTheNextStart() =
        runTest {
            val first = store()
            first.save(job("one"))
            first.save(job("two"))
            first.save(job("other", account = "b"))
            first.remove("one")
            assertEquals(listOf("two"), first.listFor("a").map { it.id })

            assertEquals(listOf("two"), store().listFor("a").map { it.id })
        }

    /** A post started from a relay's feed still goes where the user chose after the app restarts mid-mining. */
    @Test
    fun theRelayTargetOfAMiningPostSurvivesARestart() =
        runTest {
            val relay = NormalizedRelayUrl("wss://nostr.wine/")
            val template = EventTemplate<Event>(TimeUtils.now(), 1, emptyArray(), "hi")
            val first = store()
            first.save(PoWReplay.Schedule(TimeUtils.now() + 60, target = PostRelayTarget(relay, exclusive = true)).toRecord("s", "a", template, 20))
            first.save(PoWReplay.Broadcast(target = PostRelayTarget(relay)).toRecord("b", "a", template, 20))
            first.save(PoWReplay.Broadcast().toRecord("plain", "a", template, 20))
            // Saves are queued: reading through the same store waits for them.
            assertEquals(3, first.listFor("a").size)

            val restored = store().listFor("a").associateBy { it.id }
            assertEquals(relay.url, restored.getValue("s").targetRelay)
            assertTrue(restored.getValue("s").targetExclusive)
            assertEquals(relay.url, restored.getValue("b").targetRelay)
            assertFalse(restored.getValue("b").targetExclusive)
            assertEquals(null, restored.getValue("plain").targetRelay)
        }

    @Test
    fun aRemovedAccountLeavesNothingAndAnOldPostIsDropped() =
        runTest {
            val first = store()
            first.save(job("gone", account = "b"))
            first.save(job("kept"))
            first.save(job("old", createdAt = TimeUtils.now() - 4 * 24 * 3600))
            first.removeForAccount("b")
            first.listFor("a")

            val next = store()
            assertEquals(emptyList(), next.listFor("b"))
            assertEquals(listOf("kept"), next.listFor("a").map { it.id })
        }

    @Test
    fun aBrokenFileStartsOver() =
        runTest {
            FileSystem.SYSTEM.createDirectories(path.parent!!)
            FileSystem.SYSTEM.write(path) { writeUtf8("not json") }
            val store = store()
            assertEquals(emptyList(), store.listFor("a"))
            store.save(job("new"))
            store.listFor("a")
            assertEquals(listOf("new"), store().listFor("a").map { it.id })
        }
}
