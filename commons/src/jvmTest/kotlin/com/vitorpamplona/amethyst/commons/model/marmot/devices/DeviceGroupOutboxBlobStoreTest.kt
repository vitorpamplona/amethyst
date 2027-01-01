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
import com.vitorpamplona.marmot.OutboundGroupEvent
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupOutbox
import com.vitorpamplona.quartz.marmot.mip03GroupMessages.GroupEvent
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

class DeviceGroupOutboxBlobStoreTest {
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

    private fun entry(
        n: Int,
        size: Int = 10,
    ): OutboundGroupEvent {
        val group = "11".repeat(32)
        val event = GroupEvent(n.toString(16).padStart(64, '0'), "22".repeat(32), 1_800_000_000L + n, arrayOf(arrayOf("h", group)), "payload $n " + "x".repeat(size), "33".repeat(64))
        return OutboundGroupEvent(event, group, "message-$n", epoch = n.toLong())
    }

    private fun id(n: Int) = entry(n).signedEvent.id

    private fun outbox(vararg n: Int) = DeviceGroupOutbox(n.map { entry(it) })

    /** The outbox as JSON, since an event has no value equality. */
    private fun DeviceGroupOutbox?.shown() = this?.events?.map { listOf(it.signedEvent.toJson(), it.nostrGroupId, it.marmotMessageId, it.epoch.toString()) }

    private fun CrashingBlobs.entries() = saved.keys.filter { it.startsWith(DeviceGroupOutboxBlobStore.ENTRY) }

