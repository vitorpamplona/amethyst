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
package com.vitorpamplona.amethyst.commons.marmot.pq

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.onMarmotHeldWelcomesRetried
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** A post-quantum identity action that failed, for a notice the UI words. */
enum class PqActionFailure {
    LOAD,
    CONFIRM,
    DISMISS,
}

/**
 * The account's post-quantum identity (`account-identity-proof-v3.md`) and the peer keys this
 * device pinned: the own key's fingerprint and state, the alerts raised when a peer's key changed
 * or vanished, and the invites held until the user confirms such a change.
 *
 * [status] is null when this account carries no post-quantum identity at all (a read-only login,
 * or a front end without a key store).
 */
class MarmotPqIdentityViewModel(
    private val account: Account?,
    private val manager: MarmotManager?,
) : ViewModel() {
    constructor(account: Account) : this(account, account.marmotManager)

    private val identity: AccountPqIdentity? = manager?.pqIdentity
    private val pinStore: PeerPqKeyPins? = manager?.peerPqKeyPins

    val status: StateFlow<AccountPqIdentity.Status>? = identity?.status

    val alerts: StateFlow<List<PeerPqKeyPins.Alert>> = pinStore?.alerts ?: MutableStateFlow(emptyList<PeerPqKeyPins.Alert>()).asStateFlow()

    val pins: StateFlow<Map<HexKey, PeerPqKeyPins.Pin>> = pinStore?.pins ?: MutableStateFlow(emptyMap<HexKey, PeerPqKeyPins.Pin>()).asStateFlow()

    /** Invites whose tree shows a member with another key than the pinned one. */
    val heldInvites: StateFlow<Set<HexKey>> = manager?.heldWelcomeGroupIds ?: MutableStateFlow(emptySet<HexKey>()).asStateFlow()

    private val _failure = MutableStateFlow<PqActionFailure?>(null)
    val failure: StateFlow<PqActionFailure?> = _failure.asStateFlow()

    init {
        if (identity?.status?.value is AccountPqIdentity.Status.Unknown) load()
    }

    /** Loads (or, when the store confirms it is absent, generates) the key, so the screen can show it. */
    fun load() {
        val id = identity ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                id.keyPair()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // The status already says why; the notice only reports the retry failed.
                Log.w(TAG, "could not load the post-quantum key", e)
                _failure.value = PqActionFailure.LOAD
            }
        }
    }

    /** "I checked with them": pin the key [alert] shows and join any invite it held. */
    fun confirm(alert: PeerPqKeyPins.Alert) = confirm(alert.account, alert.observedHash)

    fun confirm(
        peer: HexKey,
        observedHash: HexKey?,
    ) {
        val m = manager ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val joined = m.confirmPeerPqKey(peer, observedHash)
                account?.let { onMarmotHeldWelcomesRetried(it, joined) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not confirm a post-quantum key", e)
                _failure.value = PqActionFailure.CONFIRM
            }
        }
    }

    /** Hide [alert] and keep the pinned key. */
    fun dismiss(alert: PeerPqKeyPins.Alert) {
        val pins = pinStore ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                pins.dismiss(alert)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not dismiss a post-quantum key alert", e)
                _failure.value = PqActionFailure.DISMISS
            }
        }
    }

    fun clearFailure() {
        _failure.value = null
    }

    class Factory(
        val account: Account,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: KClass<T>,
            extras: CreationExtras,
        ): T = MarmotPqIdentityViewModel(account) as T
    }

    companion object {
        private const val TAG = "MarmotPqIdentityViewModel"
    }
}
