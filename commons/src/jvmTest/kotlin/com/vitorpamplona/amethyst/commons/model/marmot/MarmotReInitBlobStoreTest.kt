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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.marmot.EncryptedDeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.marmot.client.InMemoryMlsGroupStateStore
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.features.groupReInit.ReInitPendingWelcome
import com.vitorpamplona.marmot.features.groupReInit.ReInitPredecessor
import com.vitorpamplona.marmot.features.groupReInit.ReInitStoreState
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** [MarmotReInitBlobStore]: marmot-kmp's ReInit records, one encrypted blob each. */
class MarmotReInitBlobStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val a = "a1".repeat(32)
    private val b = "b2".repeat(32)

    private fun blobs(dir: File) = EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key")))

    private fun welcome(
        id: Int,
        group: String,
    ) = ReInitPendingWelcome(id.toString(16).padStart(64, '0'), "0c".repeat(32), "{}", 444, Long.MAX_VALUE, group)

    /** Counts which blobs are written. */
    private class Recording(
        val inner: EncryptedDeviceGroupBlobs,
    ) : DeviceGroupBlobs by inner {
        val writes = mutableListOf<String>()

        override suspend fun save(
            name: String,
            bytes: ByteArray,
        ) {
            writes.add(name)
            inner.save(name, bytes)
        }
    }

    private fun manager(store: MarmotReInitBlobStore) = MarmotManager(NostrSignerInternal(KeyPair()), InMemoryMlsGroupStateStore()).also { it.reInit.store = store }

    @Test
    fun anOlderSingleBlobMovesIntoOneBlobPerUpgrade() =
        runBlocking {
            val dir = folder.newFolder()
            val legacy =
                ReInitStoreState(
                    pendingWelcomes = listOf(welcome(1, "")),
                    lineage = mapOf(a to "d4".repeat(32)),
                    predecessors = listOf(ReInitPredecessor(b, 1_700_000_000, 1_700_600_000)),
                ).encode()
            blobs(dir).save(MarmotReInitBlobStore.LEGACY, legacy)

            val store = MarmotReInitBlobStore(blobs(dir))
            val reInit = manager(store).reInit
            reInit.restore()
            assertEquals(mapOf(a to "d4".repeat(32)), reInit.lineage())
            assertEquals(1_700_600_000L, reInit.predecessorRecord(b)?.abandonmentDeadline)
            assertNull(blobs(dir).load(MarmotReInitBlobStore.LEGACY))
            assertEquals(setOf(a, b, ReInitStoreState.GLOBAL_KEY), store.keys())
            assertEquals(
                setOf("marmot_group_reinit_$a", "marmot_group_reinit_$b", "marmot_group_reinit_global"),
                blobs(dir).names().filter { it.startsWith("marmot_group_reinit") }.toSet(),
            )

            // Reopened, the records read back the same, with no legacy blob to move.
            val again = manager(MarmotReInitBlobStore(blobs(dir))).reInit
            again.restore()
            assertEquals(mapOf(a to "d4".repeat(32)), again.lineage())
        }

    @Test
    fun aDeliveredWelcomeRewritesOnlyItsUpgradesBlob() =
        runBlocking {
            val dir = folder.newFolder()
            val state = ReInitStoreState(pendingWelcomes = listOf(welcome(1, a), welcome(2, a), welcome(3, b)), lineage = mapOf(a to "d4".repeat(32), b to "e5".repeat(32)))
            val seed = MarmotReInitBlobStore(blobs(dir))
            state.records().forEach { (key, record) -> seed.save(key, record.encode()) }
            val bBefore = blobs(dir).load("marmot_group_reinit_$b")!!

            val recording = Recording(blobs(dir))
            val reInit = manager(MarmotReInitBlobStore(recording)).reInit
            reInit.restore()
            reInit.welcomeDelivered(welcome(1, a).id)

            assertEquals(listOf("marmot_group_reinit_$a"), recording.writes)
            assertArrayEquals(bBefore, blobs(dir).load("marmot_group_reinit_$b"))
            assertEquals(listOf(welcome(2, a).id), ReInitStoreState.decode(seed.load(a)).pendingWelcomes.map { it.id })
        }
}
