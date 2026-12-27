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
import com.vitorpamplona.amethyst.commons.model.mediaServers.DEFAULT_MEDIA_SERVERS
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.model.nip65WithRelay
import com.vitorpamplona.amethyst.commons.model.nip65WithoutRelay
import com.vitorpamplona.amethyst.commons.model.relaysIn
import com.vitorpamplona.amethyst.commons.model.removeRelayFrom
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
                        blossomServers.any { sameServer(it, blossom) }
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
        // The server goes first: the lists read in order, and it is the one the user owns.
        if (changed) sendNip65RelayList(updated.sortedByDescending { it.relayUrl == addresses.inbox })
    }

    lists.forEach { list ->
        val relayList = list.relayList
        val relay = list.relay(addresses)
        if (relayList != null && relay != null) {
            if (!relayList.isNip65()) addRelayTo(relayList, relay, first = true)
        } else {
            val current = blossomServers.flow.value
            if (PersonalServerList.BLOSSOM !in PersonalServerListState.of(addresses, { emptyList() }, current).present) {
                sendBlossomServersList(listOf(addresses.blossom) + current)
            }
        }
    }
}

/**
 * Takes [addresses] out of [lists], the reverse of [addPersonalServerTo]: Home and Inbox as one
 * NIP-65 save (the other direction of a BOTH entry stays when only one goes), the others through
 * their own saves. Lists that don't hold it are left alone.
 */
suspend fun Account.removePersonalServerFrom(
    addresses: PersonalServerAddresses,
    lists: Set<PersonalServerList>,
) {
    val nip65 = lists.filter { it.relayList?.isNip65() == true }
    if (nip65.isNotEmpty()) {
        var updated: List<AdvertisedRelayInfo> = nip65RelayList.getNIP65RelayList()?.relays() ?: emptyList()
        var changed = false
        nip65.forEach { list ->
            val type = if (list == PersonalServerList.HOME) AdvertisedRelayType.WRITE else AdvertisedRelayType.READ
            nip65WithoutRelay(updated, addresses.inbox, type)?.let {
                updated = it
                changed = true
            }
        }
        // The server goes first: the lists read in order, and it is the one the user owns.
        if (changed) sendNip65RelayList(updated.sortedByDescending { it.relayUrl == addresses.inbox })
    }

    lists.forEach { list ->
        val relayList = list.relayList
        val relay = list.relay(addresses)
        if (relayList != null && relay != null) {
            if (!relayList.isNip65()) removeRelayFrom(relayList, relay)
        } else {
            val current = blossomServers.flow.value
            val kept = current.filterNot { sameServer(it, addresses.blossom) }
            if (kept.size != current.size) sendBlossomServersList(kept)
        }
    }
}

/** True when the Blossom URLs [a] and [b] name the same server, trailing slash or not. */
internal fun sameServer(
    a: String,
    b: String,
) = a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

/** This server's Blossom as an upload target. */
val PersonalServerAddresses.fileServer: ServerName get() = ServerName(host, blossom, ServerType.Blossom)

/**
 * What [joinPersonalServer] changed, so Undo puts back exactly that: the lists it added the server
 * to, and the default file server it replaced (null when it already was this server).
 */
data class PersonalServerJoin(
    val lists: Set<PersonalServerList>,
    val previousFileServer: ServerName?,
) {
    val changedAnything: Boolean get() = lists.isNotEmpty() || previousFileServer != null
}

/**
 * Puts a new server to use: adds it to every list that doesn't hold it yet and makes its Blossom
 * the default file server, so post media and encrypted DM files go there.
 */
suspend fun Account.joinPersonalServer(addresses: PersonalServerAddresses): PersonalServerJoin {
    val missing = personalServerLists(addresses).missing
    if (missing.isNotEmpty()) addPersonalServerTo(addresses, missing)
    val previous = settings.defaultFileServer
    val switch = !sameServer(previous.baseUrl, addresses.blossom)
    if (switch) settings.changeDefaultFileServer(addresses.fileServer)
    return PersonalServerJoin(missing, if (switch) previous else null)
}

