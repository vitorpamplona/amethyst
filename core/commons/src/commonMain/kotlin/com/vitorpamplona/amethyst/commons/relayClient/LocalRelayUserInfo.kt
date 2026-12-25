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
package com.vitorpamplona.amethyst.commons.relayClient

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTargetsEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent

/**
 * What the app needs from a user before it can do anything with them: the profile, where they
 * read and write (outbox, DM and key-package relays), and how to pay them. With these on the local
 * relays, the follow list's relays and the profiles are there at startup and offline.
 *
 * Every one is replaceable, so a user holds at most one of each: bounded, unlike everything else
 * the app sees, which is why only these wait for a local relay that is not connected.
 */
val LocalRelayUserInfoKinds =
    setOf(
        MetadataEvent.KIND,
        AdvertisedRelayListEvent.KIND,
        DmRelayListEvent.KIND,
        PaymentTargetsEvent.KIND,
        Bolt12OfferListEvent.KIND,
        NutzapInfoEvent.KIND,
        KeyPackageRelayListEvent.KIND,
    )

/**
 * The [LocalRelayUserInfoKinds] events that local relays not connected yet are owed: the newest
 * version per user and kind, each with the relays still owed it. Bounded by [max]: past it the
 * longest-held go first, and the local relay sync and the next copy of them catch up.
 */
class PendingUserInfo(
    private val max: Int = MAX_PENDING,
) {
    private data class Key(
        val kind: Int,
        val pubKey: HexKey,
    )

    private class Entry(
        var event: Event,
        val owed: MutableSet<NormalizedRelayUrl>,
    )

    private val lock = KmpLock()
    private val entries = LinkedHashMap<Key, Entry>()

    val size: Int get() = lock.withLock { entries.size }

    fun isEmpty(): Boolean = lock.withLock { entries.isEmpty() }

    /** Owes [relays] [event], or the newer version of it already held. */
    fun hold(
        event: Event,
        relays: Collection<NormalizedRelayUrl>,
    ) {
        if (relays.isEmpty()) return
        lock.withLock {
            val key = Key(event.kind, event.pubKey)
            val entry = entries[key]
            if (entry == null) {
                entries[key] = Entry(event, relays.toMutableSet())
                while (entries.size > max) {
                    entries.remove(entries.keys.first())
                }
            } else {
                if (event.createdAt > entry.event.createdAt) entry.event = event
                entry.owed.addAll(relays)
            }
        }
    }

    /** Takes what [relay] is owed: it is no longer owed it. */
    fun takeFor(relay: NormalizedRelayUrl): List<Event> =
        lock.withLock {
            val taken = ArrayList<Event>()
            val iterator = entries.values.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.owed.remove(relay)) {
                    taken.add(entry.event)
                    if (entry.owed.isEmpty()) iterator.remove()
                }
            }
            taken
        }

    /** Forgets what relays no longer in [localRelays] are owed. */
    fun retainOnly(localRelays: Set<NormalizedRelayUrl>) =
        lock.withLock {
            val iterator = entries.values.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.owed.retainAll(localRelays) && entry.owed.isEmpty()) iterator.remove()
            }
        }

    companion object {
        /** Several follow lists' worth of users, each with all seven kinds. */
        const val MAX_PENDING = 10_000
    }
}