    /** What the store before this one wrote, the whole outbox in one blob, still loads, and the first update keeps it. */
    @Test
    fun anOutboxWrittenWholeLoadsAndKeepsItsEntries() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            blobs.saved[DeviceGroupBlobStores.OUTBOX] = outbox(1, 2).encode()
            assertEquals(outbox(1, 2).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
            assertTrue(DeviceGroupOutboxBlobStore(blobs).update(listOf(entry(3)), listOf(id(1))))
            assertEquals(outbox(2, 3).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
            // Every entry still in the outbox is in some blob: a whole save writes them all back.
            val store = DeviceGroupOutboxBlobStore(blobs)
            store.save(checkNotNull(store.load()))
            assertEquals(setOf(DeviceGroupBlobStores.OUTBOX), blobs.names())
            assertEquals(outbox(2, 3).shown(), DeviceGroupOutbox.decode(blobs.saved.getValue(DeviceGroupBlobStores.OUTBOX)).shown())
        }

    @Test
    fun anEnqueueOrAckWritesOnlyItself() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            val store = DeviceGroupOutboxBlobStore(blobs)
            val size = 32 * 1024
            store.save(DeviceGroupOutbox(List(200) { entry(it, size) }))
            blobs.bytesWritten = 0
            repeat(56) { assertTrue(store.update(listOf(entry(200 + it, size)), listOf(id(it)))) }
            assertTrue("wrote ${blobs.bytesWritten} bytes", blobs.bytesWritten < 56L * (size + 8 * 1024))
            assertEquals(DeviceGroupOutbox(List(200) { entry(56 + it, size) }).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
        }

    @Test
    fun updatesKeepTheirOrderAcrossARestartAndTheNextSaveReplacesThem() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            assertEquals(null, DeviceGroupOutboxBlobStore(blobs).load())
            DeviceGroupOutboxBlobStore(blobs).update(listOf(entry(1)), emptyList())
            assertEquals("kept without any record yet", outbox(1).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())

            DeviceGroupOutboxBlobStore(blobs).save(outbox(1, 2))
            assertTrue(blobs.entries().isEmpty())
            // Each on a store that has read nothing, as after a restart.
            DeviceGroupOutboxBlobStore(blobs).update(listOf(entry(3), entry(4)), listOf(id(1), id(9)))
            assertEquals(outbox(2, 3, 4).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
            DeviceGroupOutboxBlobStore(blobs).update(listOf(entry(1)), listOf(id(3)))
            assertEquals("removed, then queued again at the end", outbox(2, 4, 1).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
            assertEquals("the acknowledged entry is gone", 2, blobs.entries().size)

            DeviceGroupOutboxBlobStore(blobs).save(outbox(2))
            assertEquals(outbox(2).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
            assertEquals("a save leaves the one record older versions read", setOf(DeviceGroupBlobStores.OUTBOX), blobs.names())
        }

    /** Every write of every change is a place to crash: what loads after is the outbox before or the outbox after. */
    @Test
    fun aCrashLeavesTheOldOutboxOrTheNewOne() =
        runBlocking<Unit> {
            val random = Random(45)
            repeat(300) { round ->
                val blobs = CrashingBlobs()
                var store = DeviceGroupOutboxBlobStore(blobs)
                var expected = outbox()
                store.save(expected)
                repeat(12) {
                    val next: DeviceGroupOutbox
                    val change: suspend (DeviceGroupOutboxBlobStore) -> Unit
                    if (random.nextInt(3) == 0) {
                        next = outbox(*IntArray(5) { it }.filter { random.nextBoolean() }.toIntArray())
                        change = { it.save(next) }
                    } else {
                        val held = expected.events.map { it.signedEvent.id }
                        val removed = held.filter { random.nextInt(3) == 0 }
                        val added = List(5) { entry(it) }.filter { it.signedEvent.id !in held && random.nextInt(3) == 0 }
                        next = DeviceGroupOutbox(expected.events.filter { it.signedEvent.id !in removed } + added)
                        change = { it.update(added, removed) }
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
                        store = DeviceGroupOutboxBlobStore(blobs)
                        if (random.nextBoolean()) {
                            store.save(next)
                            expected = next
                        } else {
                            val found = checkNotNull(store.load())
                            assertTrue("round $round", found.shown() == expected.shown() || found.shown() == next.shown())
                            expected = found
                        }
                    } else {
                        expected = next
                    }
                    assertEquals("round $round", expected.shown(), DeviceGroupOutboxBlobStore(CrashingBlobs(HashMap(blobs.saved))).load().shown())
                }
                store.save(outbox())
                assertEquals("no entry is left behind", setOf(DeviceGroupBlobStores.OUTBOX), blobs.names())
            }
        }

    @Test
    fun entriesAreEncryptedAtRestAndDeleted() =
        runBlocking<Unit> {
            val dir = folder.newFolder()

            fun store() = DeviceGroupOutboxBlobStore(EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key"))))

            fun files() = File(dir, EncryptedDeviceGroupBlobs.DIR).listFiles().orEmpty()
            store().save(outbox(1))
            store().update(listOf(entry(2)), listOf(id(1)))
            assertEquals(outbox(2).shown(), store().load().shown())
            assertEquals(3, files().size)
            files().forEach { assertFalse(it.name, it.readBytes().decodeToString().contains("payload 2")) }
            store().save(outbox(2))
            assertEquals(listOf("${DeviceGroupBlobStores.OUTBOX}.bin"), files().map { it.name })
        }

    /**
     * An entry the index names that is gone (a power loss after the index was renamed in) or cannot
     * be read is skipped, not a failure that stops the device group at every start, and the record
     * is written again without it, so the next start reads a consistent one.
     */
    @Test
    fun aMissingOrUnreadableEntryIsSkippedAndTheRecordRewritten() =
        runBlocking<Unit> {
            val blobs = CrashingBlobs()
            DeviceGroupOutboxBlobStore(blobs).save(outbox(1))
            DeviceGroupOutboxBlobStore(blobs).update(listOf(entry(2), entry(3), entry(4)), emptyList())
            blobs.saved.remove(DeviceGroupOutboxBlobStore.ENTRY + id(2))
            blobs.saved[DeviceGroupOutboxBlobStore.ENTRY + id(3)] = byteArrayOf(0x7f, 0x01)
            val store = DeviceGroupOutboxBlobStore(blobs)
            assertEquals(outbox(1, 4).shown(), store.load().shown())
            assertEquals("the index is void, its entries in the record", setOf(DeviceGroupBlobStores.OUTBOX), blobs.names())
            assertEquals(outbox(1, 4).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
            assertTrue(store.update(listOf(entry(5)), listOf(id(1))))
            assertEquals(outbox(4, 5).shown(), DeviceGroupOutboxBlobStore(blobs).load().shown())
        }

    /** An entry that does not decrypt is skipped too; a record or index that does not is still an error. */
    @Test
    fun anEntryThatDoesNotDecryptIsSkipped() =
        runBlocking<Unit> {
            val dir = folder.newFolder()
            val key = File(dir, "secret.key")

            fun store() = DeviceGroupOutboxBlobStore(EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(key)))
            store().save(outbox(1))
            store().update(listOf(entry(2), entry(3)), emptyList())
            // Entry 2 written under another key: there, but it does not decrypt.
            val otherDir = folder.newFolder()
            EncryptedDeviceGroupBlobs(otherDir.toOkioPath(), SecretEncryption(File(otherDir, "other.key"))).save(DeviceGroupOutboxBlobStore.ENTRY + id(2), outbox(2).encode())
            File(File(otherDir, EncryptedDeviceGroupBlobs.DIR), DeviceGroupOutboxBlobStore.ENTRY + id(2) + ".bin")
                .copyTo(File(File(dir, EncryptedDeviceGroupBlobs.DIR), DeviceGroupOutboxBlobStore.ENTRY + id(2) + ".bin"), overwrite = true)
            assertEquals(outbox(1, 3).shown(), store().load().shown())
            assertEquals(outbox(1, 3).shown(), store().load().shown())

            File(File(dir, EncryptedDeviceGroupBlobs.DIR), DeviceGroupBlobStores.OUTBOX + ".bin").writeBytes(byteArrayOf(1, 2, 3))
            assertTrue("the record itself is never taken for empty", runCatching { store().load() }.isFailure)
        }
}
