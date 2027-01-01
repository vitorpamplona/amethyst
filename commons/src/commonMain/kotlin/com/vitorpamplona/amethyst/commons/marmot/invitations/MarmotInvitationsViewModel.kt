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
package com.vitorpamplona.amethyst.commons.marmot.invitations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.marmot.client.MarmotInvitation
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** An invitation action that failed, for a notice the UI words. */
enum class MarmotInvitationFailure {
    ACCEPT,
    DECLINE,
}

/**
 * The chats other accounts invited this account to, as the user answers them (`account-sync.md`
 * "Invitation decisions", White Noise's pending invitations): [pending] waits for Accept or
 * Decline, [invitations] also holds the accepted ones, whose [MarmotInvitation.acceptedOnOtherDevice]
 * says this account's other device answered. Every action is the commons one
 * ([com.vitorpamplona.amethyst.commons.model.AccountMarmotActions.acceptMarmotInvitation] and
 * friends), the same `amy` calls.
 */
class MarmotInvitationsViewModel(
    private val account: Account,
) : ViewModel() {
    private val manager = account.marmotManager

    val invitations: StateFlow<Map<HexKey, MarmotInvitation>> = manager?.invitations ?: MutableStateFlow(emptyMap())

    /** The invitations waiting for an answer, newest first. */
    val pending: StateFlow<List<MarmotInvitation>> =
        invitations
            .map { all -> pendingOf(all) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, pendingOf(invitations.value))

    /**
     * Whether this account has other devices in a device group: a decline then takes them out of
     * the chat too, which the confirmation says.
     */
    val declineReachesOtherDevices: StateFlow<Boolean> =
        account.marmotDevices?.state?.let { state ->
            state.map { it.linked }.stateIn(viewModelScope, SharingStarted.Eagerly, state.value.linked)
        } ?: MutableStateFlow(false)

    private val busyFlow = MutableStateFlow<Set<HexKey>>(emptySet())

    /** Groups with an Accept or Decline on its way: their buttons wait. */
    val busy: StateFlow<Set<HexKey>> = busyFlow.asStateFlow()

    private val failureFlow = MutableStateFlow<MarmotInvitationFailure?>(null)
    val failure: StateFlow<MarmotInvitationFailure?> = failureFlow.asStateFlow()

    init {
        manager?.let { m -> viewModelScope.launch(Dispatchers.IO) { m.restoreInvitations() } }
    }

    fun accept(nostrGroupId: HexKey) = run(nostrGroupId, MarmotInvitationFailure.ACCEPT) { account.marmot.acceptMarmotInvitation(nostrGroupId) }

    fun decline(nostrGroupId: HexKey) = run(nostrGroupId, MarmotInvitationFailure.DECLINE) { account.marmot.declineMarmotInvitation(nostrGroupId) }

    /** The user opened a chat another device accepted: the "accepted on your other device" note goes. */
    fun acknowledge(nostrGroupId: HexKey) {
        if (invitations.value[nostrGroupId]?.acceptedOnOtherDevice != true) return
        viewModelScope.launch(Dispatchers.IO) { account.marmot.acknowledgeMarmotInvitation(nostrGroupId) }
    }

    fun dismissFailure() {
        failureFlow.value = null
    }

    private fun run(
        nostrGroupId: HexKey,
        failure: MarmotInvitationFailure,
        block: suspend () -> Unit,
    ) {
        if (nostrGroupId in busyFlow.value) return
        busyFlow.update { it + nostrGroupId }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "invitation ${failure.name.lowercase()} failed for ${nostrGroupId.take(8)}", e)
                failureFlow.value = failure
            } finally {
                busyFlow.update { it - nostrGroupId }
            }
        }
    }

    class Factory(
        val account: Account,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: KClass<T>,
            extras: CreationExtras,
        ): T = MarmotInvitationsViewModel(account) as T
    }

    companion object {
        private const val TAG = "MarmotInvitationsViewModel"

        fun pendingOf(all: Map<HexKey, MarmotInvitation>): List<MarmotInvitation> = all.values.filter { it.isPending }.sortedByDescending { it.receivedAt }
    }
}
