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

import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupBlobs
import com.vitorpamplona.marmot.features.groupReInit.MarmotReInitStore

/**
 * marmot-kmp's group ReInit state (`features/group-reinit.md`) in the account's encrypted local
 * blobs: the KeyPackage offers this device made (their private keys join the successor), the
 * upgrades it runs as an admin (the successor creator's key), the Welcomes still to deliver, and
 * the predecessor-to-successor lineage the chat list follows.
 *
 * One blob per [MarmotReInitStore] record, named [PREFIX] + the record's key (a predecessor's
 * nostr group id in hex, or `global`), so a change to one upgrade re-encrypts that upgrade's
 * record alone. [LEGACY] is the single blob versions before the records wrote; marmot-kmp reads it
 * once, writes its records and deletes it.
 */
class MarmotReInitBlobStore(
    private val blobs: DeviceGroupBlobs,
) : MarmotReInitStore {
    override suspend fun load(key: String): ByteArray? = blobs.load(name(key))

    override suspend fun save(
        key: String,
        bytes: ByteArray,
    ) = blobs.save(name(key), bytes)

    override suspend fun delete(key: String) = blobs.delete(name(key))

    override suspend fun keys(): Set<String> = blobs.names().filter { it.startsWith(PREFIX) }.mapTo(HashSet()) { it.removePrefix(PREFIX) }

    override suspend fun loadLegacy(): ByteArray? = blobs.load(LEGACY)

    override suspend fun deleteLegacy() = blobs.delete(LEGACY)

    private fun name(key: String): String {
        require(key.isNotEmpty() && key.all { it.isLetterOrDigit() }) { "bad ReInit record key $key" }
        return PREFIX + key
    }

    companion object {
        /** The single blob of layouts 1 to 3. */
        const val LEGACY = "marmot_group_reinit"

        const val PREFIX = "marmot_group_reinit_"
    }
}
