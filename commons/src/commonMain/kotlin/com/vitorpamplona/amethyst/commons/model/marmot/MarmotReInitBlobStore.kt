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
 */
class MarmotReInitBlobStore(
    private val blobs: DeviceGroupBlobs,
) : MarmotReInitStore {
    override suspend fun load(): ByteArray? = blobs.load(NAME)

    override suspend fun save(bytes: ByteArray) = blobs.save(NAME, bytes)

    private companion object {
        const val NAME = "marmot_group_reinit"
    }
}
