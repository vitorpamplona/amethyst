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
package com.vitorpamplona.amethyst.commons.cordn

import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnBackup
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toOkioPath
import okio.Sink
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Restoring a backup leaves the old state or the new one, never neither and never a mix. */
class CordnBackupFilesTest {
    private object Plain : CordnBlobCipher {
        override fun encrypt(bytes: ByteArray) = bytes

        override fun decrypt(bytes: ByteArray) = bytes
    }

    /** A disk that is full: nothing new can be written. */
    private class FullDisk : ForwardingFileSystem(platformFileSystem) {
        override fun sink(
            file: Path,
            mustCreate: Boolean,
        ): Sink = throw IOException("no space left on device")
    }

    private val rootFile = createTempDirectory("cordn-backup").toFile()
    private val root = rootFile.toOkioPath()
    private val account = "a".repeat(64)
    private val coordinator = CoordinatorConfig("b".repeat(64), listOf(RelayUrlNormalizer.normalizeOrNull("wss://coord.example")!!))

    @AfterTest
    fun cleanUp() {
        rootFile.deleteRecursively()
    }

    private fun stores(fileSystem: FileSystem = platformFileSystem) = CordnMigrationStores.storesFor(root, account, Plain, fileSystem, coordinator.pubKey)

    private suspend fun groups() = stores().groups.listGroups().sorted()

    /** A sealed copy of the state now on disk. */
    private suspend fun backup(): CordnBackup.Archive = CordnBackupFiles.open(CordnBackupFiles.export(root, account, Plain, listOf(coordinator), "pass"), "pass", account)

    @Test
    fun aRestoreReplacesWhatWasThere() =
        runTest {
            stores().groups.saveGroup("old", byteArrayOf(1))
            val archive = backup()
            stores().groups.saveGroup("newer", byteArrayOf(2))

            CordnBackupFiles.restore(root, account, Plain, archive)

            assertEquals(listOf("old"), groups())
            assertEquals(listOf(account), rootFile.resolve("cordn").list()?.toList(), "nothing of the swap stays behind")
        }

    @Test
    fun aRestoreThatFailsKeepsWhatWasThere() =
        runTest {
            stores().groups.saveGroup("old", byteArrayOf(1))
            val archive = backup()
            stores().groups.saveGroup("newer", byteArrayOf(2))

            assertFailsWith<IOException> { CordnBackupFiles.restore(root, account, Plain, archive, FullDisk()) }

            assertEquals(listOf("newer", "old"), groups())
        }
}
