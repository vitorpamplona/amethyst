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
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotPushCoordinator
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** Why this device cannot require post-quantum identities in a group, for the UI to word. */
enum class PqActivationBlock {
    NOT_ADMIN,
    ALREADY_REQUIRED,
    NO_OWN_KEY,
    MEMBERS_WITHOUT_KEY,
    OTHER,
}

/** One member's post-quantum key as group info shows it. */
data class PqMemberRow(
    val account: HexKey,
    /** The fingerprint (SHA-256 of the key) the member's leaf proves, null for none. */
    val pqPubKeyHash: HexKey?,
    val isMe: Boolean,
    /** The key differs from the one pinned here, or vanished: the user should check with them. */
    val needsAttention: Boolean,
    /** The user confirmed this key after it changed. */
    val confirmed: Boolean,
)

/** A group's post-quantum standing as group info and the chat banner show it. */
data class GroupPqState(
    /** The group requires `0x8011`: every member proves a post-quantum account key. */
    val required: Boolean,
    /** The group still requires the classical `0x8009` proof as well. */
    val classicalRequired: Boolean,
    val members: List<PqMemberRow>,
    /** Null when this device can require post-quantum identities now. */
    val block: PqActivationBlock?,
    /** Members whose leaves carry no post-quantum key yet, when that is the block. */
    val membersWithoutKey: List<HexKey>,
    /** The open alerts of this group, newest last. */
    val alerts: List<PeerPqKeyPins.Alert>,
    /** Members here still receive push notifications through push v1, which `0x8011` turns off. */
    val pushV1InUse: Boolean,
    /** This device's account is an admin of the group. */
    val isAdmin: Boolean,
)

/** A group action that failed. */
enum class GroupPqFailure {
    REQUIRE,
}

/**
 * One group's post-quantum identity: what it requires, each member's key against the pins, the
 * key alerts raised here, and the admin's "require post-quantum identities" action.
 */
class MarmotGroupPqViewModel(
    private val manager: MarmotManager?,
    private val push: MarmotPushCoordinator?,
    private val groupId: HexKey,
    private val changes: Flow<HexKey>,
) : ViewModel() {
    constructor(account: Account, groupId: HexKey) : this(
        account.marmotManager,
        account.marmotPushCoordinator,
        groupId,
        account.marmotGroupList.groupListChanges,
    )

    private val _state = MutableStateFlow<GroupPqState?>(null)
    val state: StateFlow<GroupPqState?> = _state.asStateFlow()

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    private val _failure = MutableStateFlow<GroupPqFailure?>(null)
    val failure: StateFlow<GroupPqFailure?> = _failure.asStateFlow()

    init {
        val alertChanges: Flow<Any> = manager?.peerPqKeyPins?.alerts ?: emptyFlow()
        viewModelScope.launch(Dispatchers.IO) {
            refresh()
            merge(changes.filter { it == groupId || it.isEmpty() }, alertChanges).collect { refresh() }
        }
    }

    suspend fun refresh() {
        val m = manager ?: return
        try {
            _state.value = compute(m)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not read the group's post-quantum state", e)
        }
    }

    private suspend fun compute(m: MarmotManager): GroupPqState? {
        val status = m.pqGroupStatus(groupId) ?: return null
        val me = m.signer.pubKey
        val members =
            status.members
                .distinctBy { it.account }
                .map {
                    PqMemberRow(
                        account = it.account,
                        pqPubKeyHash = it.pqPubKeyHash,
                        isMe = it.account == me,
                        needsAttention = it.alerts.isNotEmpty() || !it.matchesPin,
                        confirmed = it.pin?.confirmed == true,
                    )
                }
        val block =
            when {
                status.required.v3 -> PqActivationBlock.ALREADY_REQUIRED
                !status.isAdmin -> PqActivationBlock.NOT_ADMIN
                m.pqIdentity == null -> PqActivationBlock.NO_OWN_KEY
                status.activationBlockers.isNotEmpty() -> PqActivationBlock.MEMBERS_WITHOUT_KEY
                m.pqActivationBlocker(groupId) != null -> PqActivationBlock.OTHER
                else -> null
            }
        val pushV1 = !status.required.v3 && push?.activeRecords(groupId)?.isNotEmpty() == true
        return GroupPqState(
            required = status.required.v3,
            classicalRequired = status.required.v2,
            members = members,
            block = block,
            membersWithoutKey = status.activationBlockers,
            alerts = m.peerPqKeyPins?.alertsFor(groupId).orEmpty(),
            pushV1InUse = pushV1,
            isAdmin = status.isAdmin,
        )
    }

    /** Requires `0x8011` in the group (admin only); [dropClassical] also stops requiring `0x8009` once it is. */
    fun requirePostQuantum(dropClassical: Boolean = false) {
        val m = manager ?: return
        if (_working.value) return
        _working.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                m.requirePostQuantumIdentity(groupId, dropV2 = dropClassical)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not require post-quantum identities in ${groupId.take(8)}…", e)
                _failure.value = GroupPqFailure.REQUIRE
            } finally {
                _working.value = false
                refresh()
            }
        }
    }

    fun clearFailure() {
        _failure.value = null
    }

    class Factory(
        val account: Account,
        val groupId: HexKey,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: KClass<T>,
            extras: CreationExtras,
        ): T = MarmotGroupPqViewModel(account, groupId) as T
    }

    companion object {
        private const val TAG = "MarmotGroupPqViewModel"
    }
}