/**
 * Takes the server out of [lists], and when it is still the default file server, puts back
 * [restoreFileServer], else the first other server in the user's Blossom list, else the app's
 * default: uploads never point at a server that is gone.
 */
suspend fun Account.leavePersonalServer(
    addresses: PersonalServerAddresses,
    lists: Set<PersonalServerList>,
    restoreFileServer: ServerName? = null,
) {
    if (lists.isNotEmpty()) removePersonalServerFrom(addresses, lists)
    if (sameServer(settings.defaultFileServer.baseUrl, addresses.blossom)) {
        val fallback =
            restoreFileServer
                ?: blossomServers.flow.value
                    .firstOrNull { !sameServer(it, addresses.blossom) }
                    ?.let { ServerName(blossomServers.host(it), it, ServerType.Blossom) }
                ?: DEFAULT_MEDIA_SERVERS[0]
        settings.changeDefaultFileServer(fallback)
    }
}

/**
 * Points everything that names the server at [from] to the one at [to]: each list that holds
 * [from] gets [to] instead, and the default file server follows when it was [from]'s. Lists that
 * don't hold [from] are left alone, so a move changes nothing the user didn't have.
 */
suspend fun Account.movePersonalServer(
    from: PersonalServerAddresses,
    to: PersonalServerAddresses,
): Set<PersonalServerList> {
    val lists = personalServerLists(from).present
    val missing = lists - personalServerLists(to).present
    if (missing.isNotEmpty()) addPersonalServerTo(to, missing)
    if (lists.isNotEmpty()) removePersonalServerFrom(from, lists)
    if (sameServer(settings.defaultFileServer.baseUrl, from.blossom)) settings.changeDefaultFileServer(to.fileServer)
    return lists
}

/** The account's side of a server for [PersonalServerHosting]: its lists and default file server. */
interface PersonalServerAccountLists {
    /** The lists that hold the server now. */
    fun holding(addresses: PersonalServerAddresses): Set<PersonalServerList>

    suspend fun join(addresses: PersonalServerAddresses): PersonalServerJoin

    suspend fun leave(
        addresses: PersonalServerAddresses,
        lists: Set<PersonalServerList>,
        restoreFileServer: ServerName?,
    )

    /** [Account.movePersonalServer]: what named [from] names [to] now. Returns the lists it changed. */
    suspend fun move(
        from: PersonalServerAddresses,
        to: PersonalServerAddresses,
    ): Set<PersonalServerList>

    /** No account to change: joins nothing. */
    object None : PersonalServerAccountLists {
        override suspend fun move(
            from: PersonalServerAddresses,
            to: PersonalServerAddresses,
        ) = emptySet<PersonalServerList>()

        override fun holding(addresses: PersonalServerAddresses) = emptySet<PersonalServerList>()

        override suspend fun join(addresses: PersonalServerAddresses) = PersonalServerJoin(emptySet(), null)

        override suspend fun leave(
            addresses: PersonalServerAddresses,
            lists: Set<PersonalServerList>,
            restoreFileServer: ServerName?,
        ) {}
    }
}

class AccountPersonalServerLists(
    private val account: Account,
) : PersonalServerAccountLists {
    override fun holding(addresses: PersonalServerAddresses) = account.personalServerLists(addresses).present

    override suspend fun join(addresses: PersonalServerAddresses) = account.joinPersonalServer(addresses)

    override suspend fun leave(
        addresses: PersonalServerAddresses,
        lists: Set<PersonalServerList>,
        restoreFileServer: ServerName?,
    ) = account.leavePersonalServer(addresses, lists, restoreFileServer)

    override suspend fun move(
        from: PersonalServerAddresses,
        to: PersonalServerAddresses,
    ) = account.movePersonalServer(from, to)
}
