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
package com.vitorpamplona.amethyst.commons.service.nwc

import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.tags.ExtensionsTag

/**
 * How a NIP-47 request is shaped for one wallet, from its kind-13194 info event: the
 * encryption it negotiates and whether NWC-06 `metadata` may travel. The app's
 * `NwcSignerState` and amy's NWC client both build every request through it.
 */
object NwcRequestPolicy {
    /**
     * NIP-47 says a client "should always prefer nip44 if supported by the wallet service".
     * False means the wallet does not offer NIP-44 (or its info is unknown): NIP-04, the safe default.
     */
    fun prefersNip44(info: NwcInfoEvent?): Boolean = info?.encryptionSchemes()?.any { it.equals("nip44_v2", ignoreCase = true) } == true

    /**
     * Strips NWC-06 `metadata` from [request] in place unless the wallet advertised it
     * understands the field: a wallet that does not may refuse the request or log it in the
     * clear. Requests are built per send, so mutating is safe.
     */
    fun dropMetadataIfUnsupported(
        request: Request,
        info: NwcInfoEvent?,
    ) {
        val carrier = request.metadataCarrier ?: return
        if (carrier.metadata == null || info?.supportsExtension(ExtensionsTag.METADATA_CONVENTIONS) == true) return
        carrier.metadata = null
    }
}
