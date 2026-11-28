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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.subscribedMuteSetsSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/**
 * The account's subscription list ([SubscribedMuteSetsListEvent.KIND]): the mute sets
 * ([MuteSetEvent.KIND]), anyone's, whose words the account applies on top of its own.
 *
 * Kept apart from the kind 10000 mute list: subscribing and unsubscribing rewrite only this list.
 * This client writes private entries only, and reads public ones when another client wrote them.
 *
 * Each edit builds the next version, signs it and returns it; sending is the caller's job
 * (`Account.subscribeToMuteSet` and `Account.unsubscribeFromMuteSet`).
 */
class SubscribedMuteSetsListState(
    val signer: NostrSigner,
    val cache: EventCache,
    val decryptionCache: SubscribedMuteSetsListDecryptionCache,
    val scope: CoroutineScope,
) {
    // Creates a long-term reference for this note so that the GC doesn't collect the note itself
    val subscribedMuteSetsListNote = cache.getOrCreateAddressableNote(getSubscribedMuteSetsListAddress())

    fun getSubscribedMuteSetsListAddress() = SubscribedMuteSetsListEvent.createAddress(signer.pubKey)

    fun getSubscribedMuteSetsListFlow(): StateFlow<NoteState> = subscribedMuteSetsListNote.flow().metadata.stateFlow

    fun getSubscribedMuteSetsList(): SubscribedMuteSetsListEvent? = subscribedMuteSetsListNote.event as? SubscribedMuteSetsListEvent

    private suspend fun subscribedMuteSets(note: Note): List<AddressBookmark> {
        val event = note.event as? SubscribedMuteSetsListEvent ?: return emptyList()
        return decryptionCache.subscribedMuteSets(event)
    }

    /**
     * The subscribed sets, in order: public entries in tag order, then private ones, one entry per
     * address. Only the public ones while the private part cannot be decrypted.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val flow: StateFlow<List<AddressBookmark>> =
        getSubscribedMuteSetsListFlow()
            .transformLatest { noteState ->
                emit(subscribedMuteSets(noteState.note))
            }.onStart {
                emit(subscribedMuteSets(subscribedMuteSetsListNote))
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    /**
     * The next version of the list with a private entry for [address], or a new list holding only
     * that entry. Already subscribed (publicly or privately) signs nothing. A set whose event is not
     * in the cache can be subscribed to.
     */
    suspend fun subscribe(
        address: Address,
        relayHint: NormalizedRelayUrl?,
    ): MuteSetSubscriptionResult {
        require(address.kind == MuteSetEvent.KIND) { "Not a mute set: $address" }
        return signOrFail {
            val list = getSubscribedMuteSetsList()
            val muteSet = AddressBookmark(address, relayHint)
            when {
                list == null -> MuteSetSubscriptionResult.Signed(SubscribedMuteSetsListEvent.create(muteSet, isPrivate = true, signer = signer))
                address in subscribedAddresses(list) -> MuteSetSubscriptionResult.AlreadySubscribed
                else -> MuteSetSubscriptionResult.Signed(SubscribedMuteSetsListEvent.add(list, muteSet, isPrivate = true, signer = signer))
            }
        }
    }

    /** The next version of the list without any entry for [address]. Not subscribed signs nothing. */
    suspend fun unsubscribe(address: Address): MuteSetSubscriptionResult =
        signOrFail {
            val list = getSubscribedMuteSetsList()
            if (list == null || address !in subscribedAddresses(list)) {
                MuteSetSubscriptionResult.NotSubscribed
            } else {
                MuteSetSubscriptionResult.Signed(SubscribedMuteSetsListEvent.remove(list, address, signer))
            }
        }

    /** Every subscribed address, public and private; throws when the private part cannot be read. */
    private suspend fun subscribedAddresses(list: SubscribedMuteSetsListEvent): Set<Address> = list.tags.subscribedMuteSetsSet() + decryptionCache.privateTagsOrThrow(list).subscribedMuteSetsSet()

    // A refusal or a timeout from a NIP-46 or NIP-55 signer, while decrypting the list or signing
    // the next version, reaches the caller as a result: nothing was signed, so nothing is sent.
    private inline fun signOrFail(edit: () -> MuteSetSubscriptionResult): MuteSetSubscriptionResult =
        try {
            edit()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            MuteSetSubscriptionResult.Failed(e)
        }
}

/** What an edit of the subscription list produced. */
sealed interface MuteSetSubscriptionResult {
    /** The next version of the list, signed and ready to send. */
    data class Signed(
        val event: SubscribedMuteSetsListEvent,
    ) : MuteSetSubscriptionResult

    /** The list already holds the set; nothing was signed. */
    data object AlreadySubscribed : MuteSetSubscriptionResult

    /** The list does not hold the set; nothing was signed. */
    data object NotSubscribed : MuteSetSubscriptionResult

    /**
     * The signer could not decrypt the list or sign the next version ([cause] is its exception:
     * a refusal, a timeout, a read-only account); nothing was signed.
     */
    data class Failed(
        val cause: Exception,
    ) : MuteSetSubscriptionResult
}
