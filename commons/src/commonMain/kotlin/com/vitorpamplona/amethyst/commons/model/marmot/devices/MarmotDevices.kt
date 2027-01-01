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

import com.vitorpamplona.amethyst.commons.model.marmot.MarmotCiphersuites
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPostQuantumSuite
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSetting
import com.vitorpamplona.marmot.OutboundGroupEvent
import com.vitorpamplona.marmot.appComponents.DeviceEntryV1
import com.vitorpamplona.marmot.appComponents.DeviceRosterV1
import com.vitorpamplona.marmot.appComponents.GroupProfileV1
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.features.accountSync.AccountSyncState
import com.vitorpamplona.marmot.features.accountSync.BackupRestoreOutcome
import com.vitorpamplona.marmot.features.accountSync.BackupWriteOutcome
import com.vitorpamplona.marmot.features.accountSync.DeviceGroupBackupHost
import com.vitorpamplona.marmot.features.accountSync.MarmotBackups
import com.vitorpamplona.marmot.features.accountSync.RecoveryKeyVersion
import com.vitorpamplona.marmot.features.accountSync.RecoveryKeys
import com.vitorpamplona.marmot.features.accountSync.SmallStateItem
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupSignIns
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupTrust
import com.vitorpamplona.marmot.features.deviceGroup.MarmotDeviceGroupManager
import com.vitorpamplona.marmot.features.deviceGroup.SignInCheckSchedule
import com.vitorpamplona.marmot.features.devicePairing.CancelReason
import com.vitorpamplona.marmot.features.devicePairing.ConfirmedLink
import com.vitorpamplona.marmot.features.devicePairing.ExistingDevicePairing
import com.vitorpamplona.marmot.features.devicePairing.MarmotDevicePairingKinds
import com.vitorpamplona.marmot.features.devicePairing.NewDevicePairing
import com.vitorpamplona.marmot.features.devicePairing.PairingDelivery
import com.vitorpamplona.marmot.features.devicePairing.PairingEndReason
import com.vitorpamplona.marmot.features.devicePairing.PairingError
import com.vitorpamplona.marmot.features.devicePairing.PairingException
import com.vitorpamplona.marmot.features.devicePairing.PairingMessage
import com.vitorpamplona.marmot.features.devicePairing.PairingMessageException
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageRotationManager
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageUtils
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.random.Random

/**
 * Marmot device groups for one account on this device (`features/device-group.md`,
 * `features/device-pairing.md`): the headless runtime every front end drives. It wires
 * marmot-kmp's [MarmotDeviceGroupManager] and the two pairing state machines to a
 * [MarmotDevicesTransport], publishes everything they return, runs their timers from [tick],
 * and exposes what a devices screen shows as [state].
 *
 * Exists only while the account's device-group switch is on (`MarmotDeviceGroupSwitch`): the
 * [manager] must have been built with a `MarmotDeviceGroupConfig`.
 *
 * History deliveries (kind 473, `account-sync.md` "History"): the device whose Add brings a
 * sibling into a chat sends it the chat's earlier messages ([tick]); a newly added device imports
 * what it is sent and hands it to the app ([afterIngest]).
 */
