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
package com.vitorpamplona.amethyst.commons.muteSets

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.anyNotNullEvent
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The detail of someone's mute set at [pubKeyHex] and [dTag]: the set as the cache holds it, and
 * Subscribe or Unsubscribe in one tap.
 *
 * The set is read from its addressable note, not from the subscribed sets, so a set the account
 * does not subscribe to shows too; the screen asks relays for that note while it is open. A set
 * that has not arrived, or that its curator deleted while the screen is open, is null in [detail].
 */
@Stable
class MuteSetDetailViewModel(
    private val account: Account,
    val pubKeyHex: HexKey,
    val dTag: String,
    launchSigner: SignerLauncher,
) : ViewModel() {
    constructor(accountViewModel: BaseAccountViewModel, pubKeyHex: HexKey, dTag: String) :
        this(accountViewModel.account, pubKeyHex, dTag, accountViewModel.signerLauncher())

    val address: Address = MuteSetEvent.createAddress(pubKeyHex, dTag)

    private val subscription = MuteSetSubscriptionToggle(account, address, launchSigner)

    val isSwitching: Boolean get() = subscription.isSwitching

    // Replaced when the cache holds a different note at the address: a curator's deletion takes
    // the address's note out of the cache but leaves it holding the deleted version, and a version
    // newer than the deletion lands in a new note. SubscribedMuteSetsState re-resolves its rows
    // the same way; if the cache ever clears a deleted address's note in place, both can go.
    private val currentNote = MutableStateFlow(account.cache.getOrCreateAddressableNote(address))

    /** The set's addressable note in the cache: what the screen asks relays for. */
    val note: StateFlow<AddressableNote> = currentNote.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val set: StateFlow<OwnedMuteSet?> =
        note
            .flatMapLatest { note ->
                note
                    .flow()
                    .metadata.stateFlow
                    .map { (it.note.event as? MuteSetEvent) }
                    .distinctUntilChanged { old, new -> old?.id == new?.id }
                    .map { it?.let(OwnedMuteSet::of) }
            }.flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.Eagerly, (note.value.event as? MuteSetEvent)?.let(OwnedMuteSet::of))

    /** The set and the account's subscription to it, or null while the set is not in the cache. */
    val detail: StateFlow<MuteSetDetail?> =
        combine(set, account.subscribedMuteSetsList.flow, account.subscribedMuteSets.flow, ::toDetail)
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                toDetail(set.value, account.subscribedMuteSetsList.flow.value, account.subscribedMuteSets.flow.value),
            )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // The bundles replay nothing: once both are subscribed, look again, so a deletion or a
            // new version that landed between reading the note above and subscribing is not missed.
            merge(
                account.cache.live.newEventBundles
                    .onSubscription { resolveAgainIfMoved() },
                account.cache.live.deletedEventBundles
                    .onSubscription { resolveAgainIfMoved() },
            ).collect(::resolveAgainIfMoved)
        }
    }

    private fun resolveAgainIfMoved(notes: Set<Note>) {
        if (notes.anyNotNullEvent { it.pubKey == pubKeyHex && (it is MuteSetEvent || it is DeletionRequestEvent) }) resolveAgainIfMoved()
    }

    private fun resolveAgainIfMoved() {
        if (account.cache.getAddressableNoteIfExists(address) !== currentNote.value) {
            currentNote.value = account.cache.getOrCreateAddressableNote(address)
        }
    }

    private fun toDetail(
        set: OwnedMuteSet?,
        subscriptions: List<AddressBookmark>,
        rows: List<SubscribedMuteSet>,
    ): MuteSetDetail? {
        set ?: return null
        val subscribed = subscription.holds(subscriptions)
        return MuteSetDetail(
            set = set,
            isSubscribed = subscribed,
            isOverLimit = subscribed && rows.firstOrNull { it.address == address }?.state == SubscribedMuteSet.State.OverLimit,
        )
    }

    /** Subscribe or Unsubscribe. Subscribing passes the relay the set was seen on as the hint. */
    fun setSubscribed(subscribed: Boolean) = subscription.setSubscribed(subscribed) { currentNote.value.relayHintUrl() }
}

/** What the detail screen shows of a set that is in the cache. */
@Immutable
data class MuteSetDetail(
    val set: OwnedMuteSet,
    /** Whether the subscription list holds the set: what the button and the status line show. */
    val isSubscribed: Boolean,
    /** Subscribed, but the total word limit was reached at this set or one before it: none of its words apply. */
    val isOverLimit: Boolean,
) {
    /** How many of the set's words would hide posts, after [MuteSetWordRules.wordsThatApply]. */
    val wordsThatApply: Int by lazy(LazyThreadSafetyMode.PUBLICATION) { MuteSetWordRules.wordsThatApply(set.words).size }

    /** More words than [MuteSetWordRules.MAX_WORDS_PER_SET]: only the first ones apply. */
    val isTooLong: Boolean get() = set.words.size > MuteSetWordRules.MAX_WORDS_PER_SET
}
