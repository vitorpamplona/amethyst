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

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsSavedCopy
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache.Retry
import com.vitorpamplona.amethyst.commons.notices.MuteSetSubscriptionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.nip51Lists.replaceAll
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.subscribedMuteSetsSet
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The account's subscription list ([SubscribedMuteSetsListEvent.KIND]): the mute sets
 * ([MuteSetEvent.KIND]), anyone's, whose words the account applies on top of its own.
 *
 * Kept apart from the kind 10000 mute list: subscribing and unsubscribing rewrite only this list.
 * This client writes private entries only, and reads public ones when another client wrote them.
 *
 * Each edit builds the next version, signs it and returns it; sending is the caller's job
 * (`Account.subscribeToMuteSet` and `Account.unsubscribeFromMuteSet`).
 *
 * The [savedCopy] is restored into the cache at start, and the list falls back to it while the
 * cache has none, for the entries and for edits: an edit made before the list loads builds on the
 * saved one instead of starting a new list that would overwrite the real one. Each version the cache
 * gets is offered to the saved copy, whose backup guard decides whether it replaces the saved one.
 *
 * With neither (a new device, a fresh login, before the account-data request brings the list), an
 * edit asks the [finder] first. Only when a relay answers without a list does it start a new one;
 * when none answers it fails with [MuteSetSubscriptionNotice.ListNotLoaded] and signs nothing.
 */
