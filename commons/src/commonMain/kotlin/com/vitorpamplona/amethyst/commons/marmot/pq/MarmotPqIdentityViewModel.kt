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
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPostQuantumSuite
import com.vitorpamplona.amethyst.commons.model.marmot.devices.AccountPqKeyShare
import com.vitorpamplona.amethyst.commons.model.onMarmotHeldWelcomesRetried
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** A post-quantum identity action that failed, for a notice the UI words. */
enum class PqActionFailure {
    LOAD,
    CONFIRM,
    DISMISS,

    /** The post-quantum suite setting could not be saved or applied. */
    SUITE,
}

/**
 * Where this device's post-quantum account key came from, in its device group (kind 478,
 * `account-identity-proof-v3.md` "Account seed transfer"): what the identity screen says under the
 * fingerprint.
 */
sealed interface PqKeyShareState {
    /** This device is in no device group: its key is its own. */
    data object NoDeviceGroup : PqKeyShareState

    /** The device group is classical (`0x0001`): no key travels between devices, each keeps its own. */
    data object ClassicalDeviceGroup : PqKeyShareState

    /** This device founded the device group: its key is the account's, and it shares it with the devices it links. */
    data object Founder : PqKeyShareState

    /** This device runs the key of the device that linked it, [linkerLabel] (null once that device left). */
    data class Shared(
        val linkerLabel: String?,
    ) : PqKeyShareState

    /** Waiting for [linkerLabel] to send the account's key; private KeyPackages are held back until [holdUntil]. */
    data class Waiting(
        val linkerLabel: String?,
        val holdUntil: Long?,
    ) : PqKeyShareState

    /** The device that linked this one left before it shared the key: this device keeps its own. */
    data object LinkerGone : PqKeyShareState

    companion object {
        fun of(share: AccountPqKeyShare?): PqKeyShareState =
            when {
                share == null -> NoDeviceGroup
                !share.postQuantum -> ClassicalDeviceGroup
                share.linkerSlot == null -> Founder
                share.sharedByLinker -> Shared(share.linkerLabel)
                !share.linkerPresent -> LinkerGone
                else -> Waiting(share.linkerLabel, share.holdUntil)
            }
    }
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

    /** Where this device's key came from in its device group; [PqKeyShareState.NoDeviceGroup] without one. */
    val keyShare: StateFlow<PqKeyShareState> =
        account?.marmotDevices?.state?.let { devices ->
            devices
                .map { PqKeyShareState.of(it.pqKeyShare) }
                .distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PqKeyShareState.of(devices.value.pqKeyShare))
        } ?: MutableStateFlow<PqKeyShareState>(PqKeyShareState.NoDeviceGroup).asStateFlow()

    private val _failure = MutableStateFlow<PqActionFailure?>(null)
    val failure: StateFlow<PqActionFailure?> = _failure.asStateFlow()

    /**
     * Whether the screen offers the post-quantum suite setting ([MarmotPostQuantumSuite]): an account
     * that can sign, with Marmot and a setting to change (none under a test's override).
     */
    val suiteSwitchAvailable: Boolean = account?.marmotPostQuantumSwitch != null && manager != null && account.isWriteable()

    private val _suiteOn = MutableStateFlow(manager?.let { MarmotPostQuantumSuite.isOn(it) } ?: false)

    /** Whether this account runs the post-quantum suite now. */
    val suiteOn: StateFlow<Boolean> = _suiteOn.asStateFlow()

    private val _suiteRefusal = MutableStateFlow<MarmotPostQuantumSuite.Refusal?>(null)

    /** Why the last change of the setting was refused, until the user dismisses it. */
    val suiteRefusal: StateFlow<MarmotPostQuantumSuite.Refusal?> = _suiteRefusal.asStateFlow()

    private val _suiteBusy = MutableStateFlow(false)

    /** A change is being saved and its KeyPackages published. */
    val suiteBusy: StateFlow<Boolean> = _suiteBusy.asStateFlow()

    /** The user turns the post-quantum suite [on] or off; refused or failed, the switch stays. */
    fun setPostQuantumSuite(on: Boolean) {
        val a = account ?: return
        if (!suiteSwitchAvailable || _suiteBusy.value) return
        _suiteBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            var changed = false
            try {
                val refusal = a.marmot.setMarmotPostQuantumSuite(on)
                _suiteRefusal.value = refusal
                changed = refusal == null
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not change the post-quantum suite", e)
                _failure.value = PqActionFailure.SUITE
            } finally {
                _suiteOn.value = a.marmot.isMarmotPostQuantumSuiteOn()
                _suiteBusy.value = false
            }
            // The KeyPackages follow (the slot deleted or filled); it waits on the relays, so the
            // switch shows the new value first. A failure here is retried on the next pass.
            if (changed) a.marmot.ensureMarmotKeyPackagePublished()
        }
    }

    fun clearSuiteRefusal() {
        _suiteRefusal.value = null
    }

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
