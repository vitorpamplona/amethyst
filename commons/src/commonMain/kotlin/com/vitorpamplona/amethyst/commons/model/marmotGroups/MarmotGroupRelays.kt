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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers

/**
 * The relays this device dials for a Marmot group, out of the list in the group's MLS metadata.
 *
 * That list is written by whoever created or last edited the group, possibly a stranger who
 * invited us, so it is treated like any relay list from someone else's data: at most [MAX] relays,
 * and none on a loopback, LAN or other private address ([isDialableFromOthers]) unless the account
 * itself uses that relay ([ownRelays]), which keeps a group on the user's own local relay working.
 */
object MarmotGroupRelays {
    const val MAX = 10

    fun select(
        metadataRelays: List<String>?,
        ownRelays: Set<NormalizedRelayUrl> = emptySet(),
    ): Set<NormalizedRelayUrl> {
        if (metadataRelays.isNullOrEmpty()) return emptySet()
        val result = LinkedHashSet<NormalizedRelayUrl>()
        for (raw in metadataRelays) {
            if (result.size >= MAX) break
            val relay = RelayUrlNormalizer.normalizeOrNull(raw) ?: continue
            if (relay.isDialableFromOthers() || relay in ownRelays) result.add(relay)
        }
        return result
    }
}
