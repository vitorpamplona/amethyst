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

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The editor of one of the account's own mute sets, [identifier]: its words, one add or remove at a
 * time (each publishes at once), "Hide these for me too" (a subscription to the set), and deleting
 * it. What it shows comes from the account's flows, never from a guess, so a write that fails
 * leaves the screen as it was.
 */
@Stable
class MuteSetEditorViewModel(
    private val account: Account,
    val identifier: String,
    private val launchSigner: SignerLauncher,
) : ViewModel() {
    constructor(accountViewModel: BaseAccountViewModel, identifier: String) :
        this(accountViewModel.account, identifier, accountViewModel.signerLauncher())

    val address: Address = MuteSetEvent.createAddress(account.signer.pubKey, identifier)

    /** The set as its latest version says, or null when it is not in the cache (deleted elsewhere, or not loaded yet). */
    val set: StateFlow<OwnedMuteSet?> =
        account.ownedMuteSets.flow
            .map(::find)
            .stateIn(viewModelScope, SharingStarted.Eagerly, find(account.ownedMuteSets.flow.value))

    /** Whether the subscription list holds the set: what "Hide these for me too" shows. */
    val isSubscribed: StateFlow<Boolean> =
        account.subscribedMuteSetsList.flow
            .map(::holdsSet)
            .stateIn(viewModelScope, SharingStarted.Eagerly, holdsSet(account.subscribedMuteSetsList.flow.value))

    var wordToAdd by mutableStateOf("")
        private set

    /** Why the last add was refused; it goes when the text changes. */
    var refusal by mutableStateOf<MuteSetWordCheck.Refused?>(null)
        private set

    var isAdding by mutableStateOf(false)
        private set

    var isSwitching by mutableStateOf(false)
        private set

    var isDeleting by mutableStateOf(false)
        private set

    val canAdd by derivedStateOf { wordToAdd.isNotBlank() && !isAdding }

    private fun find(sets: List<OwnedMuteSet>) = sets.firstOrNull { it.identifier == identifier }

    private fun holdsSet(subscriptions: List<AddressBookmark>) = subscriptions.any { it.address == address }

    fun onWordToAddChange(text: String) {
        if (text == wordToAdd) return
        wordToAdd = text
        refusal = null
    }

    /** Adds [wordToAdd]: the (+) button and the keyboard's action. One add runs at a time. */
    fun addWord() {
        if (!canAdd) return
        isAdding = true
        launchSigner {
            try {
                addWordNow()
            } finally {
                isAdding = false
            }
        }
    }

    /**
     * Adds [wordToAdd] as [MuteSetWordRules] cleans it. On success the field empties; on a refusal
     * it keeps its text and [refusal] says why. Either is skipped if the user has typed something
     * else meanwhile.
     */
    suspend fun addWordNow() {
        val word = wordToAdd
        when (val result = account.addWordToMuteSet(identifier, word)) {
            is MuteSetEditResult.Signed -> if (wordToAdd == word) wordToAdd = ""
            is MuteSetEditResult.WordRefused -> if (wordToAdd == word) refusal = result.reason
            else -> Unit
        }
    }

    /** Removes [word] exactly as the set holds it, so a word another client wrote with capitals goes too. */
    fun removeWord(word: String) {
        launchSigner { account.removeWordFromMuteSet(identifier, word) }
    }

    /** "Hide these for me too": subscribes to the set, or unsubscribes. The switch follows [isSubscribed]. */
    fun setSubscribed(subscribed: Boolean) {
        if (isSwitching) return
        isSwitching = true
        launchSigner {
            try {
                setSubscribedNow(subscribed).throwIfFailed()
            } finally {
                isSwitching = false
            }
        }
    }

    /** With the relay hint a new set's subscription gets, so turning the switch back on writes the same entry. */
    suspend fun setSubscribedNow(subscribed: Boolean): MuteSetSubscriptionResult =
        if (subscribed) {
            account.subscribeToMuteSet(address, account.userProfile().bestRelayHint())
        } else {
            account.unsubscribeFromMuteSet(address)
        }

    /** Deletes the set, then leaves through [onDeleted]. See [deleteNow]. */
    fun delete(onDeleted: () -> Unit) {
        if (isDeleting) return
        isDeleting = true
        launchSigner {
            try {
                deleteNow(onDeleted)
            } finally {
                isDeleting = false
            }
        }
    }

    /**
     * Publishes the set's deletion and, when the account subscribes to it, drops the subscription
     * too. [onDeleted] runs once the deletion is out, before an unsubscribe that failed is
     * reported: the set is gone either way, and the hub shows the leftover subscription as an
     * unavailable row the user can remove.
     */
    suspend fun deleteNow(onDeleted: () -> Unit) {
        if (account.deleteMuteSet(identifier) !is MuteSetEditResult.Signed) return
        val unsubscribed = if (holdsSet(account.subscribedMuteSetsList.flow.value)) account.unsubscribeFromMuteSet(address) else null
        onDeleted()
        unsubscribed?.throwIfFailed()
    }
}
