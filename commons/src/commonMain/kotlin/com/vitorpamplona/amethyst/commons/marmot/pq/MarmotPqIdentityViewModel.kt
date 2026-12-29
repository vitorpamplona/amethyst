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
import com.vitorpamplona.amethyst.commons.keystorage.PasswordPqSeedStore
import com.vitorpamplona.amethyst.commons.keystorage.PqSeedState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPostQuantumSuite
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPqIdentity
import com.vitorpamplona.amethyst.commons.model.marmot.devices.AccountPqKeyShare
import com.vitorpamplona.amethyst.commons.model.marmot.pqSeedState
import com.vitorpamplona.amethyst.commons.model.onMarmotHeldWelcomesRetried
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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

    /** The key could not be created, so none is used. */
    CREATE,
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
 * [status] is null while this account carries no post-quantum identity: a read-only login, or one
 * whose key this device does not keep ([seedState] says which).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MarmotPqIdentityViewModel(
    private val account: Account?,
    private val manager: MarmotManager?,
) : ViewModel() {
    constructor(account: Account) : this(account, account.marmotManager)

    // Null until the user creates the key, where a device waits for that ([create]).
    private val identity = MutableStateFlow(manager?.pqIdentity)
    private val pinStore: PeerPqKeyPins? get() = manager?.peerPqKeyPins
    private val passwordSeeds: PasswordPqSeedStore? = account?.marmotPqSeedStore as? PasswordPqSeedStore

    val status: StateFlow<AccountPqIdentity.Status?> = identity.flatMapLatest { it?.status ?: flowOf(null) }.stateIn(viewModelScope, SharingStarted.Eagerly, identity.value?.status?.value)

    val alerts: StateFlow<List<PeerPqKeyPins.Alert>> =
        identity
            .flatMapLatest { pinStore?.alerts ?: flowOf(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, pinStore?.alerts?.value ?: emptyList())

    val pins: StateFlow<Map<HexKey, PeerPqKeyPins.Pin>> =
        identity
            .flatMapLatest { pinStore?.pins ?: flowOf(emptyMap()) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, pinStore?.pins?.value ?: emptyMap())

    /** Whether this device keeps a seed for this account; null when the account can't have one here. */
    val seedState: StateFlow<PqSeedState?> = identity.map { account?.pqSeedState() }.stateIn(viewModelScope, SharingStarted.Eagerly, account?.pqSeedState())

    /** The key is here under a password that was not typed: [retry] asks for it. */
    val seedLocked: StateFlow<Boolean> =
        status
            .map { it is AccountPqIdentity.Status.Unavailable && passwordSeeds?.isLocked == true }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _creating = MutableStateFlow(false)

    /** The key is being created: the password asked for, the seed stored. */
    val creating: StateFlow<Boolean> = _creating.asStateFlow()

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
        if (identity.value?.status?.value is AccountPqIdentity.Status.Unknown) load()
    }

    /** Loads (or, when the store confirms it is absent, generates) the key, so the screen can show it. */
    fun load() {
        viewModelScope.launch(Dispatchers.IO) { loadNow() }
    }

    private suspend fun loadNow(): Boolean {
        val id = identity.value ?: return false
        return try {
            val _ = id.keyPair()
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // The status already says why; the notice only reports the retry failed.
            Log.w(TAG, "could not load the post-quantum key", e)
            if (!MarmotPqIdentity.isUsersChoice(e)) _failure.value = PqActionFailure.LOAD
            false
        }
    }

    /** The user tries again: a locked key asks for its password, and the KeyPackages held back meanwhile follow. */
    fun retry() {
        // The app's scope of the account, not the screen's: leaving must not drop the KeyPackages.
        (account?.scope ?: viewModelScope).launch(Dispatchers.IO) {
            if (passwordSeeds?.isLocked == true) passwordSeeds.askAgain()
            if (loadNow()) account?.marmot?.ensureMarmotKeyPackagePublished()
        }
    }

    /** The user creates this account's key on a device that waits for that ([PqSeedState.NOT_SET_UP]). */
    fun create() {
        val a = account ?: return
        if (_creating.value) return
        _creating.value = true
        a.scope.launch(Dispatchers.IO) {
            try {
                a.marmot.createMarmotPqIdentity()
                identity.value = manager?.pqIdentity
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not create the post-quantum key", e)
                if (!MarmotPqIdentity.isUsersChoice(e)) _failure.value = PqActionFailure.CREATE
                return@launch
            } finally {
                _creating.value = false
            }
            a.marmot.ensureMarmotKeyPackagePublished()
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
