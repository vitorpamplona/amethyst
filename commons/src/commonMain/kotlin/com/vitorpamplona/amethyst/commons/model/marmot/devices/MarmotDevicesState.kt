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
package com.vitorpamplona.amethyst.commons.model.marmot.devices

import androidx.compose.runtime.Immutable
import com.vitorpamplona.marmot.appComponents.DeviceEntryV1
import com.vitorpamplona.marmot.appComponents.DeviceStatusV1
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupSignIns
import com.vitorpamplona.marmot.features.deviceGroup.MarmotDeviceGroupManager
import com.vitorpamplona.marmot.features.deviceGroup.SignInBook
import com.vitorpamplona.marmot.features.devicePairing.CancelReason
import com.vitorpamplona.marmot.features.devicePairing.PairingEndReason
import com.vitorpamplona.marmot.features.devicePairing.SasEmoji
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * One of the seven pairing emoji. [number] is its row in the spec's 64-entry table
 * (`features/device-pairing.md`, Matrix's SAS table): the UI maps it to a translated
 * description; [englishDescription] is only the fallback a headless front end prints.
 */
@Immutable
data class SasSymbol(
    val number: Int,
    val emoji: String,
    val englishDescription: String,
) {
    companion object {
        fun of(emoji: SasEmoji) = SasSymbol(emoji.number, emoji.emoji, emoji.description)
    }
}

/** Why a link attempt ended, for a notice the UI words. */
enum class DeviceLinkEndReason {
    /** This device's user cancelled. */
    CANCELLED,

    /** The other device cancelled (or timed out on its side). */
    CANCELLED_ELSEWHERE,

    /** A user said the codes differ. */
    CODES_DIFFER,

    /** A commitment or MAC did not verify: someone else may be in the middle. */
    VERIFICATION_FAILED,

    /** 600 s passed. */
    TIMED_OUT,

    /** The new device took another device's answer. */
    ANSWERED_ELSEWHERE,

    /** The KeyPackage named in the request could not be fetched or does not match. */
    CANNOT_LINK,

    /** The link was confirmed but adding the device failed. */
    LINK_FAILED,

    /**
     * This device's device group is post-quantum and the new device asked with a classical
     * KeyPackage: the group admits only post-quantum devices (marmot-spec #565), so the new device
     * must be updated (MDK `UpdateNewDevice`, mdk#4237). This device's setting cannot help.
     */
    UPDATE_NEW_DEVICE,

    /**
     * The new device asked with a classical KeyPackage and this device, in no device group yet, would
     * found a post-quantum one: update the new device, or turn this account's post-quantum setting
     * off here and link again (MDK `UpdateNewDevice`).
     */
    NEW_DEVICE_CLASSICAL,

    /**
     * The new device asked with a post-quantum KeyPackage and this device's post-quantum setting is
     * off: turn it on here and link again (MDK `UpdateThisDevice`).
     */
    UPDATE_THIS_DEVICE,

    /**
     * The new device asked with a post-quantum KeyPackage and this device's device group is
     * classical: a classical device group stays classical and takes no post-quantum device
     * (marmot-spec #565). The new device's setting must go off, whatever this one's says.
     */
    CLASSICAL_DEVICE_GROUP,

    /**
     * This new device asked with a post-quantum KeyPackage and the other device could not link it:
     * the other device must be updated, or this account's post-quantum setting turned off here
     * (MDK `UpdateOtherDevice`).
     */
    UPDATE_OTHER_DEVICE,

    /**
     * This new device, its post-quantum setting off, asked with a classical KeyPackage and the other
     * device could not link it: a post-quantum device links only post-quantum devices, so turning the
     * setting on here is the likely way out (MDK has no reason of its own for it: `cannot_link`).
     */
    OTHER_DEVICE_NEEDS_POST_QUANTUM,
    ;

    /** The user can resolve it with this account's post-quantum setting on this device. */
    val postQuantumSettingHelps: Boolean
        get() = this == NEW_DEVICE_CLASSICAL || this == UPDATE_THIS_DEVICE || this == UPDATE_OTHER_DEVICE || this == OTHER_DEVICE_NEEDS_POST_QUANTUM

    companion object {
        fun of(reason: PairingEndReason): DeviceLinkEndReason =
            when (reason) {
                PairingEndReason.UserCancelled -> {
                    CANCELLED
                }

                PairingEndReason.MismatchedCode -> {
                    CODES_DIFFER
                }

                PairingEndReason.MismatchedCommitment, PairingEndReason.MismatchedConfirm, PairingEndReason.InvalidKey -> {
                    VERIFICATION_FAILED
                }

                PairingEndReason.Timeout -> {
                    TIMED_OUT
                }

                PairingEndReason.AnsweredElsewhere -> {
                    ANSWERED_ELSEWHERE
                }

                is PairingEndReason.Cancelled -> {
                    when (reason.reason) {
                        CancelReason.MISMATCHED_CODE -> CODES_DIFFER
                        CancelReason.TIMEOUT -> TIMED_OUT
                        CancelReason.MISMATCHED_COMMITMENT -> VERIFICATION_FAILED
                        else -> CANCELLED_ELSEWHERE
                    }
                }
            }
    }
}

/** The new device's side of a link, as a screen shows it. */
@Immutable
sealed interface NewDeviceLinkState {
    /** The Request went out; no existing device answered yet. */
    data object WaitingForAnswer : NewDeviceLinkState

    /** Show [code] and ask whether it matches the other screen. */
    data class Comparing(
        val code: List<SasSymbol>,
    ) : NewDeviceLinkState

    /** This user confirmed; the existing device has not yet. */
    data object WaitingForOtherDevice : NewDeviceLinkState

    /** Both confirmed: waiting for the device group's Welcome and this device's first Commit. */
    data object Joining : NewDeviceLinkState

    /** In the device group, its first Commit applied. */
    data object Linked : NewDeviceLinkState

    data class Ended(
        val reason: DeviceLinkEndReason,
    ) : NewDeviceLinkState
}

/** An existing device's view of one link request from a new device of the account. */
@Immutable
data class DeviceLinkPrompt(
    val sessionId: HexKey,
    /** The new device's publication slot, once its KeyPackage was fetched. */
    val slot: HexKey?,
    val requestedAt: Long,
    val state: State,
) {
    @Immutable
    sealed interface State {
        /** Fetching the named KeyPackage and answering. */
        data object Preparing : State

        /** Show [code]; offer Link only when [canLink]. */
        data class Comparing(
            val code: List<SasSymbol>,
            val canLink: Boolean,
        ) : State

        /** Two or more requests are live: offer nothing until only one is. */
        data object CompetingRequests : State

        data class RateLimited(
            val retryAt: Long,
        ) : State

        /** This user approved; waiting for the new device's Confirm. */
        data object Linking : State

        /** Added to the device group. */
        data object Linked : State

        data class Ended(
            val reason: DeviceLinkEndReason,
        ) : State
    }
}

/** One device of the account's roster. */
@Immutable
data class LinkedDevice(
    val slot: HexKey,
    val label: String,
    val client: String,
    val platform: String,
    val isThisDevice: Boolean,
    val status: DeviceStatusV1,
    val linkedAt: Long,
    val linkedBy: HexKey?,
    val addToAllChats: Boolean,
    val bringHistory: Boolean,
    val lastActiveAt: Long?,
    /** Never removed for inactivity (`Inactive devices`). */
    val keepWhileInactive: Boolean = false,
    /**
     * In a post-quantum device group: the SHA-256 of the post-quantum account key this device's leaf
     * carries (`0x8011`), null when it carries none. Always null in a classical device group.
     */
    val pqKeyHash: HexKey? = null,
    /** In a post-quantum device group: whether this device's leaf carries the same key as this one's. */
    val sameAccountKey: Boolean? = null,
    /** The length of the history key its roster entry names (32 for `0x0001`, 1216 for `0x0020`); null for none. */
    val historyKeyBytes: Int? = null,
) {
    companion object {
        fun of(
            entry: DeviceEntryV1,
            ownSlot: HexKey,
            lastActiveAt: Long?,
            pqKeyHash: HexKey? = null,
            sameAccountKey: Boolean? = null,
        ) = LinkedDevice(
            slot = entry.slot,
            label = entry.label,
            client = entry.client,
            platform = entry.platform,
            isThisDevice = entry.slot == ownSlot,
            status = entry.status,
            linkedAt = entry.linkedAt,
            linkedBy = entry.linkedBy,
            addToAllChats = entry.addToAllChats,
            bringHistory = (entry.settings and DeviceEntryV1.BRING_HISTORY) != 0,
            lastActiveAt = lastActiveAt,
            keepWhileInactive = entry.keepWhileInactive,
            pqKeyHash = pqKeyHash,
            sameAccountKey = sameAccountKey,
            historyKeyBytes = entry.historyKey?.let { it.length / 2 },
        )
    }
}

/** A KeyPackage slot of the account that is not a device of the roster: a sign-in to ask about. */
@Immutable
data class SignIn(
    val slot: HexKey,
    /** When it last published (its newest KeyPackage). */
    val publishedAt: Long,
    val kind: MarmotDeviceGroupManager.SignInClass,
    /** This device's user answered Not now ("That was me"): listed, never asked about again. */
    val confirmed: Boolean = false,
    /** Its earliest publication this device saw. */
    val appearedAt: Long = publishedAt,
    /** The client name it reports for itself; empty when none. Display only. */
    val client: String = "",
    /** The last complete check found a KeyPackage in its slot; false: "no longer signed in". */
    val signedIn: Boolean = true,
    val state: DeviceGroupSignIns.State = if (confirmed) DeviceGroupSignIns.State.NOT_NOW else DeviceGroupSignIns.State.PROMPT,
    /** This device once linked the slot and its roster no longer lists it: context, not proof. */
    val previouslyLinkedHere: Boolean = false,
) {
    /** The first check found it: the account was signed in there before this device ("Do you still have it?"). */
    val beforeThisDevice: Boolean get() = kind == MarmotDeviceGroupManager.SignInClass.ALREADY_SIGNED_IN

    /** Still waiting for this user's answer. */
    val asks: Boolean get() = state == DeviceGroupSignIns.State.PROMPT && !confirmed

    /** Another device answered it (linked or rejected) while it waited here. */
    val answeredElsewhere: Boolean get() = state == DeviceGroupSignIns.State.LINKED_ELSEWHERE || state == DeviceGroupSignIns.State.REJECTED_ELSEWHERE

    companion object {
        fun of(listed: DeviceGroupSignIns.Listed) =
            SignIn(
                slot = listed.slot,
                publishedAt = listed.lastSeenAt,
                kind = listed.kind,
                confirmed = listed.state == DeviceGroupSignIns.State.NOT_NOW,
                appearedAt = listed.appearedAt,
                client = listed.client,
                signedIn = listed.signedIn,
                state = listed.state,
                previouslyLinkedHere = listed.previouslyLinkedHere,
            )
    }
}

/** One thing the compromise warning gathers (`device-group.md` "The warning"), for the UI to word. */
@Immutable
data class CompromiseWarningItem(
    /** True: a sign-in someone answered "This wasn't me"; false: a KeyPackage this device did not make, found in its own slot. */
    val rejectedSignIn: Boolean,
    val slot: HexKey,
    val occurredAt: Long,
) {
    companion object {
        fun of(item: SignInBook.WarningItem) = CompromiseWarningItem(item.reason == SignInBook.Reason.REJECTED_SIGN_IN, item.slot, item.occurredAt)
    }
}

/**
 * The account post-quantum key's transfer in this device's device group (kind 478,
 * `account-identity-proof-v3.md` "Account seed transfer"), for the identity and devices screens.
 */
@Immutable
data class AccountPqKeyShare(
    /** The device group runs `0x0020`: only then does a key travel between devices. */
    val postQuantum: Boolean,
    /** The device that linked this one; null on the founder. */
    val linkerSlot: HexKey?,
    /** The linker's label, when it is still in the roster. */
    val linkerLabel: String?,
    /** The linker is still in the device group. */
    val linkerPresent: Boolean,
    /** This device runs the key its linker's leaf proves (it took it, or always had it). */
    val sharedByLinker: Boolean,
    /** This device holds the key it would pass on to the devices it links. */
    val holdsAccountKey: Boolean,
    /** While this new device waits for its linker's key: until when (no private KeyPackages meanwhile). */
    val holdUntil: Long?,
    /** The slots of the devices this one is sending the key to, until their leaves carry it. */
    val pendingSends: List<HexKey>,
)

/** Everything the devices screen, the sign-in prompt and the "unlinked" notice read. */
@Immutable
data class MarmotDevicesSnapshot(
    /** This device's publication slot; null before [MarmotDevices.start]. */
    val ownSlot: HexKey? = null,
    /** This device trusts a device group. */
    val linked: Boolean = false,
    /** A sibling removed this device from the device group ("This device was unlinked"). */
    val unlinked: Boolean = false,
    val devices: List<LinkedDevice> = emptyList(),
    val newDevice: NewDeviceLinkState? = null,
    val prompts: List<DeviceLinkPrompt> = emptyList(),
    /** While a fresh link catches up: how many chats the approver said to expect that have not arrived. */
    val remainingChats: Long? = null,
    val signIns: List<SignIn> = emptyList(),
    /**
     * This device joined another device group through a confirmed link and waits for its first
     * Commit there to stand (`device-group.md` "Moving between device groups"); the old group stays
     * trusted until then.
     */
    val moving: Boolean = false,
    /** Histories this device owes siblings it added to chats, not sent yet (an upload failed, say). */
    val owedHistories: Int = 0,
    /** History deliveries read that wait for their chat or their Blossom blob. */
    val keptDeliveries: Int = 0,
    /**
     * The device group's work record (owed histories, kept deliveries, roster edits) could not be
     * read, so that work waits and is not saved over it; [MarmotDevices.clearUnreadableWork] starts
     * it over.
     */
    val workUnreadable: Boolean = false,
    /**
     * A KeyPackage refresh of this device is held back because the device group did not take its
     * announcement, and its slot's newest publication is over a week old (White Noise's
     * `KeyRefreshChatNotice`): new chats may soon be unable to add this device.
     */
    val keyRefreshOverdue: Boolean = false,
    /** The post-quantum account key's transfer; null when this device is in no device group. */
    val pqKeyShare: AccountPqKeyShare? = null,
    /** The account's backups; null when this front end carries none. */
    val backups: MarmotBackupsSnapshot? = null,
    /**
     * The open compromise warning: rejections and foreign KeyPackages this device's user has not
     * seen. Empty when none is open.
     */
    val compromiseWarning: List<CompromiseWarningItem> = emptyList(),
    /** How many of the approver's chats take no same-account Add, so stayed on the other devices (marmot#527); null without a report. */
    val closedChats: Long? = null,
    /** The user saw the "unlinked" notice on this device (kept across restarts). */
    val unlinkedSeen: Boolean = false,
    /** The account's KeyPackages were read at least once ("first check"): a device not linked yet knows whether others exist. */
    val signInsChecked: Boolean = false,
    /** The user dismissed the offer to link this device with the account's others. */
    val linkOfferDismissed: Boolean = false,
)
