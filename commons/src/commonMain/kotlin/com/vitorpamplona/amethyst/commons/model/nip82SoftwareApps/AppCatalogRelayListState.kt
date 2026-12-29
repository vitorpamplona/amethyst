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
package com.vitorpamplona.amethyst.commons.model.nip82SoftwareApps

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.softwareapps.ZAPSTORE_APP_RELAY
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.AppCatalogRelayListEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.catalogRelays
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEventCache
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The account's app catalog relays (NIP-82 kind 10067): where the Apps screens ask for software.
 * Zapstore's relay stands in only while the user has no list. Once one exists it is the whole
 * answer, so an empty list, or one with no relay to read from, asks no catalog.
 */
class AppCatalogRelayListState(
    val signer: NostrSigner,
    val cache: LocalCache,
    val scope: CoroutineScope,
    val settings: AccountSettings,
) {
    private val privateLists = PrivateTagArrayEventCache<AppCatalogRelayListEvent>(signer)

    // Creates a long-term reference for this note so that the GC doesn't collect the note itself
    val listNote = cache.getOrCreateAddressableNote(AppCatalogRelayListEvent.createAddress(signer.pubKey))

    /** The newest list: the cached event, or the copy saved on disk before the relays answer. */
    fun getList(): AppCatalogRelayListEvent? = listNote.event as? AppCatalogRelayListEvent ?: settings.backupAppCatalogRelayList

    private suspend fun listed(): List<AdvertisedRelayInfo>? = getList()?.let { privateLists.mergeTagList(it).catalogRelays() }

    /** What the event's public tags and any already decrypted private ones hold; never asks the signer. */
    private fun listedPrecached(): List<AdvertisedRelayInfo>? = getList()?.let { privateLists.mergeTagListPrecached(it).catalogRelays() }

    private fun List<AdvertisedRelayInfo>?.readable(): Set<NormalizedRelayUrl> = this?.filter { it.type.isRead() }?.mapTo(LinkedHashSet()) { it.relayUrl } ?: DEFAULT_APP_CATALOG_RELAYS

    private fun List<AdvertisedRelayInfo>?.all(): Set<NormalizedRelayUrl> = this?.mapTo(LinkedHashSet()) { it.relayUrl } ?: emptySet()

    /** The user's list, or null when there is none. One flow, so a remote signer is asked once to decrypt it. */
    private val list: StateFlow<List<AdvertisedRelayInfo>?> =
        listNote
            .flow()
            .metadata.stateFlow
            .map { listed() }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, listedPrecached())

    /** The relays to fetch software from. */
    val flow: StateFlow<Set<NormalizedRelayUrl>> =
        list
            .map { it.readable() }
            .stateIn(scope, SharingStarted.Eagerly, list.value.readable())

    /** Every relay of the user's own list, whatever its marker; empty when there is none. */
    val flowNoDefaults: StateFlow<Set<NormalizedRelayUrl>> =
        list
            .map { it.all() }
            .stateIn(scope, SharingStarted.Eagerly, list.value.all())

    /** Every relay of the user's own list, decrypted now; throws when the signer can't read it. */
    suspend fun listedRelays(): List<NormalizedRelayUrl> {
        val event = getList() ?: return emptyList()
        val privateTags = if (event.content.isBlank()) emptyArray() else privateLists.privateTags(event) ?: event.decrypt(signer)
        return (event.tags + privateTags).catalogRelays().map { it.relayUrl }.distinct()
    }

    /** The relays of the user's own list known without asking the signer: all of them once [isDecrypted]. */
    fun listedRelaysPrecached(): List<NormalizedRelayUrl> = listedPrecached().all().toList()

    fun isDecrypted(): Boolean = getList()?.let { it.content.isBlank() || privateLists.cachedPrivateTags(it) != null } ?: true

    /** The next version of the list, holding [relays]; see [nextAppCatalogRelayList]. */
    suspend fun saveRelayList(
        relays: List<NormalizedRelayUrl>,
        shown: Set<NormalizedRelayUrl>? = null,
    ): AppCatalogRelayListEvent = nextAppCatalogRelayList(getList(), relays, signer, shown)

    init {
        settings.backupAppCatalogRelayList?.let { saved ->
            scope.launch(Dispatchers.IO) { cache.justConsumeMyOwnEvent(saved) }
        }

        scope.launch(Dispatchers.IO) {
            listNote.flow().metadata.stateFlow.collect {
                (it.note.event as? AppCatalogRelayListEvent)?.let(settings::updateAppCatalogRelayList)
            }
        }
    }
}

/** Where apps are looked for until the user has a list of their own. */
val DEFAULT_APP_CATALOG_RELAYS: Set<NormalizedRelayUrl> = setOf(ZAPSTORE_APP_RELAY)

/**
 * Signs the version after [current] with [relays], in this order. A relay already listed keeps its
 * marker and stays private if it was; a new one is public, for reading and writing. Throws when
 * [signer] can't read [current]'s private relays, rather than dropping or publishing them.
 *
 * [shown] is what the user was looking at when they edited: a private relay that wasn't in it, since
 * a slow signer had not decrypted it yet, stays instead of counting as removed. Null means all of it.
 */
suspend fun nextAppCatalogRelayList(
    current: AppCatalogRelayListEvent?,
    relays: List<NormalizedRelayUrl>,
    signer: NostrSigner,
    shown: Set<NormalizedRelayUrl>? = null,
): AppCatalogRelayListEvent {
    if (current == null) return AppCatalogRelayListEvent.create(relays.distinct().map(::readAndWrite), signer = signer)

    val public = current.publicRelays().associateBy { it.relayUrl }
    val private = current.decrypt(signer).catalogRelays().associateBy { it.relayUrl }
    val (stayPrivate, isPublic) = relays.distinct().partition { it in private && it !in public }
    val unseen = if (shown == null) emptyList() else private.values.filter { it.relayUrl !in shown && it.relayUrl !in relays && it.relayUrl !in public }

    return AppCatalogRelayListEvent.updateRelayList(
        earlierVersion = current,
        publicRelays = isPublic.map { public[it] ?: readAndWrite(it) },
        privateRelays = stayPrivate.map { private.getValue(it) } + unseen,
        signer = signer,
    )
}

private fun readAndWrite(relay: NormalizedRelayUrl) = AdvertisedRelayInfo(relay, AdvertisedRelayType.BOTH)
