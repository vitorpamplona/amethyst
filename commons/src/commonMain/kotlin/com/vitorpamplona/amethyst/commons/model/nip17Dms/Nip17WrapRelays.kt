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
package com.vitorpamplona.amethyst.commons.model.nip17Dms

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.amethyst.commons.relays.dialableRelays
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/** Which of [Nip17WrapRelays.resolve]'s sources a gift wrap's relays came from. */
enum class Nip17WrapRelaySource {
    /** The recipient's NIP-17 DM inbox (kind:10050), the relays NIP-17 names. */
    KIND_10050,

    /** Our own copy, with no kind:10050 of ours: our NIP-65 inbox plus local relays. */
    NOTIFICATION,

    /** The recipient's NIP-65 read (inbox) relays. */
    NIP65_INBOX,

    /** Where the recipient was seen: the cache's relay hints for their key. */
    HINTS,

    /** Nowhere: nothing about the recipient is known. */
    NONE,
}

/** Where one gift wrap goes and why ([source]). */
class Nip17WrapRelaySet(
    val relays: Set<NormalizedRelayUrl>,
    val source: Nip17WrapRelaySource,
)

/**
 * The one place that decides where a NIP-17 gift wrap addressed to a recipient is published, for
 * the app ([com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner] routes every kind:1059
 * here) and `amy dm`:
 *
 *  1. the recipient's kind:10050, the relays a NIP-17 client should use, without the local relays
 *     of someone else's list (unless they are in [resolve]'s `myRelays` or our own kind:10050 too);
 *     our own copy goes to all of our kind:10050, local relays included;
 *  2. without one, for our own copy, our notification relays (NIP-65 inbox plus local relays);
 *  3. for someone else, their NIP-65 read relays;
 *  4. then the relays the cache has seen them on.
 *
 * NIP-17 says a client "shouldn't try" without a kind:10050. The app tries anyway, so a message to
 * a new account still arrives; `amy dm send --strict` keeps only step 1 ([strict]).
 */
object Nip17WrapRelays {
    fun resolve(
        cache: EventCache,
        recipient: HexKey,
        me: HexKey,
        myRelays: (() -> Set<NormalizedRelayUrl>)? = null,
        notificationRelays: () -> Set<NormalizedRelayUrl>,
    ): Nip17WrapRelaySet {
        val myDmInbox = cache.getUserIfExists(me)?.dmInboxRelayList()?.allRelays()

        // Our own copy goes to every relay of our kind:10050, local ones included.
        if (recipient == me && !myDmInbox.isNullOrEmpty()) return Nip17WrapRelaySet(myDmInbox.toSet(), Nip17WrapRelaySource.KIND_10050)

        // Someone else's local relays are skipped unless they are ours too (OthersRelays.kt):
        // in our lists, or in our own DM inbox.
        val mine by lazy(LazyThreadSafetyMode.NONE) { (myRelays ?: notificationRelays)() + myDmInbox.orEmpty() }

        val dmInbox =
            cache
                .getOrCreateUser(recipient)
                .dmInboxRelayList()
                ?.dialableRelays(mine)
                ?.ifEmpty { null }
        if (dmInbox != null) return Nip17WrapRelaySet(dmInbox.toSet(), Nip17WrapRelaySource.KIND_10050)

        if (recipient == me) return Nip17WrapRelaySet(notificationRelays(), Nip17WrapRelaySource.NOTIFICATION)

        val inbox =
            cache
                .getUserIfExists(recipient)
                ?.authorRelayList()
                ?.dialableReadRelays(mine)
                ?.toSet()
        if (inbox != null) return Nip17WrapRelaySet(inbox, Nip17WrapRelaySource.NIP65_INBOX)

        val hints = cache.relayHints.hintsForKey(recipient).toSet()
        return Nip17WrapRelaySet(hints, if (hints.isEmpty()) Nip17WrapRelaySource.NONE else Nip17WrapRelaySource.HINTS)
    }

    /**
     * The relays of ours that [resolve] also dials in someone else's list: [myRelays] plus our own
     * kind:10050. A local or LAN relay in a peer's kind:10050 counts only when it is in this set.
     */
    fun mine(
        cache: EventCache,
        me: HexKey,
        myRelays: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> =
        myRelays +
            cache
                .getUserIfExists(me)
                ?.dmInboxRelayList()
                ?.allRelays()
                .orEmpty()

    /** [resolve] reduced to the recipient's kind:10050: empty, so nothing is sent, without one. */
    fun strict(set: Nip17WrapRelaySet): Nip17WrapRelaySet = if (set.source == Nip17WrapRelaySource.KIND_10050) set else Nip17WrapRelaySet(emptySet(), Nip17WrapRelaySource.NONE)
}
