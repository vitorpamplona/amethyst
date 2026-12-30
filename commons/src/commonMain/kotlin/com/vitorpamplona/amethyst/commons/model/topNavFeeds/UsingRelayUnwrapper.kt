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
package com.vitorpamplona.amethyst.commons.model.topNavFeeds

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relays.dialableRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.mapOfSet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform

class UsingRelayUnwrapper {
    fun usersPerRelay(relayListNotes: Array<NoteState>): Map<NormalizedRelayUrl, Set<HexKey>> = usersPerRelay(relayListNotes, null)

    /**
     * [memo], when given, remembers each position's relays by event identity, so a rebuild after one
     * list arrived parses only that list and not every other one again.
     */
    private fun usersPerRelay(
        relayListNotes: Array<NoteState>,
        memo: ListedRelaysMemo?,
    ): Map<NormalizedRelayUrl, Set<HexKey>> =
        mapOfSet {
            relayListNotes.forEachIndexed { index, noteState ->
                val note = noteState.note

                val authorHex =
                    if (note is AddressableNote) {
                        note.address.pubKeyHex
                    } else {
                        note.author?.pubkeyHex
                    }

                if (authorHex != null) {
                    val relays = if (memo != null) memo.listed(index, note.event) else listedRelays(note.event)
                    relays.forEach { add(it, authorHex) }
                }
            }
        }

    fun <T> usersPerRelaySnapshot(
        users: Set<HexKey>,
        cache: ICacheProvider,
        transformation: (Map<NormalizedRelayUrl, Set<HexKey>>) -> T,
    ): T {
        val nip65RelayNotes =
            users
                .map { pubkeyHex ->
                    cache
                        .getOrCreateAddressableNote(AdvertisedRelayListEvent.createAddress(pubkeyHex))
                        .flow()
                        .metadata.stateFlow.value
                }.toTypedArray()

        val nip17RelayNotes =
            users
                .map { pubkeyHex ->
                    cache
                        .getOrCreateAddressableNote(DmRelayListEvent.createAddress(pubkeyHex))
                        .flow()
                        .metadata.stateFlow.value
                }.toTypedArray()

        return transformation(usersPerRelay(nip65RelayNotes + nip17RelayNotes))
    }

    /**
     * Who uses each relay, updated as the relay lists of [users] arrive. While they arrive in a burst,
     * as at a cold start, the map is rebuilt at most once per [OutboxRelayLoader.THROTTLE_MS] instead
     * of once per list, and an equal map is not emitted again.
     */
    fun <T> toUsersPerRelayFlow(
        users: Set<HexKey>,
        cache: ICacheProvider,
        transformation: (Map<NormalizedRelayUrl, Set<HexKey>>) -> T,
    ): Flow<T> {
        val relayNoteFlows =
            users.map { pubkeyHex ->
                val note = cache.getOrCreateAddressableNote(AdvertisedRelayListEvent.createAddress(pubkeyHex))
                note.flow().metadata.stateFlow
            } +
                users.map { pubkeyHex ->
                    val note = cache.getOrCreateAddressableNote(DmRelayListEvent.createAddress(pubkeyHex))
                    note.flow().metadata.stateFlow
                }

        if (relayNoteFlows.isEmpty()) return MutableStateFlow(transformation(emptyMap()))

        return flow {
            val memo = ListedRelaysMemo(relayNoteFlows.size)

            emitAll(
                combine(relayNoteFlows) { it }
                    .conflate()
                    .transform { relayListNotes ->
                        emit(usersPerRelay(relayListNotes, memo))
                        // The lists that arrive meanwhile are conflated into the next rebuild.
                        delay(OutboxRelayLoader.THROTTLE_MS)
                    },
            )
        }.distinctUntilChanged().map { transformation(it) }
    }

    /**
     * The relays of the list at each position, by event identity. Only one coroutine at a time uses
     * it: the transform of [toUsersPerRelayFlow].
     */
    private class ListedRelaysMemo(
        size: Int,
    ) {
        private val events = arrayOfNulls<Event>(size)
        private val relays = Array<Collection<NormalizedRelayUrl>>(size) { emptyList() }

        fun listed(
            index: Int,
            event: Event?,
        ): Collection<NormalizedRelayUrl> {
            if (events[index] !== event) {
                relays[index] = listedRelays(event)
                events[index] = event
            }
            return relays[index]
        }
    }

    companion object {
        /** Other users' lists: only the relays we may dial for them. */
        private fun listedRelays(event: Event?): Collection<NormalizedRelayUrl> =
            when (event) {
                is AdvertisedRelayListEvent -> event.relaysNorm().filter { it.isDialableFromOthers() }
                is DmRelayListEvent -> event.dialableRelays()
                else -> emptyList()
            }
    }
}
