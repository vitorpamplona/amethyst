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

import com.vitorpamplona.marmot.OutboundGroupEvent
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupOutbox
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupOutboxStore
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * marmot-kmp's [DeviceGroupOutbox] over [blobs], where an event queued or acknowledged writes only
 * itself instead of the up to 256 others owed with it (history deliveries of up to 32 KiB among them).
 *
 * An [IndexedBlobRecord]: [RECORD] holds a whole `DeviceGroupOutbox` (its versioned layout, the one
 * written before this store kept entries one by one, so such an outbox still loads), written by
 * [save]; [INDEX] what [update] changed since, keyed by each entry's signed event id; [ENTRY]`<id>`
 * one added entry each, as a `DeviceGroupOutbox` that holds only it. [load] applies them all; one
 * that is gone or unreadable is skipped rather than stopping the device group at every start (an
 * entry is an answer marmot-kmp can owe again), and the record is written again without it.
 */
class DeviceGroupOutboxBlobStore(
    blobs: DeviceGroupBlobs,
) : DeviceGroupOutboxStore {
    private val stored = IndexedBlobRecord(blobs, RECORD, INDEX, ENTRY, Codec)

    override suspend fun load(): DeviceGroupOutbox? = stored.load()

    override suspend fun save(outbox: DeviceGroupOutbox) = stored.save(outbox)

    override suspend fun update(
        added: List<OutboundGroupEvent>,
        removed: Collection<HexKey>,
    ): Boolean {
        stored.update(added, removed)
        return true
    }

    private object Codec : IndexedBlobRecord.Codec<DeviceGroupOutbox, OutboundGroupEvent> {
        override fun encode(record: DeviceGroupOutbox) = record.encode()

        override fun decode(bytes: ByteArray) = DeviceGroupOutbox.decode(bytes)

        override fun entries(record: DeviceGroupOutbox) = record.events

        override fun withEntries(
            record: DeviceGroupOutbox?,
            entries: List<OutboundGroupEvent>,
        ) = DeviceGroupOutbox(entries)

        override fun keyOf(entry: OutboundGroupEvent): HexKey = entry.signedEvent.id

        override fun encodeEntry(entry: OutboundGroupEvent) = DeviceGroupOutbox(listOf(entry)).encode()

        override fun decodeEntry(bytes: ByteArray) = DeviceGroupOutbox.decode(bytes).events.single()
    }

    companion object {
        const val RECORD = "device_group_outbox"
        const val INDEX = "device_group_outbox_index"
        const val ENTRY = "device_group_outbox_entry_"
    }
}
