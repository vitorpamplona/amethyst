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

import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupSignInStore
import com.vitorpamplona.marmot.features.deviceGroup.ReceivedInventory
import com.vitorpamplona.marmot.features.deviceGroup.ReceivedInventoryStore
import com.vitorpamplona.marmot.features.deviceGroup.SignInBook
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException

/**
 * marmot-kmp's sign-in book (listed sign-ins, their answers, the compromise warning's seen marks)
 * over this account's encrypted local blobs; in memory when there are none.
 */
class SignInBookBlobStore(
    private val blobs: DeviceGroupBlobs?,
) : DeviceGroupSignInStore {
    private var memory: SignInBook? = null

    override suspend fun load(): SignInBook? = if (blobs == null) memory else blobs.load(RECORD)?.let { SignInBook.decode(it) }

    override suspend fun save(book: SignInBook) {
        if (blobs == null) memory = book else blobs.save(RECORD, book.encode())
    }

    companion object {
        const val RECORD = "sign_in_book"
    }
}

/** The post-link chat inventory this new device received, over this account's encrypted local blobs. */
class ReceivedInventoryBlobStore(
    private val blobs: DeviceGroupBlobs,
) : ReceivedInventoryStore {
    override suspend fun load(): ReceivedInventory? = blobs.load(RECORD)?.let { ReceivedInventory.decode(it) }

    override suspend fun save(inventory: ReceivedInventory?) {
        if (inventory == null) blobs.delete(RECORD) else blobs.save(RECORD, inventory.encode())
    }

    companion object {
        const val RECORD = "received_inventory"
    }
}

/**
 * This device's own device-group notices: the user saw "This device was unlinked", and waved off
 * the offer to link this device. Persisted format: `uint8 version = 1; uint8 flags` (0x01 unlinked
 * seen, 0x02 link offer dismissed); frozen in `DeviceGroupSignInStoresTest`.
 */
data class DeviceNotices(
    val unlinkedSeen: Boolean = false,
    val linkOfferDismissed: Boolean = false,
) {
    fun encode(): ByteArray = byteArrayOf(VERSION.toByte(), ((if (unlinkedSeen) 0x01 else 0) or (if (linkOfferDismissed) 0x02 else 0)).toByte())

    suspend fun save(blobs: DeviceGroupBlobs?) {
        blobs?.save(RECORD, encode())
    }

    companion object {
        private const val TAG = "DeviceNotices"
        const val VERSION = 1
        const val RECORD = "device_group_notices"

        fun decode(bytes: ByteArray): DeviceNotices {
            require(bytes.size == 2 && bytes[0].toInt() == VERSION) { "unknown device notices" }
            val flags = bytes[1].toInt()
            require(flags and 0x03.inv() == 0) { "unknown device notice flags" }
            return DeviceNotices(flags and 0x01 != 0, flags and 0x02 != 0)
        }

        /** The saved notices; none when there are no blobs or the record cannot be read. */
        suspend fun load(blobs: DeviceGroupBlobs?): DeviceNotices =
            try {
                blobs?.load(RECORD)?.let { decode(it) } ?: DeviceNotices()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not read the device notices", e)
                DeviceNotices()
            }
    }
}
