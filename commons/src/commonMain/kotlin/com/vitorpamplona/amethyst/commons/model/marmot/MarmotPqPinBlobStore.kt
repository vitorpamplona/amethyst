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
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPinStore

/**
 * marmot-kmp's post-quantum key pins (`PeerPqKeyPins`) in the account's encrypted local blobs, like
 * the chat settings and the tree blob ledger beside them: which key each peer showed first, and the
 * open key-change alerts.
 */
class MarmotPqPinBlobStore(
    private val blobs: DeviceGroupBlobs,
) : PeerPqKeyPinStore {
    override suspend fun load(): ByteArray? = blobs.load(NAME)

    override suspend fun save(bytes: ByteArray) = blobs.save(NAME, bytes)

    private companion object {
        const val NAME = "marmot_pq_pins"
    }
}
