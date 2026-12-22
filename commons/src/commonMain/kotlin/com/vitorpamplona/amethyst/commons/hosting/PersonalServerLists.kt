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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.MyRelayList
import com.vitorpamplona.amethyst.commons.model.addRelayTo
import com.vitorpamplona.amethyst.commons.model.nip65WithRelay
import com.vitorpamplona.amethyst.commons.model.relaysIn
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType

/**
 * The account lists a personal server can join (setup step 5), each with the address it adds.
 * Adding keeps every relay already there: the server joins the user's lists, it doesn't replace them.
 */
enum class PersonalServerList(
    /** The relay list it joins, or null for the Blossom server list. */
    val relayList: MyRelayList?,
    /** The Checkup roles whose history "copy my history" fills into this address. */
    val roles: List<RelayRole>,
) {
    HOME(MyRelayList.OUTBOX, listOf(RelayRole.OUTBOX)),
    INBOX(MyRelayList.INBOX, listOf(RelayRole.INBOX)),
    DM(MyRelayList.DM_INBOX, listOf(RelayRole.DM_INBOX)),
    PRIVATE(MyRelayList.PRIVATE_HOME, listOf(RelayRole.PRIVATE_HOME)),
    BLOSSOM(null, emptyList()),
    ;

    /** The relay this list gets from [addresses], or null for [BLOSSOM]. */
    fun relay(addresses: PersonalServerAddresses): NormalizedRelayUrl? =
        when (this) {
            HOME, INBOX -> addresses.inbox
            DM -> addresses.dm
            PRIVATE -> addresses.private
            BLOSSOM -> null
        }
}

/** The lists a personal server is already in, read from what the lists hold now (no defaults). */
data class PersonalServerListState(
    val present: Set<PersonalServerList>,
) {
    val missing: Set<PersonalServerList> get() = PersonalServerList.entries.toSet() - present

    companion object {
        /**
         * Which lists hold [addresses], given each relay list's entries and the Blossom servers.
         * A Blossom server counts with or without a trailing slash.
         */
        fun of(
            addresses: PersonalServerAddresses,
            relaysIn: (MyRelayList) -> Collection<NormalizedRelayUrl>,
            blossomServers: Collection<String>,
        ): PersonalServerListState {
            val blossom = addresses.blossom.trimEnd('/')
            val present =
                PersonalServerList.entries.filterTo(mutableSetOf()) { list ->
                    val relayList = list.relayList
                    if (relayList == null) {
                        blossomServers.any { it.trim().trimEnd('/').equals(blossom, ignoreCase = true) }
                    } else {
                        list.relay(addresses) in relaysIn(relayList)
                    }
                }
            return PersonalServerListState(present)
        }
    }
}

fun Account.personalServerLists(addresses: PersonalServerAddresses): PersonalServerListState = PersonalServerListState.of(addresses, { relaysIn(it) }, blossomServers.flow.value)

/**
 * Adds [addresses] to [lists], through each list's own save, so the side effects match its settings
 * screen (republishing account events to a new outbox). Lists that already hold it are left alone.
 * Home and Inbox are one NIP-65 event, so they go out as one save: two saves back to back could
 * each start from the list before the other.
 */
suspend fun Account.addPersonalServerTo(
    addresses: PersonalServerAddresses,
    lists: Set<PersonalServerList>,
) {
    val nip65 = lists.filter { it.relayList?.isNip65() == true }
    if (nip65.isNotEmpty()) {
        var updated: List<AdvertisedRelayInfo> = nip65RelayList.getNIP65RelayList()?.relays() ?: emptyList()
        var changed = false
        nip65.forEach { list ->
            val type = if (list == PersonalServerList.HOME) AdvertisedRelayType.WRITE else AdvertisedRelayType.READ
            nip65WithRelay(updated, addresses.inbox, type)?.let {
                updated = it
                changed = true
            }
        }
        if (changed) sendNip65RelayList(updated)
    }

    lists.forEach { list ->
        val relayList = list.relayList
        val relay = list.relay(addresses)
        if (relayList != null && relay != null) {
            if (!relayList.isNip65()) addRelayTo(relayList, relay)
        } else {
            val current = blossomServers.flow.value
            if (PersonalServerList.BLOSSOM !in PersonalServerListState.of(addresses, { emptyList() }, current).present) {
                sendBlossomServersList(current + addresses.blossom)
            }
        }
    }
}