class MarmotDevices(
    private val manager: MarmotManager,
    private val signer: NostrSigner,
    private val transport: MarmotDevicesTransport,
    /** Where this device publishes its KeyPackage; read when a link starts. */
    private val keyPackageRelays: suspend () -> Set<NormalizedRelayUrl>,
    private val clock: () -> Long = { TimeUtils.now() },
    /**
     * Where this device keeps the sign-ins its user answered "That was me" ([acceptSignIn]), so a
     * restart does not ask again (`device-group.md` "Answers"). Null keeps them for this run only.
     */
    private val signInAnswers: DeviceGroupBlobs? = null,
    /**
     * The account's small state as the device group settled it (`account-sync.md`): read positions
     * and the pin, mute and archive of each chat, for the app to apply to its own chats. Called after
     * [start] and after every ingest that moved the device group, outside the lock.
     */
    private val onSmallState: (suspend (AccountSyncState) -> Unit)? = null,
    /**
     * Earlier messages a sibling delivered to this newly added device (`account-sync.md` "History
     * deliveries"), already in the message store, for the app to show. Called outside the lock.
     */
    private val onHistoryImported: (suspend (List<MarmotDeviceGroupManager.ImportedHistory>) -> Unit)? = null,
    /**
     * Chats a sibling added this device to (a sibling Welcome joined them inside the device group,
     * so no ingest result reported them): the app names, subscribes and lists them. Called outside
     * the lock.
     */
    private val onChatsJoined: (suspend (List<HexKey>) -> Unit)? = null,
    /**
     * Where imported history is written down as read before marmot-kmp stores any of it
     * ([MarmotDeviceGroupManager.beforeHistoryImport]), so a process death before
     * [onHistoryImported] runs cannot restore it as unread. A write that fails holds the import
     * back; marmot-kmp keeps its delivery and tries again on a later pass.
     */
    private val importedReads: MarmotImportedHistoryReads? = null,
    /**
     * Where bundles too long for inline deliveries go and come from (Blossom, the account's
     * servers), from the front end's HTTP client. Without it long histories send their newest
     * inline bundles and Blossom deliveries wait until they expire. Given at construction, so it
     * holds from the first ingest whether or not a screen is open.
     */
    historyBlobs: MarmotHistoryBlobs? = null,
    /**
     * Where the backup ledger lives (`MarmotBackupLedgerStore`, encrypted at rest). Backups
     * (`account-sync.md` "Backups") need it, [historyBlobs] and the transport's
     * [MarmotDevicesTransport.backupPointers]; without any of them [backups] is null.
     */
    backupLedger: DeviceGroupBlobs? = null,
    /**
     * Whether this device has fetched every event of its device group its relays hold up to now:
     * the front end's half of "caught up" (`device-group.md` "Marking and removing inactive
     * devices"), which gates the inactivity clocks. Null counts every pass as fetched (`amy`, which
     * syncs before it ticks).
     */
    private val deviceGroupFetched: (suspend () -> Boolean)? = null,
    /**
     * This account's chats in the order its chat list shows them (pinned first, then by newest
     * message): the order a device this one approved is added to them in, so the chats the user
     * sees first get the new device first (MDK `linked_device_chats.rs`). Null adds them in the
     * library's own order.
     */
    private val chatListOrder: (suspend () -> List<HexKey>)? = null,
    /** The sign-in schedule's jitter ([SignInCheckSchedule]); tests fix it. */
    signInRandom: Random = Random.Default,
    /** Random seconds in a range, for the departures' jitter; tests fix it. */
    private val jitter: (Long, Long) -> Long = { min, max -> min + Random.nextLong(max - min + 1) },
) {
    val groups: MarmotDeviceGroupManager = checkNotNull(manager.deviceGroups) { "MarmotManager was built without device groups" }

    /** The account's backups, or null when this front end cannot write or read them. */
    val backups: MarmotBackups? =
        if (historyBlobs != null && backupLedger != null) {
            transport.backupPointers?.let { pointers -> MarmotBackups(DeviceGroupBackupHost(groups), MarmotHistoryBackupBlobs(historyBlobs), pointers, MarmotBackupLedgerStore(backupLedger)) }
        } else {
            null
        }

    /** When this device last tried a backup pass from [tick]; passes run at most hourly. */
    private var lastBackupPass = 0L

    /**
     * Guards the state below. Never held across a relay round trip it can avoid: what a step wants
     * published goes to [sends], and [locked] sends it once the lock is released, so the timers,
     * every ingest and the user's actions do not queue behind one another's publishes.
     */
    private val mutex = Mutex()
    private val sends = ArrayList<suspend () -> Unit>()

    /**
     * Ids of the device group's outbox events handed to a send and not acknowledged yet, so an
     * ingest or a tick that runs while they publish does not send them again ([publishOutbox]).
     */
    private val outboxInFlight = HashSet<HexKey>()

    /** Requests whose KeyPackage is being fetched, so a tick does not fetch it again meanwhile. */
    private val fetching = HashSet<HexKey>()
    private val _state = MutableStateFlow(MarmotDevicesSnapshot())
    val state: StateFlow<MarmotDevicesSnapshot> = _state.asStateFlow()

    private var started = false

    /**
     * Pairing messages that arrived before [start] (the app opens gift wraps while `restoreAll`
     * still runs, and stores the wrap without its content, so it never comes back): replayed by
     * [start], oldest first, the newest [MAX_EARLY_PAIRING] kept.
     */
    private val earlyPairing = ArrayDeque<Pair<PairingMessage, Long>>()

    // ---- new device ----------------------------------------------------------------------------
    private var newDevice: NewDevicePairing? = null
    private var newDeviceState: NewDeviceLinkState? = null

    /** This new device's Request named a post-quantum KeyPackage: a `cannot_link` means "update the other device". */
    private var newDeviceAskedPostQuantum = false

    // ---- existing device -----------------------------------------------------------------------
    private var existing: ExistingDevicePairing? = null

    private class Prompt(
        val request: PairingMessage.Request,
        val requestedAt: Long,
        var keyPackage: KeyPackageEvent? = null,
        /** The new device's roster slot: the KeyPackage's own, or for another suite's its primary. */
        var slot: HexKey? = null,
        var label: String = "",
        var settings: Int = DEFAULT_LINK_SETTINGS,
        var state: DeviceLinkPrompt.State = DeviceLinkPrompt.State.Preparing,
        /** The Add is staged: the prompt stays Linking until the new device's first Commit decides the link. */
        var approved: Boolean = false,
    )

    private val prompts = LinkedHashMap<HexKey, Prompt>()

    /** Wrap ids already handled this process: relays redeliver every poll. */
    private val seenWraps = HashSet<HexKey>()

    /** When the account's KeyPackages are read for sign-ins (5 to 45 s after start, then about every six hours). */
    private val signInSchedule = SignInCheckSchedule(signInRandom)

    /**
     * A Welcome delivery named a KeyPackage of this account that this device never held: one for
     * another of its devices, perhaps a new sign-in (MDK `sync.rs` `ingest_delivery`, mdk#2628). Set
     * by marmot-kmp from inside an ingest, which may run under [mutex], so it only raises this flag;
     * the next locked step turns it into a nudge of [signInSchedule], and the next [tick] (at most a
     * minute away) reads the account's KeyPackages.
     */
    @Volatile
    private var welcomeForAnotherDevice = false

    init {
        manager.onWelcomeNotAddressedToThisDevice = { welcomeForAnotherDevice = true }
    }

    /** Turns a pending [welcomeForAnotherDevice] into a nudge. Under [mutex]. */
    private fun takeWelcomeNudge() {
        if (!welcomeForAnotherDevice) return
        welcomeForAnotherDevice = false
        signInSchedule.nudge(clock())
    }

    /** Sign-ins, their answers and the compromise warning, kept across restarts in [signInAnswers]. */
    val signIns: DeviceGroupSignIns = DeviceGroupSignIns(manager, SignInBookBlobStore(signInAnswers))

    private var compromiseWarning: List<CompromiseWarningItem> = emptyList()

    /** This device's notices (`unlinked` seen, link offer dismissed), kept across restarts in [signInAnswers]. */
    private var notices = DeviceNotices()

    /** A sign-in read finished at least once in this run. */
    private var signInsChecked = false

    /**
     * Whether [nostrGroupId] is one of this account's hidden device groups (the trusted one, a move's
     * destination or the group a move left, or any group carrying a device roster): no chatroom, no
     * notification.
     */
    fun isDeviceGroup(nostrGroupId: HexKey): Boolean = groups.isOwnDeviceGroup(nostrGroupId)

    init {
        // The device group's own fields are volatile: set once, here, before any ingest reads them.
        if (signInAnswers != null) groups.lifecycleStore = DeviceGroupBlobStores(signInAnswers).lifecycle
        if (historyBlobs != null) {
            groups.historyBlobUploader = { ciphertext -> historyBlobs.upload(ciphertext) }
            groups.historyBlobFetcher = { url, maxBytes -> historyBlobs.fetch(url, maxBytes) }
        }
        if (importedReads != null) {
            groups.beforeHistoryImport = { nostrGroupId, events -> importedReads.record(nostrGroupId, events, clock()) }
        }
        // The chats a new device's approver said to expect survive a restart.
        if (signInAnswers != null) groups.inventoryStore = ReceivedInventoryBlobStore(signInAnswers)
        // Called by marmot-kmp, perhaps under its own lock: it only flags the snapshot, and the
        // devices screen offers [clearUnreadableWork]. A read that later succeeds clears the flag
        // at the next [refreshState].
        groups.onWorkLoadError = { e ->
            Log.e(TAG, "the device group's work record is unreadable; owed histories and kept deliveries wait", e)
            _state.update { it.copy(workUnreadable = true) }
        }
    }

    /**
     * Loads trust; with [announce], also broadcasts this device's small state and asks its siblings
     * for theirs (`account-sync.md` "Broadcasts", on start). Call once after `restoreAll`. A front end
     * that starts a process per command (`amy`) announces only from the verbs that run the device
     * group, not on every run.
     */
    suspend fun start(announce: Boolean = true) =
        locked {
            if (!started) {
                groups.start()
                started = true
                while (earlyPairing.isNotEmpty()) {
                    val (message, createdAt) = earlyPairing.removeFirst()
                    runStep("early pairing") { handlePairing(message, createdAt) }
                }
            }
            if (announce) runStep("start broadcast") { publishAll(groups.broadcastDue(clock(), start = true)) }
            loadSignInAnswers()
            notices = DeviceNotices.load(signInAnswers)
            signInSchedule.started(clock())
            runStep("sign-ins") {
                lastSignIns = signIns.signIns().map { SignIn.of(it) }
                compromiseWarning = signIns.compromiseWarning(clock()).map { CompromiseWarningItem.of(it) }
            }
            queueSmallState()
            knownChats.addAll(manager.activeGroupIds())
            refreshState()
        }

    /** The groups this device was in at the last look, so a chat a sibling Welcome joined is noticed. */
    private val knownChats = HashSet<HexKey>()

    private fun queueJoinedChats() {
        val joined = manager.activeGroupIds().filter { knownChats.add(it) && !isDeviceGroup(it) }
        if (joined.isEmpty()) return
        // The small state already held for these chats was skipped while they were missing.
        lastSmallState = null
        onChatsJoined?.let { show -> sends.add { show(joined) } }
    }

    // =============================================================================================
    // Inbound
    // =============================================================================================

    /** A kind 1059 addressed to this account: true when it carried a pairing message. */
    suspend fun onGiftWrap(wrap: GiftWrapEvent): Boolean {
        if (!mutex.withLock { seenWraps.add(wrap.id) }) return false
        val received = PairingDelivery.unwrap(wrap, signer) ?: return false
        onPairing(received.message, received.createdAt)
        return true
    }

    /**
     * A pairing rumor an app's own gift-wrap pipeline already opened: the seal's author is
     * [sealAuthor], the rumor is [rumor]. Only a rumor this account sent itself counts
     * (`transports/nostr.md` "Pairing delivery"). True when it was pairing traffic.
     */
    suspend fun onPairingRumor(
        sealAuthor: HexKey,
        rumor: Event,
    ): Boolean {
        if (!MarmotDevicePairingKinds.isPairingKind(rumor.kind)) return false
        if (sealAuthor != signer.pubKey || rumor.pubKey != signer.pubKey) return true
        val message =
            try {
                PairingMessage.fromContent(rumor.kind, rumor.content)
            } catch (e: PairingMessageException) {
                Log.d(TAG) { "unreadable pairing rumor ${rumor.id.take(8)}: ${e.error}" }
                return true
            }
        onPairing(message, rumor.createdAt)
        return true
    }

    private suspend fun onPairing(
        message: PairingMessage,
        createdAt: Long,
    ) = locked {
        if (!started) {
            if (earlyPairing.size >= MAX_EARLY_PAIRING) earlyPairing.removeFirst()
            earlyPairing.addLast(message to createdAt)
            return@locked
        }
        handlePairing(message, createdAt)
        refreshState()
    }

    private suspend fun handlePairing(
        message: PairingMessage,
        createdAt: Long,
    ) {
        val now = clock()
        val mine = newDevice
        if (mine == null && message is PairingMessage.Cancel && endPendingLink(message.sessionId)) return
        if (mine != null && message.sessionId == mine.sessionId) {
            onNewDeviceMessage(mine, message, now)
        } else if ((mine == null && !groups.isMoving()) || message !is PairingMessage.Request) {
            // A device linking itself, or moving, answers no one else's request; everything else may be ours.
            onExistingDeviceMessage(message, createdAt, now)
        }
    }

    /**
     * After every Marmot ingest (group event or Welcome): publish what the device group queued,
     * and on a new device that just joined its device group, send the first Commit. With
     * [nostrGroupId], the group the event was for: a chat's event with nothing queued changes
     * nothing here, so it costs no device-group work.
     */
    suspend fun afterIngest(nostrGroupId: HexKey? = null) =
        locked {
            if (!started) return@locked
            val outboxQueued = publishOutbox()
            val deviceGroupMoved = nostrGroupId == null || groups.isDeviceGroup(nostrGroupId) || newDeviceState == NewDeviceLinkState.Joining
            if (!outboxQueued && !deviceGroupMoved) return@locked
            if (deviceGroupMoved) {
                runStep("first commit") { firstCommitIfJoined() }
                queueJoinedChats()
                queueSmallState()
            }
            queueImportedHistory()
            refreshState()
        }

    /**
     * Hands the app the history imported since the last call, after the lock is released. Already
     * written down as read ([importedReads]) before marmot-kmp stored it.
     */
    private fun queueImportedHistory() {
        val imported = groups.drainImportedHistory()
        if (imported.isEmpty()) return
        val show = onHistoryImported ?: return
        sends.add { show(imported) }
    }

    /** Hands the app the small state after the lock is released, so applying it can take its time. */
    private suspend fun queueSmallState() {
        val apply = onSmallState ?: return
        if (!groups.trust().trustsDeviceGroup) return
        val state = groups.smallState()
        if (state.items == lastSmallState) return
        lastSmallState = state.items
        sends.add { apply(state) }
    }

    private var lastSmallState: List<SmallStateItem>? = null

    private suspend fun firstCommitIfJoined() {
        if (!groups.firstCommitDue()) {
            val t = groups.trust()
            if (newDeviceState == NewDeviceLinkState.Joining && t.trustsDeviceGroup && !t.unlinked && t.move == null) newDeviceState = NewDeviceLinkState.Linked
            return
        }
        val moving = groups.isMoving()
        Log.d(TAG) { if (moving) "joined the device group this device moves to: sending the first Commit" else "joined the device group: sending the first Commit" }
        groups.applyStaged(groups.stageFirstCommit())
        newDeviceState = NewDeviceLinkState.Linked
        newDevice = null
        // A new device holds no small state: it broadcasts and asks its siblings for theirs at once
        // (MDK owes a broadcast to a device the last one was not made for; `account-sync.md` "Broadcasts").
        publishAll(groups.broadcastDue(clock(), start = true))
        // Hand the siblings private KeyPackages right away, so they can add this device to chats
        // (a moving device does once its move is made and the destination is the trusted group).
        if (!groups.isMoving()) publishAll(groups.topUpSiblings(clock()))
    }

    // =============================================================================================
    // New device
    // =============================================================================================

    /**
     * Starts linking this device to the account's others: publishes a fresh KeyPackage (the one the
     * existing device will add) and sends the Request. Watch [state]`.newDevice`.
     */
    suspend fun startLinkAsNewDevice(): NewDeviceLinkState =
        locked {
            check(started) { "start() first" }
            // A linked device may link again: that moves it to the answering device's group
            // (`device-group.md` "Moving between device groups"), one move at a time.
            check(!groups.isMoving()) { "This device is already moving to another device group" }
            // `On the removed device`: an unlinked device links again only as a new sign-in, after
            // deleting its local state for the account; never on its old slot.
            check(!groups.isUnlinked()) { "This device was unlinked: sign out and sign in again to link it" }
            newDevice?.cancel()?.let { publishPairing(it) }
            val relays = keyPackageRelays()
            // A device running a post-quantum suite links with its strongest one, as MDK does: a
            // device group's ciphersuite is the linked KeyPackage's (`device-group.md`). The link's
            // KeyPackage carries no device tag, even while this device is linked (a move): "Joining".
            val strongest = MlsCiphersuite.preferenceOrder(manager.supportedCiphersuites).first()
            val primary = if (strongest == MlsCiphersuite.DEFAULT.id) manager.generateLinkKeyPackageEvent(relays.toList()) else manager.generateKeyPackageEvent(relays.toList())
            check(transport.publishKeyPackage(primary)) { "No relay accepted the KeyPackage" }
            manager.confirmKeyPackagePublished(primary)
            val event =
                if (strongest == MlsCiphersuite.DEFAULT.id) {
                    primary
                } else {
                    manager.generateLinkKeyPackageEvent(relays.toList(), checkNotNull(MlsCiphersuite.fromId(strongest))).also {
                        check(transport.publishKeyPackage(it)) { "No relay accepted the KeyPackage" }
                        manager.confirmKeyPackagePublished(it)
                    }
                }
            val ref = KeyPackageUtils.decodeKeyPackage(Base64.decode(event.content)).reference().toHexKey()
            val session = NewDevicePairing.start(signer.pubKey, event.id, ref, clock())
            newDevice = session
            newDeviceAskedPostQuantum = MlsCiphersuite.fromId(strongest)?.isPostQuantum == true
            newDeviceState = NewDeviceLinkState.WaitingForAnswer
            publishPairing(session.requestMessage)
            refreshState()
            NewDeviceLinkState.WaitingForAnswer
        }

    private suspend fun onNewDeviceMessage(
        session: NewDevicePairing,
        message: PairingMessage,
        now: Long,
    ) {
        when (val event = session.receive(message, now)) {
            is NewDevicePairing.Event.Ignored -> {
                Log.d(TAG) { "new device ignored ${message.kind}: ${event.reason}" }
            }

            is NewDevicePairing.Event.Reveal -> {
                publishPairing(event.reveal)
                newDeviceState = session.code(now)?.let { code -> NewDeviceLinkState.Comparing(code.map(SasSymbol::of)) }
            }

            NewDevicePairing.Event.PeerConfirmed -> {}

            is NewDevicePairing.Event.Linked -> {
                publishPairing(event.confirm)
                groups.recordLink(event.link, now)
                newDeviceState = NewDeviceLinkState.Joining
            }

            is NewDevicePairing.Event.Ended -> {
                event.cancel?.let { publishPairing(it) }
                groups.cancelLink(session.sessionId)
                // A post-quantum Request the other device cannot link: that device needs the update
                // (MDK `UpdateOtherDevice`, mdk#4237).
                val reason = event.reason
                // A classical Request refused the same way, while this device could run the suite
                // but has it turned off: the other device is likely post-quantum (marmot-spec #565).
                val cannotLink = reason is PairingEndReason.Cancelled && reason.reason == CancelReason.CANNOT_LINK
                newDeviceState =
                    NewDeviceLinkState.Ended(
                        when {
                            cannotLink && newDeviceAskedPostQuantum -> DeviceLinkEndReason.UPDATE_OTHER_DEVICE
                            cannotLink && !MarmotCiphersuites.isPostQuantum(manager.supportedCiphersuites) -> DeviceLinkEndReason.OTHER_DEVICE_NEEDS_POST_QUANTUM
                            else -> DeviceLinkEndReason.of(reason)
                        },
                    )
                newDevice = null
            }
        }
    }

    /**
     * `device-group.md` "Joining": a Cancel for the pending link's session ends the link whether or not
     * this device still holds that session (a restart erased it). True when it ended one.
     */
    private suspend fun endPendingLink(sessionId: HexKey): Boolean {
        val pending = groups.trust().pendingLink ?: return false
        if (pending.link.sessionId != sessionId) return false
        groups.cancelLink(sessionId)
        Log.d(TAG) { "a Cancel ended the pending link of session ${sessionId.take(8)}" }
        if (newDeviceState == NewDeviceLinkState.Joining) newDeviceState = NewDeviceLinkState.Ended(DeviceLinkEndReason.CANCELLED_ELSEWHERE)
        return true
    }

    /** The user says both screens show the same seven emoji. */
    suspend fun confirmMatch(): NewDeviceLinkState =
        locked {
            val session = checkNotNull(newDevice) { "No link in progress" }
            val now = clock()
            when (val c = session.confirmMatch(now)) {
                NewDevicePairing.Confirmation.Waiting -> {
                    newDeviceState = NewDeviceLinkState.WaitingForOtherDevice
                }

                is NewDevicePairing.Confirmation.Linked -> {
                    publishPairing(c.confirm)
                    groups.recordLink(c.link, now)
                    newDeviceState = NewDeviceLinkState.Joining
                }
            }
            refreshState()
            checkNotNull(newDeviceState)
        }

    /** The user says the codes differ. */
    suspend fun rejectMatch() =
        locked {
            val session = newDevice ?: return@locked
            publishPairing(session.rejectMatch(clock()))
            newDeviceState = NewDeviceLinkState.Ended(DeviceLinkEndReason.CODES_DIFFER)
            newDevice = null
            refreshState()
        }

    /** The user gives up linking this device. */
    suspend fun cancelLink() =
        locked {
            val session = newDevice ?: return@locked
            session.cancel()?.let { publishPairing(it) }
            groups.cancelLink(session.sessionId)
            newDeviceState = NewDeviceLinkState.Ended(DeviceLinkEndReason.CANCELLED)
            newDevice = null
            refreshState()
        }

    // =============================================================================================
    // Existing device
    // =============================================================================================

    private suspend fun existingPairing(): ExistingDevicePairing = existing ?: ExistingDevicePairing(signer.pubKey, groups.trust().ownSlot).also { existing = it }

    private suspend fun onExistingDeviceMessage(
        message: PairingMessage,
        createdAt: Long,
        now: Long,
    ) {
        val t = groups.trust()
        if (t.unlinked || t.pendingLink != null) return
        val pairing = existingPairing()
        when (val event = pairing.receive(message, createdAt, now)) {
            is ExistingDevicePairing.Event.Ignored -> {
                Log.d(TAG) { "existing device ignored ${message.kind}: ${event.reason}" }
            }

            is ExistingDevicePairing.Event.Requested -> {
                val request = message as PairingMessage.Request
                val prompt = Prompt(request, createdAt)
                prompts[event.sessionId] = prompt
                answer(pairing, prompt, now)
            }

            is ExistingDevicePairing.Event.CodeReady -> {
                val prompt = prompts[event.sessionId] ?: return
                prompt.state = comparingState(pairing, event.sessionId, now) ?: prompt.state
            }

            is ExistingDevicePairing.Event.Linked -> {
                val prompt = prompts[event.link.sessionId] ?: return
                prompt.state =
                    try {
                        approveConfirmedLink(event.link, prompt, now)
                        // Not Linked yet: nothing may be committed, and only the new device's first
                        // Commit makes the link (MDK `decide_device_links`); [refreshState] follows it.
                        DeviceLinkPrompt.State.Linking
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w(TAG, "adding the confirmed device failed", e)
                        DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.LINK_FAILED)
                    }
            }

            is ExistingDevicePairing.Event.Ended -> {
                event.cancel?.let { publishPairing(it) }
                prompts[event.sessionId]?.state = DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.of(event.reason))
            }
        }
    }

    private fun markCompeting(now: Long) {
        val live =
            existing
                ?.liveRequests(now)
                ?.map { it.sessionId }
                ?.toSet()
                .orEmpty()
        prompts.forEach { (id, p) -> if (id in live && p.state !is DeviceLinkPrompt.State.Ended) p.state = DeviceLinkPrompt.State.CompetingRequests }
    }

    /** Fetches and checks the KeyPackage the request names, then answers it. */
    private suspend fun answer(
        pairing: ExistingDevicePairing,
        prompt: Prompt,
        now: Long,
    ) {
        val request = prompt.request
        // This device's own Request (an echo, or one from an earlier run of a per-command front end):
        // its KeyPackage may be replaced on the relays already, so recognise it by the ref.
        if (groups.trust().linkedKeyPackageRef == request.keyPackageRef ||
            manager.keyPackageRotationManager.findBundleByRef(request.keyPackageRef.hexToByteArray()) != null
        ) {
            prompts.remove(request.sessionId)
            pairing.cancel(request.sessionId)
            return
        }
        val known = prompt.keyPackage
        if (known != null) return answerWith(pairing, prompt, known, now)
        // Fetched outside the lock; not on our relays yet (the new device may still be publishing
        // it): a later tick tries again.
        val sessionId = request.sessionId
        if (!fetching.add(sessionId)) return
        sends.add {
            val fetched = runCatchingCancellable { transport.fetchOwnKeyPackage(request.keyPackageEventId) }.getOrNull()
            // A KeyPackage of another suite sits in a derived slot: the account's primaries say whose.
            val accountKeyPackages =
                if (fetched != null && fetched.mlsCiphersuite() != MlsCiphersuite.DEFAULT.code) {
                    runCatchingCancellable { transport.ownKeyPackages() }.getOrNull().orEmpty()
                } else {
                    emptyList()
                }
            locked {
                fetching.remove(sessionId)
                if (fetched != null && existing === pairing && prompts[sessionId] === prompt && prompt.state == DeviceLinkPrompt.State.Preparing) {
                    answerWith(pairing, prompt, fetched, clock(), accountKeyPackages)
                    refreshState()
                }
            }
        }
    }

    private suspend fun answerWith(
        pairing: ExistingDevicePairing,
        prompt: Prompt,
        keyPackage: KeyPackageEvent,
        now: Long,
        accountKeyPackages: List<KeyPackageEvent> = emptyList(),
    ) {
        val request = prompt.request
        val matches =
            keyPackage.pubKey == signer.pubKey &&
                runCatching { KeyPackageUtils.decodeKeyPackage(Base64.decode(keyPackage.content)).reference().toHexKey() }.getOrNull() == request.keyPackageRef
        // The roster slot: a 0x0001 KeyPackage's own, another suite's the primary slot it derives
        // from (`device-group.md`, "Sign-ins"), so this device's own sign-in reads as its own too.
        val slot = prompt.slot ?: KeyPackageUtils.canonicalSlot(keyPackage, accountKeyPackages + keyPackage)
        val ownOrLinked = slot != null && (slot == groups.trust().ownSlot || groups.roster()?.device(slot) != null)
        if (matches && ownOrLinked) {
            // This device's own Request (an echo, or one from an earlier run of a per-command front
            // end), or a device already in the roster: not a request to answer, and it must not
            // count as a competing one.
            prompts.remove(request.sessionId)
            pairing.cancel(request.sessionId)
            return
        }
        if (!matches || slot == null) {
            Log.w(TAG) { "link request ${request.sessionId.take(8)} names a KeyPackage this account cannot find, that does not match, or whose primary slot is missing" }
            prompt.state = DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.CANNOT_LINK)
            pairing.cancel(request.sessionId)
            return
        }
        // The device group runs on the linked KeyPackage's ciphersuite: one this device does not run,
        // or not its device group's, cannot be linked here (mdk#4237). The new device hears
        // `cannot_link`; this one says which device to update.
        val suite = keyPackage.mlsCiphersuite()?.let { MlsCiphersuite.fromCode(it) }
        val decoded = runCatching { KeyPackageUtils.decodeKeyPackage(Base64.decode(keyPackage.content)) }.getOrNull()
        val refusal =
            when {
                suite == null -> MarmotDeviceGroupManager.LinkRefusal.CANNOT_LINK

                // Before answering, as MDK: a full roster, a rejected or listed slot, a KeyPackage the
                // device group cannot take.
                else -> groups.linkRefusal(suite, decoded, slot)
            }
        if (refusal != null) {
            Log.w(TAG) { "link request ${request.sessionId.take(8)} names a ${keyPackage.mlsCiphersuite()} KeyPackage this device cannot link: $refusal" }
            prompt.state = DeviceLinkPrompt.State.Ended(endReasonOf(refusal, suite))
            pairing.refuse(request.sessionId)?.let { publishPairing(it) }
            return
        }
        prompt.keyPackage = keyPackage
        prompt.slot = slot
        if (pairing.competingRequests(now)) {
            markCompeting(now)
            return
        }
        try {
            publishPairing(pairing.answer(request.sessionId, ExistingDevicePairing.PublishedKeyPackage(keyPackage.id, request.keyPackageRef), now))
        } catch (e: PairingException) {
            prompt.state =
                when (e.error) {
                    PairingError.COMPETING_REQUESTS -> DeviceLinkPrompt.State.CompetingRequests
                    PairingError.RATE_LIMITED -> DeviceLinkPrompt.State.RateLimited(e.retryAt ?: now)
                    PairingError.EXPIRED -> DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.TIMED_OUT)
                    else -> DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.CANNOT_LINK)
                }
        }
    }

    /**
     * The reason the user reads for a [refusal] of a Request at [requested]: which device to change,
     * and whether this account's post-quantum setting here can do it (marmot-spec #565: a device
     * group keeps its suite; a new one is founded on this device's strongest).
     */
    private suspend fun endReasonOf(
        refusal: MarmotDeviceGroupManager.LinkRefusal,
        requested: MlsCiphersuite?,
    ): DeviceLinkEndReason {
        val groupSuite = MarmotPostQuantumSuite.deviceGroupCiphersuite(manager)
        return when (refusal) {
            // Only without a device group: this device would found a post-quantum one.
            MarmotDeviceGroupManager.LinkRefusal.UPDATE_NEW_DEVICE -> {
                DeviceLinkEndReason.NEW_DEVICE_CLASSICAL
            }

            MarmotDeviceGroupManager.LinkRefusal.UPDATE_THIS_DEVICE -> {
                DeviceLinkEndReason.UPDATE_THIS_DEVICE
            }

            MarmotDeviceGroupManager.LinkRefusal.CANNOT_LINK -> {
                when {
                    requested == null || groupSuite == null -> DeviceLinkEndReason.CANNOT_LINK
                    groupSuite.isPostQuantum && !requested.isPostQuantum -> DeviceLinkEndReason.UPDATE_NEW_DEVICE
                    !groupSuite.isPostQuantum && requested.isPostQuantum -> DeviceLinkEndReason.CLASSICAL_DEVICE_GROUP
                    else -> DeviceLinkEndReason.CANNOT_LINK
                }
            }
        }
    }

    private fun comparingState(
        pairing: ExistingDevicePairing,
        sessionId: HexKey,
        now: Long,
    ): DeviceLinkPrompt.State.Comparing? = pairing.code(sessionId, now)?.let { DeviceLinkPrompt.State.Comparing(it.map(SasSymbol::of), pairing.canOfferLink(sessionId, now)) }

    /**
     * The user compared the codes on both screens and links the new device as [label]. Sends the
     * Confirm; the device is added once the new device's own Confirm verifies.
     */
    suspend fun approveLink(
        sessionId: HexKey,
        label: String,
        /** The new device's roster settings (`DeviceEntryV1`): add it to every chat, bring their history. */
        settings: Int = DEFAULT_LINK_SETTINGS,
    ) = locked {
        val pairing = checkNotNull(existing) { "No link request" }
        val prompt = checkNotNull(prompts[sessionId]) { "No link request $sessionId" }
        val now = clock()
        check(pairing.canOfferLink(sessionId, now)) { "This request cannot be linked now" }
        // The device group runs on the confirmed KeyPackage's ciphersuite.
        val suite = prompt.keyPackage?.mlsCiphersuite()?.let { MlsCiphersuite.fromCode(it) } ?: MlsCiphersuite.DEFAULT
        val (groupId, key) = groups.confirmTarget(suite)
        prompt.label = label
        prompt.settings = settings
        publishPairing(pairing.confirmLink(sessionId, groupId, key, now))
        prompt.state = DeviceLinkPrompt.State.Linking
        refreshState()
    }

    /** The user says the codes differ, or dismisses the request. */
    suspend fun rejectLink(sessionId: HexKey) =
        locked {
            val pairing = existing ?: return@locked
            val prompt = prompts[sessionId] ?: return@locked
            val now = clock()
            val cancel = if (prompt.state is DeviceLinkPrompt.State.Comparing) pairing.rejectLink(sessionId, now) else pairing.cancel(sessionId)
            cancel?.let { publishPairing(it) }
            prompt.state = DeviceLinkPrompt.State.Ended(if (cancel?.reason == CancelReason.MISMATCHED_CODE) DeviceLinkEndReason.CODES_DIFFER else DeviceLinkEndReason.CANCELLED)
            refreshState()
        }

    private suspend fun approveConfirmedLink(
        link: ConfirmedLink,
        prompt: Prompt,
        now: Long,
    ) {
        val keyPackage = checkNotNull(prompt.keyPackage)
        val slot = checkNotNull((prompt.slot ?: keyPackage.dTag()).takeIf { it.isNotEmpty() }) { "The KeyPackage has no slot" }
        val applied = groups.applyStaged(groups.approve(link, Base64.decode(keyPackage.content), slot, prompt.label, now, settings = prompt.settings))
        prompt.approved = true
        applied.welcome?.let { welcome -> publishLinkWelcome(MarmotDeviceGroupManager.LinkWelcome(slot, welcome)) }
        Log.d(TAG) { "approved ${slot.take(8)} into the device group; ${if (applied.event == null && applied.welcome == null) "no relay confirmed the Add yet; it is retried" else "Welcome sent"}" }
    }

    /** Publishes a link's Welcome; once a relay took it, marmot-kmp stops publishing it again. */
    private fun publishLinkWelcome(welcome: MarmotDeviceGroupManager.LinkWelcome) {
        sends.add {
            if (transport.publishToSelf(welcome.welcome.giftWrapEvent)) {
                mutex.withLock { groups.linkWelcomeDelivered(welcome.slot) }
            } else {
                Log.w(TAG) { "no relay took the link Welcome for ${welcome.slot.take(8)}; it is published again" }
            }
        }
    }

    /**
     * Follows each link this device approved until the new device decides it: retries an Add no
     * relay confirmed and republishes a Welcome no relay took (MDK republishes every 5 s). Cheap when
     * nothing waits; a front end calls it every few seconds while a prompt is [DeviceLinkPrompt.State.Linking].
     */
    suspend fun followLinks() =
        locked {
            if (!started) return@locked
            runStep("follow links") { groups.linkWelcomesDue(clock()).forEach { publishLinkWelcome(it) } }
            refreshState()
        }

    // =============================================================================================
    // Timers
    // =============================================================================================

    /**
     * Runs every due device-group duty: call on a timer (about once a minute) and after a sync.
     * Nothing runs once a sibling unlinked this device (MDK's `maintenance_passes`).
     */
    suspend fun tick() =
        locked {
            if (!started) return@locked
            val now = clock()
            runStep("pairing expiry") { expirePairing(now) }
            val t = groups.trust()
            if (!t.unlinked && t.trustsDeviceGroup) {
                runStep("refresh") { groups.refresh() }
                runStep("first commit") { firstCommitIfJoined() }
                runStep("heartbeat") {
                    groups.heartbeatDue(now)?.let { heartbeat ->
                        sends.add { if (transport.publishGroupEvent(heartbeat)) mutex.withLock { groups.heartbeatSent(heartbeat, now) } }
                    }
                }
                runStep("follow links") { groups.linkWelcomesDue(now).forEach { publishLinkWelcome(it) } }
                runStep("deadlines") { groups.checkLinkDeadlines(now)?.let { groups.applyStaged(it) } }
                runStep("inactivity") {
                    val fetched = deviceGroupFetched?.invoke() ?: true
                    groups.stageInactivity(now, fetched)?.let { groups.applyStaged(it) }
                }
                runStep("removed records") { groups.expireRemovedRecords(now)?.let { groups.applyStaged(it) } }
                runStep("departures") { removeDepartures(now) }
                // A removal a fork dropped is made again; a rejection the roster lacks is committed again.
                runStep("removal redrive") { groups.stageRemovalRedrive(now)?.let { groups.applyStaged(it) } }
                runStep("rejections") { groups.stageRejectionRedrive()?.let { groups.applyStaged(it) } }
                // Every device, whoever decided the removal, takes gone devices out of its chats.
                runStep("gone devices") { publishAll(groups.removeGoneDevicesFromChats()) }
                runStep("slot deletions") { queueSlotDeletions(now) }
                // Before the top-up: a linked device that takes the account's key issues its private
                // KeyPackages under it (kind 478, `account-identity-proof-v3.md` "Account seed
                // transfer"). A repeat counts only once a relay took the send.
                runStep("account pq seed") {
                    groups.accountPqSeedSendsDue(now).forEach { send ->
                        sends.add {
                            if (transport.publishGroupEvent(send.event)) {
                                mutex.withLock { groups.accountPqSeedSent(send.slot, clock()) }
                                Log.i(TAG) { "sent the account's post-quantum key to ${send.slot.take(8)}" }
                            } else {
                                Log.w(TAG) { "no relay took the account key for ${send.slot.take(8)}; next pass tries again" }
                            }
                        }
                    }
                }
                runStep("top up") { publishAll(groups.topUpSiblings(now)) }
                runStep("new devices") { addNewDeviceToChatsAndReport(now) }
                runStep("gap fill") {
                    val fill = groups.fillMissingChats(now)
                    publishAll(fill.claims)
                    fill.adds.forEach { publishSiblingAdd(it, now) }
                }
                // Private KeyPackages a sibling owes this device: at most hourly per (sibling, suite).
                runStep("key package requests") { publishAll(groups.keyPackageRequestsDue(now)) }
                // After the Adds above: each sibling they brought into a chat gets its history.
                runStep("history") { publishAll(groups.historyDeliveries(now)) }
                runStep("kept history") {
                    groups.importKeptHistory(now)
                    queueImportedHistory()
                }
                runStep("own entry") { groups.stageOwnEntryRefresh()?.let { groups.applyStaged(it) } }
                // A rename a fork dropped is made again; a move made finishes in both groups; a
                // sibling that moved away leaves this roster.
                runStep("rename recovery") { groups.stageEditRecovery()?.let { groups.applyStaged(it) } }
                runStep("move") { groups.stageMoveFollowUp()?.let { groups.applyStaged(it) } }
                runStep("moved sibling") { groups.stageMovedCleanup()?.let { groups.applyStaged(it) } }
                runStep("sibling welcome repairs") { publishAll(groups.siblingWelcomeRepairs(now)) }
                runStep("broadcast") { publishAll(groups.broadcastDue(now)) }
                // Each chat's retag comes 0 to 15 minutes after it is first seen, one a pass (MDK).
                runStep("retag") { publishAll(groups.retagOwnLeaves(now)) }
                // As admin, turn 0x800d on where it can go on, after 0 to 15 minutes, one a pass (MDK).
                runStep("account devices") { groups.accountDevicesActivationsDue(now) }
            }
            if (!t.unlinked && signInSchedule.isDue(now)) {
                // Not due again until this one reports (or a retry, if it fails).
                signInSchedule.ran(now, reached = true)
                queueSignInCheck()
            }
            // Outside the lock, after the sends: a backup pass uploads and fetches.
            if (backups != null) sends.add { backupPass(now) }
            runStep("outbox") { publishOutbox() }
            refreshState()
            lastTickAt = now
        }

    private suspend fun expirePairing(now: Long) {
        newDevice?.let { session ->
            session.expire(now)?.let { cancel ->
                publishPairing(cancel)
                groups.cancelLink(session.sessionId)
                newDeviceState = NewDeviceLinkState.Ended(DeviceLinkEndReason.TIMED_OUT)
                newDevice = null
            }
        }
        existing?.let { pairing ->
            pairing.expire(now).forEach { cancel ->
                publishPairing(cancel)
                prompts[cancel.sessionId]?.state = DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.TIMED_OUT)
            }
            prompts.forEach { (id, p) ->
                if (p.state is DeviceLinkPrompt.State.Comparing) comparingState(pairing, id, now)?.let { p.state = it }
            }
            // A request whose KeyPackage was not found yet, or held back while another was live,
            // is answered once it can be.
            val live =
                pairing
                    .liveRequests(now)
                    .filter { !it.answered }
                    .map { it.sessionId }
                    .toSet()
            prompts.values
                .filter { it.request.sessionId in live && (it.state == DeviceLinkPrompt.State.Preparing || it.state == DeviceLinkPrompt.State.CompetingRequests) }
                .forEach { answer(pairing, it, now) }
        }
        // A finished prompt stays a while for the screen that shows its outcome, then goes.
        prompts.entries.removeAll { (_, p) ->
            (p.state is DeviceLinkPrompt.State.Ended || p.state == DeviceLinkPrompt.State.Linked) && now - p.requestedAt > FINISHED_PROMPT_KEPT_SECS
        }
        // A link this device waits on that its Welcome never answered.
        groups.trust().pendingLink?.let { pending ->
            if (now >= pending.waitUntil) {
                groups.cancelLink(pending.link.sessionId)
                if (newDeviceState == NewDeviceLinkState.Joining) newDeviceState = NewDeviceLinkState.Ended(DeviceLinkEndReason.TIMED_OUT)
            }
        }
    }

    /** For every device this one approved whose link is made: add it to the chats, and report what it can expect. */
    private suspend fun addNewDeviceToChatsAndReport(now: Long) {
        val t = groups.trust()
        var order: List<HexKey>? = null
        for (approval in t.approvals) {
            if (approval.outcome != DeviceGroupTrust.Outcome.MADE) continue
            val chats =
                order ?: (
                    try {
                        chatListOrder?.invoke()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w(TAG, "could not read the chat list's order", e)
                        null
                    } ?: emptyList()
                ).also { order = it }
            // One Add per pass, MDK #4459's cooldown between them ([nextTickDelayMs] comes back for the next).
            groups.pacedAddNewDeviceToChats(approval.slot, now, chats).forEach { publishSiblingAdd(it, now) }
        }
        // The chat inventory each new device can expect, again when it changes or after a backoff.
        publishAll(groups.inventoriesDue(now))
    }

    /** Fetches this account's KeyPackages outside the lock, then classifies them. */
    private fun queueSignInCheck() {
        sends.add {
            val read = transport.ownKeyPackageRead()
            locked {
                if (read == null) {
                    signInSchedule.ran(clock(), reached = false)
                } else {
                    runStep("sign-ins") { recordSignIns(read) }
                }
                refreshState()
            }
        }
    }

    /**
     * Something hints at a sign-in (a live KeyPackage of this account, a Welcome naming one this
     * device did not publish): check soon, at most once a minute. Before the first check it counts for
     * nothing. The read is the evidence, never the hint.
     */
    suspend fun nudgeSignInCheck() = mutex.withLock { signInSchedule.nudge(clock()) }

    /**
     * Reads the account's KeyPackages for sign-ins now, because the front end asks (MDK
     * `check_sign_ins_now`), and restarts [signInSchedule] from this check. For a front end that
     * runs a process per command (`amy`): it never lives past the first check's 5 to 45 s startup
     * delay, so without this it would never take its baseline or list a new sign-in. False when
     * no relay answered the read (the schedule is left alone, as MDK does) or the check could not
     * run (not started, or this device is unlinked).
     */
    suspend fun checkSignInsNow(): Boolean {
        val runnable = mutex.withLock { started && !groups.trust().unlinked }
        if (!runnable) return false
        val read = transport.ownKeyPackageRead() ?: return false
        return locked {
            var ok = false
            runStep("sign-ins") {
                recordSignIns(read)
                ok = true
            }
            refreshState()
            ok
        }
    }

    private suspend fun recordSignIns(read: DeviceGroupSignIns.Read) {
        val now = clock()
        // This device's own publications on the relays date its last KeyPackage refresh ([keyRefreshOverdue]).
        read.events.filterIsInstance<KeyPackageEvent>().filter { manager.ownsKeyPackage(it) }.forEach { kp ->
            lastKeyPackagePublication[kp.dTag()] = maxOf(kp.createdAt, lastKeyPackagePublication[kp.dTag()] ?: 0)
        }
        // Answers an older version kept by slot ("That was me") become Not now.
        signIns.importNotNow(acceptedSignIns)
        val result = signIns.check(read, now)
        signInSchedule.ran(now, reached = true, complete = read.complete)
        signInsChecked = true
        lastSignIns = result.signIns.map { SignIn.of(it) }
        compromiseWarning = signIns.compromiseWarning(now).map { CompromiseWarningItem.of(it) }
        if (!result.ownSlot.isEmpty && !groups.trust().unlinked) fixOwnSlot(result.ownSlot, now)
    }

    /**
     * `A publication the device did not make`: replace what someone else put in this device's slot
     * with a newer KeyPackage of its own (announced first, as any), delete by id what is dated too far
     * ahead to outrank, and refill a slot a deletion emptied. A slot that held only a far-future
     * publication is republished once a relay accepted its deletion, not before (MDK
     * `replace_foreign_slot_publications_for`): until then a newer KeyPackage of ours could not
     * outrank it.
     */
    private suspend fun fixOwnSlot(
        action: DeviceGroupSignIns.OwnSlotAction,
        now: Long,
    ) {
        if (action.deleteById.isNotEmpty()) {
            val foreign = action.deleteById
            val afterDeletion = action.republishAfterDeletion
            foreign.forEach { Log.w(TAG) { "deleting a KeyPackage this device did not make from its slot: ${it.id.take(8)}" } }
            sends.add {
                val deletion = signer.sign(DeletionRequestEvent.buildForVersionOnly(foreign))
                if (!transport.publishOwnEvent(deletion)) {
                    Log.w(TAG) { "no relay accepted the deletion of ${foreign.joinToString { it.id.take(8) }}; its replacement waits for the next check" }
                } else if (afterDeletion.isNotEmpty()) {
                    locked { if (!groups.trust().unlinked) republishInOwnSlot(afterDeletion, action.refill) }
                }
            }
        }
        republishInOwnSlot(action.republish, action.refill)
    }

    /**
     * When each suite's replacement in this device's own slot was minted, while no relay has yet
     * accepted or refused it. Under [mutex].
     */
    private val ownSlotRepublishing = HashMap<Int, Long>()

    /**
     * Publishes a new KeyPackage of each of [suites] in this device's own slot, announced first, as
     * any. A suite whose last replacement is still on its way is skipped: while the foreign
     * publication stays newest (a relay slow to take ours, or serving it again), every check would
     * otherwise mint another KeyPackage and stage another announcement. Under [mutex].
     */
    private suspend fun republishInOwnSlot(
        suites: Set<Int>,
        refill: Boolean,
    ) {
        val relays = keyPackageRelays().toList()
        val now = clock()
        ownSlotRepublishing.values.removeAll { now - it >= OWN_SLOT_REPUBLISH_PENDING_SECS }
        // The primary first: a secondary suite's KeyPackage pairs only with a primary that lists it.
        for (suite in suites.sortedBy { if (it == MlsCiphersuite.DEFAULT.id) 0 else 1 }) {
            val ciphersuite = MlsCiphersuite.fromId(suite) ?: continue
            if (suite in ownSlotRepublishing) {
                Log.d(TAG) { "this device's replacement KeyPackage (${ciphersuite.code}) is still on its way; not minting another" }
                continue
            }
            val event = if (suite == MlsCiphersuite.DEFAULT.id) manager.generateKeyPackageEvent(relays) else manager.generateKeyPackageEvent(relays, ciphersuite)
            if (groups.trust().trustsDeviceGroup) {
                val ref = KeyPackageUtils.decodeKeyPackage(Base64.decode(event.content)).reference().toHexKey()
                if (groups.announcementNeeded(ref)) groups.applyStaged(groups.stageAnnouncement(ref))
            }
            ownSlotRepublishing[suite] = now
            sends.add {
                try {
                    if (transport.publishKeyPackage(event)) {
                        manager.confirmKeyPackagePublished(event)
                        if (refill) mutex.withLock { signIns.ownSlotRefilled(clock()) }
                        Log.i(TAG) { "republished this device's KeyPackage (${ciphersuite.code}) in its own slot" }
                    } else {
                        Log.w(TAG) { "no relay accepted this device's replacement KeyPackage" }
                    }
                } finally {
                    withContext(NonCancellable) { mutex.withLock { if (ownSlotRepublishing[suite] == now) ownSlotRepublishing.remove(suite) } }
                }
            }
        }
    }

    private var lastSignIns: List<SignIn> = emptyList()

    /** Slots whose sign-in this device's user said was theirs ("That was me", the spec's Not now). */
    private val acceptedSignIns = HashSet<HexKey>()

    private suspend fun loadSignInAnswers() {
        val bytes =
            try {
                signInAnswers?.load(SIGN_IN_ANSWERS)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "could not read the sign-in answers", e)
                null
            } ?: return
        bytes
            .decodeToString()
            .split('\n')
            .filter { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            .forEach { acceptedSignIns.add(it) }
    }

    /**
     * "That was me" (the spec's Not now) for the sign-in in [slot]: it stays listed, marked as this
     * user's, and is never asked about again on this device, restarts included. Nothing goes to the
     * roster: this answer is each device's own (`device-group.md` "Answers"). False when it could not
     * be saved.
     */
    suspend fun acceptSignIn(slot: HexKey): Boolean =
        locked {
            acceptedSignIns.add(slot)
            val saved =
                try {
                    signIns.notNow(slot)
                    true
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "could not save the sign-in answer", e)
                    false
                }
            lastSignIns = signIns.signIns().map { SignIn.of(it) }
            refreshState()
            saved
        }

    /** Ends a sign-in prompt another device already answered (linked or rejected it). */
    suspend fun dismissSignIn(slot: HexKey) =
        locked {
            signIns.dismiss(slot)
            lastSignIns = signIns.signIns().map { SignIn.of(it) }
            refreshState()
        }

    /** Dismisses the compromise warning on this device: what it gathers now counts as seen; other devices' stay. */
    suspend fun dismissCompromiseWarning() =
        locked {
            signIns.dismissCompromiseWarning(clock())
            compromiseWarning = signIns.compromiseWarning(clock()).map { CompromiseWarningItem.of(it) }
            refreshState()
        }

    /** The user saw the "This device was unlinked" notice: it stays dismissed after a restart. */
    suspend fun dismissUnlinked() = updateNotices { it.copy(unlinkedSeen = true) }

    /** The user waved off the offer to link this device with the account's others. */
    suspend fun dismissLinkOffer() = updateNotices { it.copy(linkOfferDismissed = true) }

    private suspend fun updateNotices(change: (DeviceNotices) -> DeviceNotices) =
        locked {
            notices = change(notices)
            runStep("notices") { notices.save(signInAnswers) }
            refreshState()
        }

    /**
     * `Explicit local reset`: discards this device's copy of its device group and its link-bound state
     * (its chats and account stay), so it can link afresh, as after being unlinked. Removes no device
     * from any group. Any link in progress here ends.
     */
    suspend fun resetLocalCopy() =
        locked {
            newDevice?.cancel()?.let { publishPairing(it) }
            newDevice = null
            newDeviceState = null
            prompts.clear()
            existing = null
            groups.resetLocalCopy()
            notices = notices.copy(unlinkedSeen = false, linkOfferDismissed = false)
            runStep("notices") { notices.save(signInAnswers) }
            refreshState()
        }

    // =============================================================================================
    // Devices
    // =============================================================================================

    /**
     * Removes a sibling ([slot]) from the device group, takes its leaves out of every chat, and
     * deletes its KeyPackage slot (`device-group.md` "Removing a device"). False when no relay
     * confirmed the removal Commit: nothing changed, and the slot is kept.
     */
    suspend fun removeDevice(slot: HexKey): Boolean =
        locked {
            val now = clock()
            require(slot != groups.trust().ownSlot) { "Sign out to remove this device" }
            val applied = groups.applyStaged(groups.stageRemoveDevice(slot, now))
            if (applied.event == null) {
                Log.w(TAG) { "no relay confirmed the removal of ${slot.take(8)}" }
                refreshState()
                return@locked false
            }
            publishAll(groups.removeGoneDevicesFromChats())
            queueSlotDeletions(now)
            refreshState()
            true
        }

    /**
     * `Its siblings` (`Signing out`): a sibling the roster lists as `leaving` is removed as if the
     * user decided to, after a random delay of up to [LEAVING_JITTER_SECS] from when this device first
     * saw it leaving, so the siblings seldom commit the same removal (MDK `sign_out.rs`).
     */
    private suspend fun removeDepartures(now: Long) {
        val leaving = groups.pendingDepartures()
        departuresSeen.keys.retainAll(leaving.toSet())
        for (slot in leaving) {
            val due = departuresSeen.getOrPut(slot) { now + jitter(0, LEAVING_JITTER_SECS) }
            if (now < due) continue
            groups.applyStaged(groups.stageRemoveDevice(slot, now))
            departuresSeen.remove(slot)
        }
    }

    /** When each `leaving` sibling is due for removal ([removeDepartures]). */
    private val departuresSeen = HashMap<HexKey, Long>()

    /**
     * `The removed device's slot`: the deletions of every device this one decided to remove whose
     * slots are not withdrawn yet, primary and derived secondary slots, each sent again until a relay
     * accepts it. Sent once the lock is released.
     */
    private suspend fun queueSlotDeletions(now: Long) {
        val due = groups.removedSlotDeletionsDue(now)
        if (due.isEmpty()) return
        sends.add {
            for (deletion in due) {
                val accepted = runCatchingCancellable { transport.publishOwnEvent(deletion.event) }.getOrDefault(false)
                if (accepted) {
                    mutex.withLock { groups.removedSlotDeleted(deletion.slot, clock()) }
                } else {
                    Log.w(TAG) { "no relay accepted the deletion of slot ${deletion.slot.take(8)}; next pass tries again" }
                }
            }
        }
    }

    /**
     * Signs this device out through its siblings: they remove it (`leaving`). False when no relay
     * confirmed the Commit, so the siblings will not hear of it. [signOut] runs the whole sign-out.
     */
    suspend fun signOutThroughSiblings(): Boolean =
        locked {
            val applied = groups.applyStaged(groups.stageSignOut())
            refreshState()
            applied.event != null
        }

    /** What [signOut] did, for the caller to tell its user. */
    data class SignOutReport(
        val route: MarmotDeviceGroupManager.SignOutRoute,
        /** Whether the siblings heard the `leaving` Commit, so they take this device out of the device group. */
        val leavingConfirmed: Boolean,
        /** Chats a sibling takes this device out of, which it did not leave itself. */
        val leftToSiblings: Set<HexKey>,
        /** Chats this device left with a SelfRemove a relay accepted. */
        val left: Set<HexKey>,
        /** Chats it could not leave (the account is their last admin, or no relay took the SelfRemove). */
        val notLeft: Set<HexKey>,
        /** Whether a relay accepted the deletion of this device's own KeyPackage slots. */
        val slotsDeleted: Boolean,
    )

    /**
     * `device-group.md` "Signing out", before the caller deletes the account's local state. Through
     * its siblings when the roster lists another `active` or `inactive` device: the `leaving` Commit,
     * waited for about [leavingWaitMs]; once confirmed, every chat but those a sibling takes it out of
     * is left with a SelfRemove; otherwise, or on its own, every chat is. Then its own slots, primary
     * and derived, are deleted. An unlinked device leaves nothing and deletes nothing. A removal that
     * reaches it meanwhile does not unlink it.
     */
    suspend fun signOut(leavingWaitMs: Long = SIGN_OUT_LEAVING_WAIT_MS): SignOutReport {
        val route = locked { if (started) groups.signOutRoute() else MarmotDeviceGroupManager.SignOutRoute.ON_ITS_OWN }
        if (route == MarmotDeviceGroupManager.SignOutRoute.UNLINKED) return SignOutReport(route, false, emptySet(), emptySet(), emptySet(), false)
        groups.beginSignOut()
        val confirmed =
            route == MarmotDeviceGroupManager.SignOutRoute.THROUGH_SIBLINGS &&
                (
                    try {
                        withTimeoutOrNull(leavingWaitMs) { signOutThroughSiblings() } == true
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w(TAG, "the leaving Commit failed; leaving every chat instead", e)
                        false
                    }
                )
        if (route == MarmotDeviceGroupManager.SignOutRoute.THROUGH_SIBLINGS && !confirmed) Log.w(TAG) { "could not ask the siblings to take this device out; it leaves every chat itself" }
        val leftToSiblings = if (confirmed) mutex.withLock { groups.chatsLeftToSiblings() } else emptySet()
        // The slots go before the chats: the caller bounds the whole sign-out, and chats on relays
        // that never answer could use it up, leaving a KeyPackage others invite that nobody holds.
        val slotsDeleted = runCatchingCancellable { deleteOwnSlots() }.getOrDefault(false)
        val chats = manager.activeGroupIds().filter { !isDeviceGroup(it) && it !in leftToSiblings }
        val outcomes = leaveAll(chats)
        val left = outcomes.filterValues { it }.keys
        val notLeft = outcomes.filterValues { !it }.keys
        return SignOutReport(route, confirmed, leftToSiblings, left, notLeft, slotsDeleted)
    }

    /**
     * Leaves each of [chats] with its SelfRemove alone (no decline, which would take the siblings out
     * too), up to [SIGN_OUT_PARALLEL_LEAVES] publishing at once, so each chat's relays waiting out
     * their timeout do not add up. Whether each was left.
     */
    private suspend fun leaveAll(chats: List<HexKey>): Map<HexKey, Boolean> {
        val permits = Semaphore(SIGN_OUT_PARALLEL_LEAVES)
        return coroutineScope {
            chats
                .map { chat ->
                    async {
                        chat to
                            permits.withPermit {
                                runCatchingCancellable {
                                    manager.leave(chat).selfRemove?.let { transport.publishGroupEvent(it) } ?: true
                                }.onFailure { Log.w(TAG, "could not leave ${chat.take(8)} while signing out", it) }.getOrDefault(false)
                            }
                    }
                }.awaitAll()
                .toMap()
        }
    }

    /** `foundation/key-packages.md` "Stopping publication": this device's primary and derived slots go. */
    private suspend fun deleteOwnSlots(): Boolean {
        val slot = groups.trust().ownSlot
        val deletion =
            signer.sign(
                eventTemplate<DeletionRequestEvent>(DeletionRequestEvent.KIND, "", clock() + KeyPackageUtils.MAX_FUTURE_SKEW_SECONDS) {
                    groups.removedDeviceSlots(slot).forEach { add(arrayOf("a", "${KeyPackageEvent.KIND}:${signer.pubKey}:$it")) }
                    add(arrayOf("k", KeyPackageEvent.KIND.toString()))
                },
            )
        val accepted = transport.publishOwnEvent(deletion)
        if (!accepted) Log.w(TAG) { "no relay accepted the deletion of this device's slots" }
        return accepted
    }

    /**
     * Starts the device group's work over when its record cannot be read ([MarmotDevicesSnapshot.workUnreadable]):
     * the histories this device owed, the deliveries it kept and the roster edits it would make again
     * are dropped, so device-group history work can be saved again. The user's choice, never automatic.
     */
    suspend fun clearUnreadableWork(): Boolean =
        locked {
            val cleared =
                try {
                    groups.clearWork()
                    true
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "could not clear the device group's work record", e)
                    false
                }
            refreshState()
            cleared
        }

    /**
     * Renames the device in [slot], this one included (`device-group.md` "Labels, clients and
     * platforms"). False when no relay confirmed the Commit; true when the label already was [label].
     */
    suspend fun renameDevice(
        slot: HexKey,
        label: String,
    ): Boolean =
        locked {
            val staged =
                try {
                    groups.stageRename(slot, label.trim()) ?: return@locked true
                } catch (e: MarmotDeviceGroupManager.DeviceGroupBusyException) {
                    Log.d(TAG) { "the device group is busy; the rename of ${slot.take(8)} waits" }
                    return@locked false
                }
            val applied = groups.applyStaged(staged)
            refreshState()
            applied.event != null
        }

    /**
     * Moves the device group to [relays], the account's relay list as it is now: the Commit goes
     * out on the relays the siblings listen to, and the group's traffic follows. Null when there was
     * nothing to move (no device group, or it lists those relays already); false when no relay
     * confirmed the move.
     */
    suspend fun followRelays(relays: List<String>): Boolean? =
        locked {
            val t = groups.trust()
            if (!t.trustsDeviceGroup || t.unlinked) return@locked null
            val staged = groups.stageRelays(relays) ?: return@locked null
            val applied = groups.applyStaged(staged)
            refreshState()
            applied.event != null
        }

    // ---- backups (`account-sync.md` "Backups") ---------------------------------------------------

    /**
     * Step 3 and 4 of turning backups on or replacing the words: after [setup]'s words were shown
     * and [typed] matched the positions it asked for, writes the public half the words derive as
     * the account's recovery key (a roster update setting only the account entry, by
     * compare-and-set; this device as writer when none is named), or keeps it on this device when
     * no device group is trusted. The words are the caller's to forget.
     */
    suspend fun enableBackups(
        setup: RecoveryWordsSetup,
        typed: List<String>,
    ): BackupEnableResult {
        val backups = checkNotNull(backups) { "backups are not available on this front end" }
        if (!setup.confirms(typed)) return BackupEnableResult.MISMATCH
        val pair = RecoveryKeys.derive(setup.words) ?: return BackupEnableResult.MISMATCH
        val key = pair.publicKey
        pair.wipe()
        val result =
            locked {
                val t = groups.trust()
                if (!t.trustsDeviceGroup || t.unlinked) {
                    backups.keepRecoveryKey(key)
                    return@locked BackupEnableResult.ENABLED
                }
                val current = groups.accountEntry() ?: return@locked BackupEnableResult.CHANGED
                val staged = groups.stageAccountEntry(current, backups.entryEnabling(current, key)) ?: return@locked BackupEnableResult.CHANGED
                if (groups.applyStaged(staged).event != null) BackupEnableResult.ENABLED else BackupEnableResult.NOT_CONFIRMED
            }
        locked { refreshState() }
        return result
    }

    /** Turns backups off for the account (an account entry with neither key nor writer); false when no relay confirmed it. */
    suspend fun disableBackups(): Boolean {
        val backups = backups ?: return false
        val done =
            locked {
                val t = groups.trust()
                if (!t.trustsDeviceGroup || t.unlinked) {
                    backups.keepRecoveryKey(null)
                    return@locked true
                }
                val current = groups.accountEntry() ?: return@locked false
                val staged = groups.stageAccountEntry(current, backups.entryDisabling()) ?: return@locked current.recoveryPublicKey == null
                groups.applyStaged(staged).event != null
            }
        locked { refreshState() }
        return done
    }

    /** Writes a backup now when this device is the writer, due or not. Runs outside the lock: it uploads and fetches. */
    suspend fun backupNow(): BackupWriteOutcome {
        val backups = backups ?: return BackupWriteOutcome.Off
        val outcome = backups.writeIfDue(clock(), force = true)
        locked { refreshState() }
        return outcome
    }

    /**
     * Restores the history of the chats this device belongs to from the backups [words] open
     * (`Restoring history from backups`). Nothing is marked read or unread; the words are held for
     * this call only.
     */
    suspend fun restoreFromBackup(
        words: String,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): BackupRestoreOutcome {
        val backups = backups ?: return BackupRestoreOutcome.PointerUnavailable
        val outcome = backups.restore(RecoveryKeys.wordsOf(words), clock(), progress)
        locked { queueImportedHistory() }
        return outcome
    }

    /** The backup pass [tick] runs at most hourly: a due backup when this device writes, else the takeover check. */
    private suspend fun backupPass(now: Long) {
        val backups = backups ?: return
        if (now - lastBackupPass < BACKUP_PASS_EVERY_SECS) return
        lastBackupPass = now
        runCatchingCancellable { backups.forgetKeptKeyIfTrusted() }
        val outcome = runCatchingCancellable { backups.writeIfDue(now) }.getOrNull()
        if (outcome is BackupWriteOutcome.NotWriter) {
            val takeover = runCatchingCancellable { backups.takeoverEntry(now) }.getOrNull() ?: return
            locked {
                groups.stageAccountEntry(takeover.first, takeover.second)?.let { groups.applyStaged(it) }
            }
        }
        locked { refreshState() }
    }

    private suspend fun backupsSnapshot(roster: DeviceRosterV1?): MarmotBackupsSnapshot? {
        val backups = backups ?: return null
        val s = runCatchingCancellable { backups.state() }.getOrNull() ?: return MarmotBackupsSnapshot()
        return MarmotBackupsSnapshot(
            enabled = s.enabled,
            isWriter = s.isWriter,
            writerLabel = s.writer?.takeIf { !s.isWriter }?.let { slot -> roster?.device(slot)?.label },
            keptLocally = s.keptLocally,
            lastBackupAt = s.lastBackupAt,
            legacyKey = s.recoveryKey?.version == RecoveryKeyVersion.V1,
        )
    }

    /**
     * "This wasn't me" for a sign-in in [slot]: keeps the rejection and records it in the roster, and the
     * compromise warning gathers it. False when no relay confirmed that Commit; the rejection is kept and
     * committed again on a later [tick] ([MarmotDeviceGroupManager.stageRejectionRedrive]).
     */
    suspend fun rejectSignIn(slot: HexKey): Boolean =
        locked {
            val confirmed =
                signIns.reject(slot, clock())?.let { staged -> groups.applyStaged(staged).event != null } ?: true
            if (!confirmed) Log.w(TAG) { "no relay confirmed the rejection of ${slot.take(8)}; it is committed again later" }
            // Read again soon: the account's KeyPackages may have changed with it.
            signInSchedule.nudge(clock())
            lastSignIns = signIns.signIns().map { SignIn.of(it) }
            compromiseWarning = signIns.compromiseWarning(clock()).map { CompromiseWarningItem.of(it) }
            refreshState()
            confirmed
        }

    /**
     * Changes [slot]'s settings, this device's included (`Devices`, "Device settings"): each given value,
     * the others as the roster holds them. Null when nothing changed; false when no relay confirmed it.
     */
    suspend fun changeDeviceSettings(
        slot: HexKey,
        addToAllChats: Boolean? = null,
        bringHistory: Boolean? = null,
        keepWhileInactive: Boolean? = null,
    ): Boolean? =
        locked {
            val staged = groups.stageDeviceSettings(slot, addToAllChats, bringHistory, keepWhileInactive) ?: return@locked null
            val applied = groups.applyStaged(staged)
            refreshState()
            applied.event != null
        }

    // =============================================================================================
    // Chats
    // =============================================================================================

    /**
     * Creates a chat that already includes this account's linked devices (their private
     * KeyPackages) and [invites]. Publishes the invitees' Welcomes and the sibling Welcomes, and asks
     * siblings it had no KeyPackage for to hand some over.
     */
    suspend fun createChat(
        nostrGroupId: HexKey,
        relays: List<String>,
        profile: GroupProfileV1?,
        invites: List<MarmotManager.MemberInvite> = emptyList(),
        /** The chat's ciphersuite; one some sibling's leaf does not list falls back to `0x0001`. */
        ciphersuite: MlsCiphersuite = MlsCiphersuite.DEFAULT,
    ): MarmotDeviceGroupManager.SiblingAdd =
        locked {
            if (invites.isEmpty() && !_state.value.linked) {
                // No invitee and no sibling: marmot-kmp's createChat would still call
                // addWithSiblings, which refuses an Add of no one. The chat starts alone.
                manager.createCurrentProfileGroup(nostrGroupId, relays, profile, ciphersuite = ciphersuite)
                return@locked MarmotDeviceGroupManager.SiblingAdd(MarmotManager.SiblingAddResult(null, emptyList(), null), emptyList(), emptyList(), ciphersuite.id)
            }
            val now = clock()
            val add = groups.createChat(nostrGroupId, relays, profile, invites, now, ciphersuite)
            publishSiblingAdd(add, now)
            refreshState()
            add
        }

    private suspend fun publishSiblingAdd(
        add: MarmotDeviceGroupManager.SiblingAdd,
        now: Long,
    ) {
        add.result.welcomes.forEach { welcome -> sends.add { transport.publishWelcome(welcome) } }
        publishAll(add.deviceGroupEvents)
        // A sibling left out for want of a KeyPackage is asked, no more than hourly per suite.
        if (add.missing.isNotEmpty()) publishAll(groups.keyPackageRequestsDue(now))
    }

    /** Before the user's Leave of [nostrGroupId]: the decline that takes siblings out of it too. */
    suspend fun beforeLeave(nostrGroupId: HexKey) =
        locked {
            runStep("record leave") { publishAll(groups.recordLeave(nostrGroupId, clock())) }
        }

    /**
     * The user accepted the invitation to [nostrGroupId]: marmot-kmp records the account's
     * acceptance for that invitation's generation, and the update goes to the other devices, which
     * stop asking (`account-sync.md` "Invitation decisions").
     */
    suspend fun acceptInvitation(nostrGroupId: HexKey) =
        locked {
            publishAll(manager.acceptInvitation(nostrGroupId, clock()))
        }

    /** The user read up to [eventId] (of [epoch], sent at [createdAt]) in [nostrGroupId]. */
    suspend fun markRead(
        nostrGroupId: HexKey,
        epoch: Long,
        createdAt: Long,
        eventId: HexKey,
    ) = locked {
        runStep("mark read") { publishAll(groups.markRead(nostrGroupId, epoch, createdAt, eventId, clock())) }
    }

    /** Pin, mute or archive [nostrGroupId] on every device of the account. */
    suspend fun changeSetting(
        nostrGroupId: HexKey,
        setting: MarmotChatSetting,
        value: Boolean,
    ) = changeSetting(nostrGroupId, setting, value.toString())

    /** [changeSetting] with the small-state token itself: `true`, `false` or a mute time. */
    suspend fun changeSetting(
        nostrGroupId: HexKey,
        setting: MarmotChatSetting,
        value: String,
    ) = locked {
        runStep("setting") {
            publishAll(groups.changeSetting(nostrGroupId, setting.wireName, value, clock()))
            lastSmallState = groups.smallState().items
        }
    }

    /**
     * `account-sync.md` "Starting": each setting of this device that differs from the defaults and
     * that the device group holds no value for yet becomes a value at version 1, so a device's pins
     * from before it linked reach its siblings. Returns how many it seeded.
     */
    suspend fun seedSmallState(local: List<Triple<HexKey, MarmotChatSetting, String>>): Int =
        locked {
            if (!groups.trust().trustsDeviceGroup) return@locked 0
            var seeded = 0
            for ((nostrGroupId, setting, value) in local) {
                if (isDeviceGroup(nostrGroupId)) continue
                val mlsId =
                    manager.groupManager
                        .getGroup(nostrGroupId)
                        ?.groupId
                        ?.toHexKey() ?: continue
                if (groups.smallState().held("$mlsId/${setting.wireName}") != null) continue
                runStep("seed") {
                    publishAll(groups.changeSetting(nostrGroupId, setting.wireName, value, clock()))
                    seeded++
                }
            }
            lastSmallState = groups.smallState().items
            seeded
        }

    /**
     * Before publishing [event], a KeyPackage of this device: whether it may reach its slot now
     * (`device-group.md` "Slot announcements", marmot-kmp's [MarmotDeviceGroupManager.keyPackageGate]).
     * A linked device names a primary-slot KeyPackage in its roster entry first, and publishes only
     * once that Commit applied; a secondary-slot one needs its suite advertised by this device's
     * device-group leaf, then 15 minutes, and never touches the announcement. False holds the
     * publication back, never to go out after a timeout: the caller tries again later, and the
     * devices screen says when a refresh is overdue ([MarmotDevicesSnapshot.keyRefreshOverdue]).
     */
    suspend fun beforeKeyPackagePublish(event: KeyPackageEvent): Boolean =
        locked {
            val t = groups.trust()
            if (!t.trustsDeviceGroup || t.unlinked) return@locked true
            // Before [start] nothing can be committed: hold it.
            if (!started) return@locked false
            val now = clock()
            val allowed =
                try {
                    val decoded = KeyPackageUtils.decodeKeyPackage(Base64.decode(event.content))
                    val ref = decoded.reference().toHexKey()
                    val suite = decoded.cipherSuite
                    val slot = event.dTag()
                    when (groups.keyPackageGate(ref, slot, suite, now)) {
                        MarmotDeviceGroupManager.KeyPackageGate.PUBLISH -> {
                            true
                        }

                        MarmotDeviceGroupManager.KeyPackageGate.ANNOUNCE -> {
                            groups.applyStaged(groups.stageAnnouncement(ref)).event != null &&
                                groups.keyPackageGate(ref, slot, suite, now) == MarmotDeviceGroupManager.KeyPackageGate.PUBLISH
                        }

                        MarmotDeviceGroupManager.KeyPackageGate.ADVERTISE -> {
                            groups.stageCiphersuiteAdvertisement(suite)?.let { groups.applyStaged(it) }
                            groups.keyPackageGate(ref, slot, suite, now) == MarmotDeviceGroupManager.KeyPackageGate.PUBLISH
                        }

                        MarmotDeviceGroupManager.KeyPackageGate.WAIT, MarmotDeviceGroupManager.KeyPackageGate.HOLD -> {
                            false
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "could not announce KeyPackage ${event.id.take(8)} in the device group; it is held back", e)
                    false
                }
            if (allowed) {
                heldKeyPackageSlots.remove(event.dTag())
            } else {
                heldKeyPackageSlots.add(event.dTag())
                Log.w(TAG) { "KeyPackage ${event.id.take(8)} for slot ${event.dTag().take(8)} held back until the device group takes its announcement" }
            }
            refreshState()
            allowed
        }

    /** A relay took [event], a KeyPackage of this device: the slot it went to is refreshed. */
    suspend fun keyPackagePublished(event: KeyPackageEvent) =
        locked {
            lastKeyPackagePublication[event.dTag()] = maxOf(event.createdAt, lastKeyPackagePublication[event.dTag()] ?: 0)
            heldKeyPackageSlots.remove(event.dTag())
            // A live KeyPackage of this account hints at a sign-in check (MDK's nudge).
            signInSchedule.nudge(clock())
            refreshState()
        }

    /** Slots whose next KeyPackage [beforeKeyPackagePublish] held back. */
    private val heldKeyPackageSlots = HashSet<HexKey>()

    /** The newest publication of each of this device's slots this run saw: its own, or one on the relays. */
    private val lastKeyPackagePublication = HashMap<HexKey, Long>()

    /**
     * White Noise's `KeyRefreshChatNotice` (MDK `key_package_refresh_overdue`): a publication is held
     * back and the slot's newest publication is older than the weekly refresh bound.
     */
    private fun keyRefreshOverdue(now: Long): Boolean =
        heldKeyPackageSlots.any { slot ->
            // A slot with no publication seen yet (a first KeyPackage waiting for its announcement) is
            // not overdue: White Noise shows the notice only past a week since the last one.
            val last = lastKeyPackagePublication[slot]
            last != null && last + KeyPackageRotationManager.MAX_KEY_PACKAGE_AGE_SECONDS <= now
        }

    // =============================================================================================
    // Plumbing
    // =============================================================================================

    /** Runs [block] under [mutex], then sends what it queued, with the lock released. */
    private suspend fun <T> locked(block: suspend () -> T): T {
        val (result, queued) =
            mutex.withLock {
                takeWelcomeNudge()
                val result = block()
                // An ingest inside [block] may have raised it.
                takeWelcomeNudge()
                result to sends.toList().also { sends.clear() }
            }
        queued.forEach { send -> runStep("send") { send() } }
        return result
    }

    private fun publishPairing(message: PairingMessage) {
        sends.add {
            if (!transport.publishToSelf(PairingDelivery.wrap(message, signer, clock()))) {
                Log.w(TAG) { "no relay accepted pairing kind ${message.kind}" }
            }
        }
    }

    /**
     * Publishes what a device-group step returned and tells marmot-kmp each one's outcome (a
     * sibling Welcome's repair is timed from when a relay accepted its carrier,
     * `device-group.md` "Resending a published sibling Welcome"). marmot-kmp keeps its device-group
     * messages owed in its durable outbox until a relay took them, so those go out through
     * [publishOutbox] and are acknowledged there; only events it did not queue (Commits it already
     * published, or a message the full outbox had no room for) are sent here, once.
     */
    private suspend fun publishAll(events: List<OutboundGroupEvent>) {
        if (events.isEmpty()) return
        val owed = groups.peekOutbox().mapTo(HashSet()) { it.signedEvent.id }
        events.filter { it.signedEvent.id !in owed && it.signedEvent.id !in outboxInFlight }.forEach { event ->
            sends.add {
                val accepted = transport.publishGroupEvent(event)
                groups.onDeviceGroupEventPublished(event.signedEvent.id, accepted, clock())
            }
        }
        publishOutbox()
    }

    /**
     * How long the front end's timer should wait before the next [tick], at most [maxMs]: sooner
     * when the first sign-in check or a paced linked-device chat Add comes due before then.
     */
    fun nextTickDelayMs(maxMs: Long): Long {
        val now = clock()
        val lastTick = lastTickAt
        // An unlinked device never runs the sign-in check, so its due time stays in the past.
        val signIn = if (unlinked) null else signInSchedule.dueAt
        // A time that was already due when the last tick ran, and that the tick left there, is one no
        // tick acts on: waiting on it would run the whole tick every second until a restart.
        val next =
            listOfNotNull(signIn, groups.nextLinkedChatAddAt())
                .filter { lastTick == null || it > lastTick }
                .minOrNull() ?: return maxMs
        return ((next - now) * 1000).coerceIn(MIN_TICK_DELAY_MS, maxMs)
    }

    /** When the last [tick] ran, for [nextTickDelayMs]. */
    @Volatile
    private var lastTickAt: Long? = null

    /** Whether this device was unlinked at the last state refresh, for [nextTickDelayMs]. */
    @Volatile
    private var unlinked = false

    /** Relays that answered the device group's subscription with EOSE while connected ([onDeviceGroupFetched]). */
    private val fetchedFrom = MutableStateFlow<Set<NormalizedRelayUrl>>(emptySet())

    /** A relay sent EOSE for a subscription that holds the device group's filter. */
    fun onDeviceGroupFetched(relay: NormalizedRelayUrl) {
        fetchedFrom.update { it + relay }
    }

    /** The relays connected now: one that dropped must answer EOSE again before it counts as fetched. */
    fun onRelaysConnected(connected: Set<NormalizedRelayUrl>) {
        fetchedFrom.update { it.intersect(connected) }
    }

    /** Whether a connected relay of the device group has answered its subscription to the end. */
    fun deviceGroupFetchedFromRelays(): Boolean = fetchedFrom.value.isNotEmpty()

    /**
     * Queues the device group's outbox (answers to siblings' requests, staged proposals) for
     * publishing, and acknowledges each event once a relay accepts it, so marmot-kmp drops it from
     * its stored outbox. One no relay accepted stays there and goes out on a later pass, after a
     * restart too. Returns whether anything was queued.
     */
    private suspend fun publishOutbox(): Boolean {
        val pending = groups.peekOutbox().filter { outboxInFlight.add(it.signedEvent.id) }
        if (pending.isEmpty()) return false
        sends.add {
            val accepted = ArrayList<HexKey>(pending.size)
            try {
                pending.forEach { event ->
                    val ok = runCatchingCancellable { transport.publishGroupEvent(event) }.getOrDefault(false)
                    groups.onDeviceGroupEventPublished(event.signedEvent.id, ok, clock())
                    if (ok) accepted.add(event.signedEvent.id) else Log.w(TAG) { "no relay accepted device-group outbox event ${event.signedEvent.id.take(8)}; it stays queued" }
                }
                groups.ackOutbox(accepted)
            } finally {
                // After the ack: a pass between the two would publish the accepted events again.
                withContext(NonCancellable) { mutex.withLock { pending.forEach { outboxInFlight.remove(it.signedEvent.id) } } }
            }
        }
        return true
    }

    private suspend inline fun runStep(
        name: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "device-group step '$name' failed", e)
        }
    }

    private suspend fun refreshState() {
        val t = groups.trust()
        unlinked = t.unlinked
        val roster = if (t.trustsDeviceGroup && !t.unlinked) groups.roster() else null
        val now = clock()
        // A failure to read the key status leaves the rows without it; never the screen.
        val seed = if (roster != null) runCatchingCancellable { groups.accountPqSeedStatus(now) }.getOrNull() else null
        val ownHash = seed?.leafKeyHashes?.get(t.ownSlot)
        val devices =
            roster?.devices.orEmpty().map { entry ->
                val hash = seed?.takeIf { it.postQuantum }?.leafKeyHashes?.get(entry.slot)
                LinkedDevice.of(
                    entry,
                    t.ownSlot,
                    groups.lastActivity(entry.slot),
                    pqKeyHash = hash,
                    sameAccountKey = if (seed?.postQuantum == true && hash != null && ownHash != null) hash == ownHash else null,
                )
            }
        prompts.forEach { (id, p) ->
            if (p.state is DeviceLinkPrompt.State.Comparing) existing?.let { comparingState(it, id, now) }?.let { p.state = it }
            // An approved link is Linked only once the new device's first Commit made it, failed once it did not.
            if (p.approved && p.state == DeviceLinkPrompt.State.Linking) {
                when (t.approvals.firstOrNull { it.slot == p.slot }?.outcome) {
                    DeviceGroupTrust.Outcome.MADE -> {
                        p.state = DeviceLinkPrompt.State.Linked
                    }

                    DeviceGroupTrust.Outcome.FAILED -> {
                        p.state = DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.LINK_FAILED)
                    }

                    else -> {}
                }
            }
        }
        _state.value =
            MarmotDevicesSnapshot(
                ownSlot = t.ownSlot,
                linked = t.trustsDeviceGroup && !t.unlinked,
                unlinked = t.unlinked,
                devices = devices,
                newDevice = newDeviceState,
                prompts = prompts.map { (id, p) -> DeviceLinkPrompt(id, p.slot ?: p.keyPackage?.dTag(), p.requestedAt, p.state) },
                remainingChats = if (t.trustsDeviceGroup) groups.remainingExpectedChats() else null,
                // A sign-in whose device has linked since the last check is one of the devices now.
                signIns = lastSignIns.filter { signIn -> signIn.answeredElsewhere || devices.none { it.slot == signIn.slot } },
                moving = t.move != null,
                owedHistories = groups.owedHistoryCount(),
                keptDeliveries = groups.keptHistoryCount(),
                backups = backupsSnapshot(roster),
                workUnreadable = groups.isWorkLoadFailed,
                keyRefreshOverdue = keyRefreshOverdue(now),
                compromiseWarning = compromiseWarning,
                closedChats = if (t.trustsDeviceGroup) groups.closedChatsLeftBehind()?.takeIf { it > 0 } else null,
                unlinkedSeen = notices.unlinkedSeen,
                signInsChecked = signInsChecked || t.firstCheckSlots != null,
                linkOfferDismissed = notices.linkOfferDismissed,
                pqKeyShare =
                    seed?.let {
                        AccountPqKeyShare(
                            postQuantum = it.postQuantum,
                            linkerSlot = it.linker,
                            linkerLabel = it.linker?.let { slot -> roster?.device(slot)?.label },
                            linkerPresent = it.linkerPresent,
                            sharedByLinker = it.sharedByLinker,
                            holdsAccountKey = it.holdsAccountKey,
                            holdUntil = it.holdUntil,
                            pendingSends = it.pendingSends,
                        )
                    },
            )
    }

    companion object {
        private const val TAG = "MarmotDevices"

        /** How often [tick] looks at backups: the writer's pass fetches the pointer, so not every tick. */
        const val BACKUP_PASS_EVERY_SECS = 60 * 60L

        /** A new device's settings when the approving user changes none: added to every chat, with their history. */
        const val DEFAULT_LINK_SETTINGS = DeviceEntryV1.ADD_TO_ALL_CHATS or DeviceEntryV1.BRING_HISTORY

        private const val MIN_TICK_DELAY_MS = 1_000L

        /** How long a linked or ended request stays in [MarmotDevicesSnapshot.prompts]. */
        const val FINISHED_PROMPT_KEPT_SECS = 60 * 60L

        /** The blob that holds the "That was me" answers, one slot per line. */
        const val SIGN_IN_ANSWERS = "sign_in_answers"

        /** Pairing messages kept for [start] when they arrive before it. */
        const val MAX_EARLY_PAIRING = 64

        /** The longest a sibling waits before removing a `leaving` device (MDK `LEAVING_SIBLING_JITTER_SECS`). */
        const val LEAVING_JITTER_SECS = 30L

        /** About how long [signOut] waits for its `leaving` Commit (MDK `SIGN_OUT_LEAVING_WAIT`). */
        const val SIGN_OUT_LEAVING_WAIT_MS = 30_000L

        /** How many chats [signOut] leaves at once. */
        const val SIGN_OUT_PARALLEL_LEAVES = 8

        /**
         * How long a replacement KeyPackage for this device's own slot counts as on its way
         * ([republishInOwnSlot]): past any publish's timeout, so one whose send never ran does not
         * hold the next back for good.
         */
        const val OWN_SLOT_REPUBLISH_PENDING_SECS = 10 * 60L
    }
}
