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
package com.vitorpamplona.amethyst.commons.marmot.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.marmot.devices.BackupEnableResult
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupSwitch
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevices
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevicesSnapshot
import com.vitorpamplona.amethyst.commons.model.marmot.devices.RecoveryWordsSetup
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.marmot.features.accountSync.BackupRestoreOutcome
import com.vitorpamplona.marmot.features.accountSync.BackupWriteOutcome
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** A device-group action that failed, for a notice the UI words. */
enum class DeviceActionFailure {
    SWITCH,

    /**
     * The switch cannot go off while this device is linked: the next launch would show the device
     * group as a chat and the siblings would keep this device. It signs out (logs out) first.
     */
    SWITCH_WHILE_LINKED,
    REMOVE,
    RENAME,
    SIGN_IN,
    LINK,
    CLEAR_WORK,
    SETTINGS,
    RESET,

    /** Turning backups on or off, or writing one, did not go through. */
    BACKUP,
}

/** What a backup action ended with, for a notice the UI words. */
enum class BackupNotice {
    /** The typed words were not the ones asked for; the words stay on screen. */
    MISMATCH,
    RESTORED,

    /** Some of the history could not be fetched or opened; trying again may get the rest. */
    RESTORED_PARTLY,

    /** The words are not recovery words, or no backup opens with them. */
    NO_BACKUP,
}

/**
 * The devices screen and the app-wide device prompts of one account: the roster and the pending
 * link requests come from [MarmotDevices.state]; the switch from [DeviceGroupSwitch].
 *
 * [devices] is null while device groups are off for this run, and [switch] is null on a front end
 * that keeps no switch. The switch is read when the account is built, so [switchOn] and
 * [runtimeOn] differ until the next launch: the screen says which way it will go.
 */
