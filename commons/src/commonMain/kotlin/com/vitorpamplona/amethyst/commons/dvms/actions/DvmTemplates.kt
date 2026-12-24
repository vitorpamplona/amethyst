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
package com.vitorpamplona.amethyst.commons.dvms.actions

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.DvmContentDiscoveryRequestEvent

/**
 * NIP-90 content-discovery requests (kind 5300) as the app's DVM feed (`Account.requestDVMContentDiscovery`)
 * and `amy dvm request` build them: the reply is asked to come to the requester's inbox.
 */
object DvmTemplates {
    fun contentDiscovery(
        dvm: HexKey,
        forUser: HexKey,
        replyRelays: Set<NormalizedRelayUrl>,
    ): EventTemplate<DvmContentDiscoveryRequestEvent> = DvmContentDiscoveryRequestEvent.build(dvm, forUser, replyRelays)

    /**
     * Where a request reaches [dvm]: its NIP-65 inbox when it has one, else every relay it was seen
     * on and the hints for its key (the app's `dvmRequestRelays`).
     */
    fun requestRelays(
        dvmInbox: Collection<NormalizedRelayUrl>?,
        dvmSeenOn: Collection<NormalizedRelayUrl>,
        hints: Collection<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> = dvmInbox?.toSet()?.ifEmpty { null } ?: (dvmSeenOn + hints).toSet()
}
