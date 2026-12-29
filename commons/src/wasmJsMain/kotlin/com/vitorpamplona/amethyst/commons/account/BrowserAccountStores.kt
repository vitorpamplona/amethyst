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
package com.vitorpamplona.amethyst.commons.account

import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.util.BrowserStorageException
import com.vitorpamplona.amethyst.commons.util.PersistentFiles
import com.vitorpamplona.marmot.groups.MlsGroupStateStore
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageBundleStore
import com.vitorpamplona.marmot.protocolCore.MarmotPublishObligationStore
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import okio.Path

/**
 * The browser's [AccountStoreFactory]: [EncryptedFileAccountStores], whose writes of MLS keys return
 * only once they are stored.
 *
 * Marmot sends a message after the save of the ratchet position it used, so that a crash never brings
 * back a position whose keys already encrypted something. Elsewhere the save ends in an `fsync`; here
 * the file is only in memory until [PersistentFiles] writes it, so each of these saves waits for that,
 * and fails, which stops the send, when it can't be written. The rest (messages, push state) is
 * written behind.
 */
object BrowserAccountStores : AccountStoreFactory {
    override fun open(
        accountDir: Path,
        newAccount: Boolean,
    ): AccountStores {
        val files = EncryptedFileAccountStores.open(accountDir, newAccount)
        return AccountStores(
            mlsGroupStateStore = files.mlsGroupStateStore?.let(::StoredGroupStates),
            marmotMessageStore = files.marmotMessageStore,
            marmotKeyPackageStore = files.marmotKeyPackageStore?.let(::StoredKeyPackages),
            marmotPublishObligationStore = files.marmotPublishObligationStore?.let(::StoredObligations),
            marmotIngestDedupStore = files.marmotIngestDedupStore,
            marmotPushStateStore = files.marmotPushStateStore,
            marmotDeviceGroupSwitch = files.marmotDeviceGroupSwitch,
            marmotLocalBlobs = files.marmotLocalBlobs?.let(::StoredBlobs),
            marmotDevicePlatform = files.marmotDevicePlatform,
            marmotPostQuantumSwitch = files.marmotPostQuantumSwitch,
        )
    }
}

private class StoredGroupStates(
    private val files: MlsGroupStateStore,
) : MlsGroupStateStore by files {
    override suspend fun save(
        nostrGroupId: String,
        state: ByteArray,
    ) {
        files.save(nostrGroupId, state)
        PersistentFiles.flush()
    }

    override suspend fun saveSenderRatchet(
        nostrGroupId: String,
        state: ByteArray,
    ): Boolean =
        try {
            val saved = files.saveSenderRatchet(nostrGroupId, state)
            PersistentFiles.flush()
            saved
        } catch (e: BrowserStorageException) {
            // Logged by PersistentFiles. False asks for a full save, which throws if this goes on.
            false
        }
}

private class StoredKeyPackages(
    private val files: KeyPackageBundleStore,
) : KeyPackageBundleStore by files {
    override suspend fun save(snapshot: ByteArray) {
        files.save(snapshot)
        PersistentFiles.flush()
    }
}

private class StoredObligations(
    private val files: MarmotPublishObligationStore,
) : MarmotPublishObligationStore by files {
    override suspend fun save(
        obligationId: HexKey,
        bytes: ByteArray,
    ) {
        files.save(obligationId, bytes)
        PersistentFiles.flush()
    }
}

private class StoredBlobs(
    private val files: DeviceGroupBlobs,
) : DeviceGroupBlobs by files {
    override suspend fun save(
        name: String,
        bytes: ByteArray,
    ) {
        files.save(name, bytes)
        PersistentFiles.flush()
    }
}