class MarmotDevicesViewModel(
    private val devices: MarmotDevices?,
    private val switch: DeviceGroupSwitch?,
    /** This account can sign, so it can link devices at all. */
    val canSign: Boolean,
) : ViewModel() {
    constructor(account: Account) : this(account.marmotDevices, account.marmotDeviceGroupSwitch, account.isWriteable())

    /** Device groups run in this launch. */
    val runtimeOn: Boolean = devices != null

    /** Whether the switch can be flipped here at all. */
    val switchAvailable: Boolean = switch != null

    private val _switchOn = MutableStateFlow(readSwitch())

    /** The switch as saved: what the next launch runs. */
    val switchOn: StateFlow<Boolean> = _switchOn.asStateFlow()

    val snapshot: StateFlow<MarmotDevicesSnapshot> = devices?.state ?: MutableStateFlow(MarmotDevicesSnapshot()).asStateFlow()

    private val _failure = MutableStateFlow<DeviceActionFailure?>(null)
    val failure: StateFlow<DeviceActionFailure?> = _failure.asStateFlow()

    private fun readSwitch(): Boolean =
        try {
            switch?.isEnabled() ?: runtimeOn
        } catch (e: Exception) {
            Log.w(TAG, "could not read the device-group switch", e)
            runtimeOn
        }

    fun setSwitch(enabled: Boolean) {
        val target = switch ?: return
        if (!enabled && snapshot.value.linked) {
            _failure.value = DeviceActionFailure.SWITCH_WHILE_LINKED
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                target.setEnabled(enabled)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not change the device-group switch", e)
                _failure.value = DeviceActionFailure.SWITCH
            }
            _switchOn.value = readSwitch()
        }
    }

    fun removeDevice(slot: HexKey) = run(DeviceActionFailure.REMOVE) { check(it.removeDevice(slot)) { "No relay confirmed the removal" } }

    /** Renames the device in [slot], this one included, on every device of the account. */
    fun renameDevice(
        slot: HexKey,
        label: String,
    ) = run(DeviceActionFailure.RENAME) { check(it.renameDevice(slot, label)) { "No relay confirmed the rename" } }

    /** "That was me": the sign-in in [slot] stays listed as this user's and is never asked about again. */
    fun acceptSignIn(slot: HexKey) = run(DeviceActionFailure.SIGN_IN) { check(it.acceptSignIn(slot)) { "Could not save the answer" } }

    /** "Not me": records that the sign-in in [slot] was not this user. */
    fun rejectSignIn(slot: HexKey) = run(DeviceActionFailure.SIGN_IN) { it.rejectSignIn(slot) }

    /** Ends a sign-in prompt another device already answered. */
    fun dismissSignIn(slot: HexKey) = run(DeviceActionFailure.SIGN_IN) { it.dismissSignIn(slot) }

    /** "I understand" on the compromise warning: closed on this device until something new arrives. */
    fun dismissCompromiseWarning() = run(DeviceActionFailure.SIGN_IN) { it.dismissCompromiseWarning() }

    /** Changes one or more of [slot]'s settings on every device of the account. */
    fun changeDeviceSettings(
        slot: HexKey,
        addToAllChats: Boolean? = null,
        bringHistory: Boolean? = null,
        keepWhileInactive: Boolean? = null,
    ) = run(DeviceActionFailure.SETTINGS) { check(it.changeDeviceSettings(slot, addToAllChats, bringHistory, keepWhileInactive) != false) { "No relay confirmed the settings" } }

    /** Discards this device's copy of its device group, so it can link afresh. */
    fun resetLocalCopy() = run(DeviceActionFailure.RESET) { it.resetLocalCopy() }

    /** The "This device was unlinked" notice was seen; it stays dismissed after a restart. */
    fun dismissUnlinked() = run(DeviceActionFailure.SIGN_IN) { it.dismissUnlinked() }

    /** "Not now" on the offer to link this device with the account's others. */
    fun dismissLinkOffer() = run(DeviceActionFailure.SIGN_IN) { it.dismissLinkOffer() }

    /** "They don't match", or "Ignore" on the prompt. */
    fun rejectLink(sessionId: HexKey) = run(DeviceActionFailure.LINK) { it.rejectLink(sessionId) }

    /** "Start over" on an unreadable device-group work record ([MarmotDevicesSnapshot.workUnreadable]). */
    fun clearUnreadableWork() = run(DeviceActionFailure.CLEAR_WORK) { check(it.clearUnreadableWork()) { "Could not clear the work record" } }

    private val _backupSetup = MutableStateFlow<RecoveryWordsSetup?>(null)

    /** The recovery words being shown to turn backups on or replace them; null once confirmed or cancelled. */
    val backupSetup: StateFlow<RecoveryWordsSetup?> = _backupSetup.asStateFlow()

    private val _backupNotice = MutableStateFlow<BackupNotice?>(null)
    val backupNotice: StateFlow<BackupNotice?> = _backupNotice.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)

    /** A backup action (turning backups on, a backup, a restore) is running. */
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    /** Step 1 of turning backups on (or replacing the words): new words to write down. */
    fun startBackupSetup() {
        if (devices?.backups == null) return
        _backupNotice.value = null
        _backupSetup.value = RecoveryWordsSetup.fresh()
    }

    /** Forgets the words on screen without changing anything. */
    fun cancelBackupSetup() {
        _backupSetup.value = null
        if (_backupNotice.value == BackupNotice.MISMATCH) _backupNotice.value = null
    }

    /** Steps 2 to 4: [typed] are the words at the setup's positions; on a match the recovery key is saved. */
    fun confirmBackupSetup(typed: List<String>) {
        val setup = _backupSetup.value ?: return
        // Busy: a second tap while the first is saving would find the entry changed and report a failure.
        busy(DeviceActionFailure.BACKUP) {
            when (it.enableBackups(setup, typed)) {
                BackupEnableResult.MISMATCH -> {
                    _backupNotice.value = BackupNotice.MISMATCH
                }

                BackupEnableResult.ENABLED -> {
                    _backupNotice.value = null
                    _backupSetup.value = null
                }

                BackupEnableResult.CHANGED, BackupEnableResult.NOT_CONFIRMED -> {
                    _backupSetup.value = null
                    error("The recovery key was not saved")
                }
            }
        }
    }

    fun backupNow() =
        busy(DeviceActionFailure.BACKUP) {
            val outcome = it.backupNow()
            check(outcome is BackupWriteOutcome.Written || outcome is BackupWriteOutcome.NothingToBackUp) { "No backup was written" }
        }

    fun disableBackups() = run(DeviceActionFailure.BACKUP) { check(it.disableBackups()) { "No relay confirmed turning backups off" } }

    /** Restores the history of this device's chats from the backups [words] open. */
    fun restoreFromBackup(words: String) =
        busy(DeviceActionFailure.BACKUP) {
            _backupNotice.value =
                when (val outcome = it.restoreFromBackup(words)) {
                    is BackupRestoreOutcome.Restored -> if (outcome.complete) BackupNotice.RESTORED else BackupNotice.RESTORED_PARTLY
                    BackupRestoreOutcome.InvalidWords, BackupRestoreOutcome.NoBackup -> BackupNotice.NO_BACKUP
                    BackupRestoreOutcome.PointerUnavailable -> error("No relay answered for the backup pointer")
                }
        }

    fun clearBackupNotice() {
        _backupNotice.value = null
    }

    /** [run] for a backup action, one at a time: a call while another runs (a double tap) is ignored. */
    private fun busy(
        failure: DeviceActionFailure,
        block: suspend (MarmotDevices) -> Unit,
    ) {
        if (devices == null) return
        // Taken before the launch, so a second tap before the first's coroutine starts is ignored too.
        if (!_backupBusy.compareAndSet(expect = false, update = true)) return
        run(failure) {
            try {
                block(it)
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun clearFailure() {
        _failure.value = null
    }

    private fun run(
        failure: DeviceActionFailure,
        block: suspend (MarmotDevices) -> Unit,
    ) {
        val d = devices ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block(d)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "device-group action failed: $failure", e)
                _failure.value = failure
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
        ): T = MarmotDevicesViewModel(account) as T
    }

    companion object {
        private const val TAG = "MarmotDevicesViewModel"
    }
}
