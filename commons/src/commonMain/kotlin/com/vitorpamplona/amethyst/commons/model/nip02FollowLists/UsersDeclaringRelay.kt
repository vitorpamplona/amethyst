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
package com.vitorpamplona.amethyst.commons.model.nip02FollowLists

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers

/**
 * The users of this list that name [relay] in their NIP-65 list (read or write) or their DM inbox
 * list, once each. A relay we would not dial for someone else (a localhost or LAN address) is
 * nobody's: the same address names a different machine for each of them.
 *
 * Worked out when a relay's screen asks, from the lists the users hold. Kept as a live map of every
 * relay for the whole session, it was rebuilt for every relay list that arrived at a cold start, and
 * only that screen ever read it. Walks every user: call it off the main thread.
 */
fun Collection<User>.declaringRelay(relay: NormalizedRelayUrl): List<User> {
    if (!relay.isDialableFromOthers()) return emptyList()
    val declaring = LinkedHashSet<User>()
    filterTo(declaring) { user -> user.authorRelayList()?.relaysNorm()?.contains(relay) == true }
    filterTo(declaring) { user -> user.dmInboxRelayList()?.allRelays()?.contains(relay) == true }
    return declaring.toList()
}
