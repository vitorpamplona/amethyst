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

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupWork
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupWorkStore
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey

/**
 * marmot-kmp's [DeviceGroupWork] over [blobs], where a history delivery that arrives before its chat
 * is written alone instead of with the up to 256 others that wait (32 KiB each).
 *
 * An [IndexedBlobRecord]: [RECORD] holds a whole `DeviceGroupWork`, written by [save], that an app
 * without [updateKept] reads too; [INDEX] what [updateKept] changed since, keyed by the SHA-256 of
 * a delivery's content; [DELIVERY]`<sha256>` one added delivery each, as a `DeviceGroupWork` that
 * holds only it. A delivery blob that is gone costs that delivery alone. One that is there but
 * cannot be read, like a record or index that cannot, fails [load], so marmot-kmp keeps the record
 * untouched (a newer build may read it) and shows it as unreadable (`onWorkLoadError`) for the user
 * to start over.
 */
class DeviceGroupWorkBlobStore(
    blobs: DeviceGroupBlobs,
) : DeviceGroupWorkStore {
    private val stored = IndexedBlobRecord(blobs, RECORD, INDEX, DELIVERY, Codec, skipUnreadableEntries = false)

    override suspend fun load(): DeviceGroupWork? = stored.load()

    override suspend fun save(work: DeviceGroupWork) = stored.save(work)

    override suspend fun updateKept(
        added: List<DeviceGroupWork.KeptDelivery>,
        removed: List<DeviceGroupWork.KeptDelivery>,
    ): Boolean {
        stored.update(added, removed.map { hashOf(it) })
        return true
    }

    private object Codec : IndexedBlobRecord.Codec<DeviceGroupWork, DeviceGroupWork.KeptDelivery> {
        override fun encode(record: DeviceGroupWork) = record.encode()

        override fun decode(bytes: ByteArray) = DeviceGroupWork.decode(bytes)

        override fun entries(record: DeviceGroupWork) = record.kept

        override fun withEntries(
            record: DeviceGroupWork?,
            entries: List<DeviceGroupWork.KeptDelivery>,
        ) = (record ?: DeviceGroupWork()).copy(kept = entries)

        override fun keyOf(entry: DeviceGroupWork.KeptDelivery) = hashOf(entry)

        override fun encodeEntry(entry: DeviceGroupWork.KeptDelivery) = DeviceGroupWork(kept = listOf(entry)).encode()

        override fun decodeEntry(bytes: ByteArray) = DeviceGroupWork.decode(bytes).kept.single()
    }

    companion object {
        const val RECORD = "device_group_work"
        const val INDEX = "device_group_work_index"
        const val DELIVERY = "device_group_kept_"

        private fun hashOf(delivery: DeviceGroupWork.KeptDelivery): HexKey = sha256(delivery.content.encodeToByteArray()).toHexKey()
    }
}
