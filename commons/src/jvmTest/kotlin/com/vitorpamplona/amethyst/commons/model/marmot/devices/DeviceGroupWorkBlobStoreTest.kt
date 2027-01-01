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
package com.vitorpamplona.amethyst.commons.model.marmot.devices

import com.vitorpamplona.amethyst.commons.marmot.EncryptedDeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupWork
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class DeviceGroupWorkBlobStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class Crash : RuntimeException("crash")

    /** Blobs that count what is written, and stop working after [writesLeft] more writes or deletes. */
    private class CrashingBlobs(
        val saved: HashMap<String, ByteArray> = HashMap(),
        var writesLeft: Int = Int.MAX_VALUE,
    ) : DeviceGroupBlobs {
        var bytesWritten = 0L

        private fun step() {
            if (writesLeft == 0) throw Crash()
            writesLeft--
        }

        override suspend fun load(name: String) = saved[name]

        override suspend fun save(
            name: String,
            bytes: ByteArray,
        ) {
            step()
            bytesWritten += bytes.size
            saved[name] = bytes
        }

        override suspend fun delete(name: String) {
            step()
            saved.remove(name)
        }

        override suspend fun names() = saved.keys.toSet()
    }

    private fun delivery(
        n: Int,
        size: Int = 10,
    ) = DeviceGroupWork.KeptDelivery("delivery $n " + "x".repeat(size), ByteArray(32) { n.toByte() }, ByteArray(32) { 7 }, 1_800_000_000L + n)

    private fun work(
        vararg kept: Int,
        owedAt: Long = 1,
    ) = DeviceGroupWork(owed = listOf(DeviceGroupWork.OwedHistory("ab".repeat(32), "cd".repeat(32), owedAt)), kept = kept.map { delivery(it) })

    private fun CrashingBlobs.deliveries() = saved.keys.filter { it.startsWith(DeviceGroupWorkBlobStore.DELIVERY) }

    @Test
    fun anArrivalWritesOnlyItself() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            val store = DeviceGroupWorkBlobStore(blobs)
            val size = 32 * 1024
            store.save(DeviceGroupWork(kept = List(200) { delivery(it, size) }))
            blobs.bytesWritten = 0
            repeat(56) { assertTrue(store.updateKept(listOf(delivery(200 + it, size)), listOf(delivery(it, size)))) }
            assertTrue("wrote ${blobs.bytesWritten} bytes", blobs.bytesWritten < 56L * (size + 8 * 1024))
            assertEquals(List(200) { delivery(56 + it, size) }, DeviceGroupWorkBlobStore(blobs).load()?.kept)
        }

    @Test
    fun updatesSurviveARestartAndTheNextSaveReplacesThem() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            assertEquals(null, DeviceGroupWorkBlobStore(blobs).load())
            DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(1)), emptyList())
            assertEquals("kept without any record yet", listOf(delivery(1)), DeviceGroupWorkBlobStore(blobs).load()?.kept)

            DeviceGroupWorkBlobStore(blobs).save(work(1, 2))
            assertTrue(blobs.deliveries().isEmpty())
            // Each on a store that has read nothing, as after a restart.
            DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(3)), listOf(delivery(1), delivery(9)))
            assertEquals(work(2, 3), DeviceGroupWorkBlobStore(blobs).load())
            DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(1)), listOf(delivery(3)))
            assertEquals("removed, then kept again", work(2, 1), DeviceGroupWorkBlobStore(blobs).load())
            assertEquals("the removed delivery's keys are gone", 1, blobs.deliveries().size)

            DeviceGroupWorkBlobStore(blobs).save(work(2))
            assertEquals(work(2), DeviceGroupWorkBlobStore(blobs).load())
            assertEquals("a save leaves the one record older versions read", setOf(DeviceGroupWorkBlobStore.RECORD), blobs.names())
        }

    /** Every write of every change is a place to crash: what loads after is the state before or the state after. */
    @Test
    fun aCrashLeavesTheOldRecordOrTheNewOne() =
        runBlocking<Unit> {
            val random = Random(38)
            repeat(300) { round ->
                val blobs = CrashingBlobs()
                var store = DeviceGroupWorkBlobStore(blobs)
                var expected = work()
                store.save(expected)
                repeat(12) {
                    val next: DeviceGroupWork
                    val change: suspend (DeviceGroupWorkBlobStore) -> Unit
                    if (random.nextInt(3) == 0) {
                        // Few distinct records, so the same bytes come back under an old index.
                        next = work(*IntArray(5) { it }.filter { random.nextBoolean() }.toIntArray(), owedAt = random.nextLong(1, 3))
                        change = { it.save(next) }
                    } else {
                        val removed = expected.kept.filter { random.nextInt(3) == 0 }
                        val added = List(5) { delivery(it) }.filter { it !in expected.kept && random.nextInt(3) == 0 }
                        next = expected.copy(kept = expected.kept - removed.toSet() + added)
                        change = { it.updateKept(added, removed) }
                    }
                    blobs.writesLeft = if (random.nextBoolean()) random.nextInt(6) else Int.MAX_VALUE
                    val crashed =
                        try {
                            change(store)
                            false
                        } catch (_: Crash) {
                            true
                        }
                    blobs.writesLeft = Int.MAX_VALUE
                    if (crashed) {
                        store = DeviceGroupWorkBlobStore(blobs)
                        // One crash can follow another before anything loads.
                        if (random.nextBoolean()) {
                            store.save(next)
                            expected = next
                        } else {
                            val found = checkNotNull(store.load())
                            assertTrue("round $round: $found is neither $expected nor $next", found == expected || found == next)
                            expected = found
                        }
                    } else {
                        expected = next
                    }
                    assertEquals("round $round", expected, DeviceGroupWorkBlobStore(CrashingBlobs(HashMap(blobs.saved))).load())
                }
                store.save(work())
                assertEquals("no key is left behind", setOf(DeviceGroupWorkBlobStore.RECORD), blobs.names())
            }
        }

    @Test
    fun anOldIndexDoesNotComeBackWithTheRecordItChanged() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            DeviceGroupWorkBlobStore(blobs).save(work(1))
            DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(2)), listOf(delivery(1)))
            // The save's record is written; the crash comes before the index is deleted.
            blobs.writesLeft = 1
            assertTrue(runCatching { DeviceGroupWorkBlobStore(blobs).save(work(3)) }.isFailure)
            blobs.writesLeft = Int.MAX_VALUE
            val store = DeviceGroupWorkBlobStore(blobs)
            assertEquals(work(3), store.load())
            store.save(work(1))
            assertEquals(work(1), DeviceGroupWorkBlobStore(blobs).load())
        }

    @Test
    fun loadingDeletesDeliveriesACrashLeft() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            DeviceGroupWorkBlobStore(blobs).save(work(1))
            blobs.writesLeft = 1
            assertTrue(runCatching { DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(2)), emptyList()) }.isFailure)
            blobs.writesLeft = Int.MAX_VALUE
            assertEquals(1, blobs.deliveries().size)
            assertEquals(work(1), DeviceGroupWorkBlobStore(blobs).load())
            assertTrue(blobs.deliveries().isEmpty())
        }

    /** marmot-kmp then shows the record as unreadable, and the user's "start over" saves an empty one. */
    @Test
    fun aDamagedIndexOrDeliveryIsAnErrorUntilTheNextSave() =
        runBlocking<Unit> {
            for (damaged in listOf(DeviceGroupWorkBlobStore.INDEX, DeviceGroupWorkBlobStore.DELIVERY)) {
                val blobs = CrashingBlobs()
                DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(1)), emptyList())
                blobs.saved[blobs.names().single { it.startsWith(damaged) }] = byteArrayOf(9)
                val store = DeviceGroupWorkBlobStore(blobs)
                assertTrue(damaged, runCatching { store.load() }.isFailure)
                store.save(DeviceGroupWork())
                assertEquals(DeviceGroupWork(), store.load())
                assertEquals(setOf(DeviceGroupWorkBlobStore.RECORD), blobs.names())
            }
        }

    @Test
    fun deliveriesAreEncryptedAtRestAndDeleted() =
        runBlocking<Unit> {
            val dir = folder.newFolder()

            fun store() = DeviceGroupWorkBlobStore(EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key"))))

            fun files() = File(dir, EncryptedDeviceGroupBlobs.DIR).listFiles().orEmpty()
            store().save(work(1))
            store().updateKept(listOf(delivery(2)), listOf(delivery(1)))
            assertEquals(work(2), store().load())
            assertEquals(3, files().size)
            files().forEach { assertFalse(it.name, it.readBytes().decodeToString().contains("delivery 2")) }
            store().save(work(2))
            assertEquals(listOf("${DeviceGroupWorkBlobStore.RECORD}.bin"), files().map { it.name })
        }

    /**
     * A kept delivery whose blob is gone (a power loss after its index was renamed in) costs that
     * delivery alone, not the whole work record, which only [MarmotDevices.clearUnreadableWork] could
     * then start over: the rest loads, and the record is written again without it.
     */
    @Test
    fun aMissingDeliveryCostsOnlyItself() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            DeviceGroupWorkBlobStore(blobs).save(work(1))
            DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(2)), emptyList())
            val lost = blobs.deliveries().single()
            DeviceGroupWorkBlobStore(blobs).updateKept(listOf(delivery(3)), emptyList())
            blobs.saved.remove(lost)
            assertEquals(work(1, 3), DeviceGroupWorkBlobStore(blobs).load())
            assertEquals(setOf(DeviceGroupWorkBlobStore.RECORD), blobs.names())
            assertEquals(work(1, 3), DeviceGroupWorkBlobStore(blobs).load())
        }
}