class SubscribedMuteSetsListState(
    private val signer: NostrSigner,
    cache: EventCache,
    private val decryptionCache: SubscribedMuteSetsListDecryptionCache,
    scope: CoroutineScope,
    private val savedCopy: SubscribedMuteSetsSavedCopy,
    private val finder: SubscribedMuteSetsListFinder,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    // Creates a long-term reference for this note so that the GC doesn't collect the note itself
    val subscribedMuteSetsListNote = cache.getOrCreateAddressableNote(SubscribedMuteSetsListEvent.createAddress(signer.pubKey))

    fun getSubscribedMuteSetsList(): SubscribedMuteSetsListEvent? = subscribedMuteSetsListNote.event as? SubscribedMuteSetsListEvent

    /** The version this device knows: the cache's, else the saved one. */
    private fun knownList(): SubscribedMuteSetsListEvent? = getSubscribedMuteSetsList() ?: savedCopy.savedList()

    /**
     * The version an edit builds on: [knownList], else what the account's relays hold. Null only
     * when a relay answered without a list, so a new one is right. Throws when none answered.
     */
    private suspend fun listToEdit(): SubscribedMuteSetsListEvent? {
        knownList()?.let { return it }
        if (!finder.findIntoCache()) throw UserNoticeException(MuteSetSubscriptionNotice.ListNotLoaded)
        return getSubscribedMuteSetsList()
    }

    /**
     * The subscribed sets, in order: public entries in tag order, then private ones, one entry per
     * address. Only the public ones while the private part cannot be decrypted.
     *
     * After a failed decryption it is asked again, [FIRST_RETRY] later and twice as long each time
     * up to [MAX_RETRY], until it is read, the list changes (which starts over), or the signer's
     * answer will not change. A refusal by the user ends the retries for that version: they see at
     * most two prompts for it, the first read and one retry. A timeout or an app that needs the
     * foreground keeps being asked, with no cap, so a bunker away for an hour comes back. An edit
     * that reads the list ([SubscribedMuteSetsListDecryptionCache.reads]) brings the entries back.
     * Without this, an account whose entries are all private (all this client writes) would apply
     * no subscribed word until the list itself changed.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val flow: StateFlow<List<AddressBookmark>> =
        combine(subscribedMuteSetsListNote.flow().metadata.stateFlow, decryptionCache.reads) { _, _ -> }
            .transformLatest {
                val event = knownList() ?: return@transformLatest emit(emptyList())
                emit(decryptionCache.subscribedMuteSets(event))
                var inForeground = decryptionCache.waitsForForeground(event)
                var wait = FIRST_RETRY
                while (decryptionCache.mayRetry(event)) {
                    delay(wait)
                    wait = (wait * 2).coerceAtMost(MAX_RETRY)
                    if (inForeground && !signer.hasForegroundSupport()) continue
                    when (decryptionCache.retry(event)) {
                        Retry.Read -> emit(decryptionCache.subscribedMuteSets(event))
                        Retry.Later -> inForeground = false
                        Retry.InForeground -> inForeground = true
                        Retry.Stop -> Unit
                    }
                }
            }
            // AddressBookmark has no structural equals: without this, every tick of the list note
            // would re-resolve every subscribed set downstream.
            .distinctUntilChanged { old, new -> old.sameEntriesAs(new) }
            .flowOn(ioDispatcher)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    init {
        // Right away, not launched: one event, and an edit made just after start must find it.
        savedCopy.restoreList()
        scope.launch(ioDispatcher) {
            // The entries too: a retry that reads the list in full lets the saved sets follow it.
            merge(subscribedMuteSetsListNote.flow().metadata.stateFlow, flow)
                .collect { updateSavedCopy() }
        }
    }

    /**
     * Offers the cache's list to the saved copy (its backup guard decides whether it replaces the
     * saved one), then drops the saved sets the saved list no longer holds. Saved sets follow the
     * saved list, the version the guard accepted, and only when all of it was read: a list the
     * signer could not decrypt shows its public entries alone, and must not drop the rest.
     */
    internal suspend fun updateSavedCopy() {
        getSubscribedMuteSetsList()?.let(savedCopy::keepList)
        val saved = savedCopy.savedList() ?: return
        // The list the flow reads is decrypted there, on its retry schedule: asking here too would
        // prompt the signer again each time a relay delivers the same version.
        val entries =
            if (saved.id == knownList()?.id) {
                decryptionCache.cachedIfReadInFull(saved)
            } else {
                decryptionCache.subscribedMuteSetsIfReadInFull(saved)
            } ?: return
        savedCopy.listRead(entries.mapTo(HashSet()) { it.address })
    }

    /**
     * The next version of the list with a private entry for [address], or a new list holding only
     * that entry when the account's relays answered without one. Already subscribed (publicly or
     * privately) signs nothing. A set whose event is not in the cache can be subscribed to.
     */
    suspend fun subscribe(
        address: Address,
        relayHint: NormalizedRelayUrl?,
    ): MuteSetSubscriptionResult {
        require(address.kind == MuteSetEvent.KIND) { "Not a mute set: $address" }
        return signOrFail {
            val list = listToEdit()
            val muteSet = AddressBookmark(address, relayHint)
            if (list == null) return@signOrFail MuteSetSubscriptionResult.Signed(SubscribedMuteSetsListEvent.create(muteSet, isPrivate = true, signer = signer))

            val privateTags = decryptionCache.privateTagsOrThrow(list)
            if (address in list.subscribedAddresses(privateTags)) return@signOrFail MuteSetSubscriptionResult.AlreadySubscribed

            // What SubscribedMuteSetsListEvent.add does, on the tags already decrypted: with a
            // remote signer each decryption is a round trip or a prompt.
            val nextPrivateTags = privateTags.replaceAll(muteSet.toTagIdOnly(), muteSet.toTagArray())
            val next = SubscribedMuteSetsListEvent.resign(tags = list.tags, privateTags = nextPrivateTags, signer = signer, createdAt = TimeUtils.nextCreatedAt(list.createdAt))
            // Its private part is what was just encrypted: reading it back asks the signer nothing.
            decryptionCache.remember(next, nextPrivateTags)
            MuteSetSubscriptionResult.Signed(next)
        }
    }

    /** The next version of the list without any entry for [address]. Not subscribed signs nothing. */
    suspend fun unsubscribe(address: Address): MuteSetSubscriptionResult =
        signOrFail {
            val list = listToEdit() ?: return@signOrFail MuteSetSubscriptionResult.NotSubscribed
            val privateTags = decryptionCache.privateTagsOrThrow(list)
            if (address !in list.subscribedAddresses(privateTags)) return@signOrFail MuteSetSubscriptionResult.NotSubscribed

            // What SubscribedMuteSetsListEvent.remove does, on the tags already decrypted.
            val idOnly = AddressBookmark.assemble(address, null)
            val publicTags = list.tags.remove(idOnly)
            val createdAt = TimeUtils.nextCreatedAt(list.createdAt)
            MuteSetSubscriptionResult.Signed(
                if (list.content.isBlank()) {
                    SubscribedMuteSetsListEvent.resign(content = list.content, tags = publicTags, signer = signer, createdAt = createdAt)
                } else {
                    val nextPrivateTags = privateTags.remove(idOnly)
                    SubscribedMuteSetsListEvent.resign(tags = publicTags, privateTags = nextPrivateTags, signer = signer, createdAt = createdAt).also { decryptionCache.remember(it, nextPrivateTags) }
                },
            )
        }

    companion object {
        /** Near the ten seconds the decryption cache waits after a refusal or a timeout. */
        val FIRST_RETRY = 10.seconds

        /** A signer that keeps timing out is not asked more often than this. */
        val MAX_RETRY = 5.minutes
    }

    private fun List<AddressBookmark>.sameEntriesAs(other: List<AddressBookmark>) = size == other.size && indices.all { this[it].address == other[it].address && this[it].relayHint == other[it].relayHint }

    private fun SubscribedMuteSetsListEvent.subscribedAddresses(privateTags: TagArray): Set<Address> = tags.subscribedMuteSetsSet() + privateTags.subscribedMuteSetsSet()

    // A refusal or a timeout from a NIP-46 or NIP-55 signer, while decrypting the list or signing
    // the next version, or a list no relay could be asked for, reaches the caller as a result:
    // nothing was signed, so nothing is sent.
    private suspend inline fun signOrFail(edit: () -> MuteSetSubscriptionResult): MuteSetSubscriptionResult = runCatchingCancellable(edit).getOrElse { MuteSetSubscriptionResult.Failed(it) }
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
     * a refusal, a timeout, a read-only account), or the list is not known yet ([cause] is a
     * [UserNoticeException] with [MuteSetSubscriptionNotice.ListNotLoaded]); nothing was signed.
     */
    data class Failed(
        val cause: Throwable,
    ) : MuteSetSubscriptionResult
}

/**
 * Looks for the account's subscription list on its relays, for an edit made while this device has
 * no copy of it.
 */
fun interface SubscribedMuteSetsListFinder {
    /**
     * Asks the account's relays for its subscription list and puts the newest version they hold
     * into the cache. False when no relay answered, so whether the account has a list is unknown.
     */
    suspend fun findIntoCache(): Boolean
}
