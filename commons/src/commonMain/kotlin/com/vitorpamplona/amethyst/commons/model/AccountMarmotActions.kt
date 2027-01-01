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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.defaults.Constants
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotCiphersuites
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupUpgrades
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageReach
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageRelays
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageUpkeep
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPostQuantumSuite
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPqIdentity
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotWelcomeRelays
import com.vitorpamplona.amethyst.commons.model.marmot.devices.importedHistoryReadUpTo
import com.vitorpamplona.amethyst.commons.model.marmot.isReadMarmotMessage
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSetting
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotEmojiMediaPort
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupList
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotMediaPolicyServers
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotPollRumors
import com.vitorpamplona.amethyst.commons.model.marmotGroups.syncMetadataTo
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.model.rooms.reactionsOfAuthorLike
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.amethyst.commons.relays.dialableRelays
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.marmot.WelcomeDelivery
import com.vitorpamplona.marmot.appComponents.EncryptedMediaPolicyV2
import com.vitorpamplona.marmot.appComponents.GroupAvatarUrlV1
import com.vitorpamplona.marmot.appComponents.GroupProfileV1
import com.vitorpamplona.marmot.appComponents.MarmotWebUrl
import com.vitorpamplona.marmot.appComponents.MessageRetentionV1
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.features.accountSync.AccountSyncState
import com.vitorpamplona.marmot.features.deviceGroup.MarmotDeviceGroupManager
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAppEvent
import com.vitorpamplona.marmot.foundation.appEvents.MarmotCustomEmoji
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageEdit
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageReferences
import com.vitorpamplona.marmot.foundation.appEvents.MarmotPolls
import com.vitorpamplona.marmot.foundation.appEvents.MarmotReport
import com.vitorpamplona.marmot.foundation.appEvents.MarmotReportDismissal
import com.vitorpamplona.marmot.groups.MarmotEpochMovedException
import com.vitorpamplona.marmot.groups.MarmotGroupPermissions
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageFetcher
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageUtils
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.marmot.protocolCore.GroupLifecycleState
import com.vitorpamplona.mls.messages.MlsKeyPackage
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.PublishedKeyPackage
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.encoding.Base64
import kotlin.random.Random

/**
 * How long a [LatestKeyPackageOwner.NONE] answer may be reused.
 *
 * Much shorter than a definite answer's life, because NONE is ambiguous:
 * `fetchAll` returns an empty list for a device that reached no relay at all
 * rather than throwing, so "nobody has published one" and "we are offline"
 * arrive identically. Long enough to stop repeated entries from re-fanning the
 * query, short enough that the banner is not suppressed for a quarter of an
 * hour after the network comes back.
 */
private const val NONE_MAX_AGE_SECONDS = 60L

/** How long a chat's last-read time must hold still before its position goes to the other devices. */
private const val READ_POSITION_SETTLE_MS = 3_000L

/** MDK #4459: a KeyPackage a Welcome consumed is replaced this long after the join. */
private const val POST_WELCOME_REPLACEMENT_MIN_MS = 5_000L
private const val POST_WELCOME_REPLACEMENT_MAX_MS = 25_000L

/**
 * Which install owns the newest KeyPackage currently on the account's relays.
 *
 * An inviter picks the highest `created_at` kind:30443 and nothing else
 * ([KeyPackageFetcher.fetchKeyPackage]), and only the install holding that
 * bundle's private keys can open the Welcome it produces. With the same
 * account signed in twice, the two installs publish under different random
 * d-tag slots, so both KeyPackages persist and the most recent publisher
 * silently owns every future invite.
 */
enum class LatestKeyPackageOwner {
    /** This install holds the bundle — invites land here. */
    THIS_DEVICE,

    /** A newer KeyPackage we have no private keys for — invites land elsewhere. */
    OTHER_DEVICE,

    /** Nothing published for this account, or nowhere to ask. */
    NONE,
}

/**
 * Marmot (MLS encrypted groups) orchestration for an [Account]: group create/
 * leave/reset, member add/remove via key-package fetch, admin grant/revoke,
 * metadata updates, group messaging, and key-package publishing. MLS state
 * lives in [MarmotManager]; this class wires it to the account's signer, relay
 * client, and relay lists. Functions live here (not a ViewModel) so headless
 * callers - notification receivers, background workers - can drive them.
 */
class AccountMarmotActions(
    private val account: Account,
) {
    /** Last (timestamp, answer) from [latestKeyPackageOwner], for passive callers. */
    private var lastOwnerCheck: Pair<Long, LatestKeyPackageOwner>? = null

    // Welcome rumor ids with a retry already scheduled, so a relay re-delivering the same
    // wrap while one waits does not start a second chain of retries.
    private val welcomeRetries = mutableSetOf<HexKey>()

    // Welcome rumor ids whose retries ran out this session. Relays re-deliver two days of gift
    // wraps on every re-subscription, and each delivery used to start a fresh chain, so a
    // Welcome that can never apply was re-run through MLS for as long as relays kept it.
    // In memory on purpose: the next app start still gives it one more try.
    private val welcomeRetriesExhausted = mutableSetOf<HexKey>()
    private val welcomeRetriesLock = KmpLock()

    /** True when [welcomeId] had no retry pending, has retries left, and now has one pending. */
    fun claimWelcomeRetry(welcomeId: HexKey): Boolean =
        welcomeRetriesLock.withLock {
            welcomeId !in welcomeRetriesExhausted && welcomeRetries.add(welcomeId)
        }

    fun markWelcomeRetriesExhausted(welcomeId: HexKey) {
        welcomeRetriesLock.withLock { welcomeRetriesExhausted.add(welcomeId) }
    }

    fun welcomeRetriesExhausted(welcomeId: HexKey): Boolean = welcomeRetriesLock.withLock { welcomeId in welcomeRetriesExhausted }

    fun releaseWelcomeRetry(welcomeId: HexKey) {
        welcomeRetriesLock.withLock { welcomeRetries.remove(welcomeId) }
    }

    /**
     * Resolve the relay set for a Marmot group. Prefer the relays carried in
     * the MLS GroupContext metadata so every member converges on the same
     * canonical set; fall back to the account's outbox relays if the group
     * has none (e.g. a group joined before MIP-01 metadata existed).
     *
     * Lives on Account (not AccountViewModel) so that headless callers —
     * notifications' BroadcastReceiver, background workers — can resolve
     * relays without spinning up a ViewModel.
     */
    fun marmotGroupRelays(nostrGroupId: HexKey): Set<NormalizedRelayUrl> {
        val groupRelays =
            account.marmotManager
                ?.groupView(nostrGroupId)
                ?.relays
                ?.mapNotNull {
                    com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
                        .normalizeOrNull(it)
                }?.toSet()
        return if (!groupRelays.isNullOrEmpty()) groupRelays else account.outboxRelays.flow.value
    }

    /**
     * Index an own outbound inner event into the cache and the group's
     * chatroom right now, before any MLS work happens.
     *
     * The bubble the user sees is drawn from the inner rumor, and that rumor
     * exists the moment the composer builds it — everything after this point
     * (ratchet step, group-state write, outer wrap, relay hand-off) only
     * decides *when it leaves*, not what is shown. Doing this first is what
     * makes a send feel instant.
     *
     * Idempotent by construction: the self-decrypt of our own kind:445 runs
     * these same two calls a moment later, and `LocalCache.justConsume` and
     * `MarmotGroupChatroom.addMessageSync` both dedupe.
     */
    fun showOwnMessageLocally(
        nostrGroupId: HexKey,
        innerEvent: Event,
    ) {
        // The same indexing as a received message. A bare justConsume returns false for a kind
        // LocalCache does not dispatch (push-token lists 447-449, edits, stream starts), which
        // left our own copy an EVENTLESS note in the conversation: an "Event is loading or can't
        // be found" row for every push-token answer we sent.
        val innerNote = indexMarmotGroupInnerEvent(nostrGroupId, innerEvent).note
        account.marmotGroupList.addMessage(nostrGroupId, innerNote)
        // Sending a message moves the group out of "New Requests" into
        // "Known" — do this eagerly before the relay round-trip so the UI
        // updates immediately.
        account.marmotGroupList.markAsKnown(nostrGroupId)
    }

    /**
     * Put an outgoing message on screen in its sending state, synchronously.
     *
     * Split out of [sendMarmotGroupMessage] so a UI caller can run it in the
     * user's own interaction context and hand the rest to a scope that
     * outlives the screen: the composer is then free to clear the input the
     * moment this returns, with the bubble already visible and already
     * pulsing. [sendMarmotGroupMessage] calls it too, so a headless caller
     * gets the same behaviour without a second entry point, and calling both
     * is harmless.
     */
    fun beginMarmotGroupMessage(
        nostrGroupId: HexKey,
        innerEvent: Event,
        /** See [sendMarmotGroupMessage]. */
        expectedEpoch: Long? = null,
    ) {
        // Before it is shown, stored or encrypted: the group's envelope would hide it from the signer.
        account.signer.refuseSecretKey(innerEvent.tags, innerEvent.content)

        // The same two guards sendMarmotGroupMessage returns on. Checked here
        // too, because marking a message as sending and then returning early
        // would leave the bubble pulsing forever with no failure glyph and
        // therefore no way to retry it.
        if (account.marmotManager == null || !account.isWriteable()) {
            Log.w("MarmotDbg") {
                "beginMarmotGroupMessage: cannot send in ${nostrGroupId.take(8)}… (no manager, or a read-only account)"
            }
            showOwnMessageLocally(nostrGroupId, innerEvent)
            account.chatDeliveryTracker.markFailed(innerEvent.id)
            return
        }

        // Marked before the note is indexed, so the bubble never renders a
        // frame without its state. Re-resolving the relay set on retry is the
        // point of taking the id rather than the relays: the commonest reason
        // a Marmot send fails is that the group had none, and that is exactly
        // what the user may have just fixed.
        account.chatDeliveryTracker.markSending(innerEvent.id) {
            sendMarmotGroupMessage(nostrGroupId, innerEvent, marmotGroupRelays(nostrGroupId), expectedEpoch)
        }
        showOwnMessageLocally(nostrGroupId, innerEvent)
    }

    /**
     * Send a message to a Marmot MLS group: show it, encrypt it, publish it.
     *
     * The message is on screen from the first line — see [showOwnMessageLocally]
     * — and carries a sending state until the envelope reaches the relay pool.
     * A failure leaves the bubble in place with a retry attached rather than
     * making what the user typed disappear.
     *
     * Suspends until the send is done, so headless callers (the notification
     * reply receiver, the push-token responder) still finish their work before
     * returning. UI callers get their responsiveness from the optimistic insert
     * plus running this on the account scope, not from it returning early.
     */
    suspend fun sendMarmotGroupMessage(
        nostrGroupId: HexKey,
        innerEvent: Event,
        groupRelays: Set<NormalizedRelayUrl>,
        /**
         * The epoch whose media key encrypted what [innerEvent] carries, when it carries any. The
         * send goes out in that epoch or fails with [MarmotEpochMovedException]: in any other, no
         * receiver could open the attachment. A retry keeps the pin, so a dead reference is never
         * sent; the media has to be attached again.
         */
        expectedEpoch: Long? = null,
    ) {
        Log.d("MarmotDbg") {
            "sendMarmotGroupMessage: group=${nostrGroupId.take(8)}… innerKind=${innerEvent.kind} innerId=${innerEvent.id.take(8)}… " +
                "→ ${groupRelays.size} relay(s): ${groupRelays.map { it.url }}"
        }
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        beginMarmotGroupMessage(nostrGroupId, innerEvent, expectedEpoch)

        if (groupRelays.isEmpty()) {
            // Previously this only logged and the message was silently
            // dropped. It now surfaces on the bubble as a failed send the
            // user can retry once the group has relays.
            Log.w("MarmotDbg") {
                "sendMarmotGroupMessage: NO group relays for group=${nostrGroupId.take(8)}… — nothing to publish to"
            }
            account.chatDeliveryTracker.markFailed(innerEvent.id)
            return
        }

        val outbound =
            try {
                manager.buildGroupMessage(nostrGroupId, innerEvent, expectedEpoch)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("MarmotDbg", "sendMarmotGroupMessage: could not build the envelope for $nostrGroupId", e)
                account.chatDeliveryTracker.markFailed(innerEvent.id)
                throw e
            }
        Log.d("MarmotDbg") {
            "sendMarmotGroupMessage: built outer kind:${outbound.signedEvent.kind} id=${outbound.signedEvent.id.take(8)}…"
        }
        // Link the envelope to the inner message we just encrypted so relay
        // OK acceptances drill down to the note the chat renders (see
        // LocalCache.addRelayToNoteAndInners).
        outbound.signedEvent.innerEventId = innerEvent.id
        account.cache.justConsumeMyOwnEvent(outbound.signedEvent)
        // Relays OK the outer kind:445, but the feed shows the inner rumor, so
        // the tick has to be keyed by the rumor id through the envelope id.
        account.chatDeliveryTracker.trackWrappedPublic(innerEvent.id, outbound.signedEvent.id, groupRelays)
        account.client.publish(outbound.signedEvent, groupRelays)
        account.chatDeliveryTracker.markSent(innerEvent.id)

        // The decrypt of our own envelope only persists a message it decrypted
        // for the first time, and the optimistic insert above has already put
        // this one in the cache — so that path will skip it and the message
        // would never reach the on-disk log. Write it here instead. Last,
        // because it rewrites the whole log and nothing on screen waits for it.
        manager.persistDecryptedMessage(nostrGroupId, innerEvent.toJson(), outbound.epoch)
        outbound.epoch?.let { account.marmotGroupList.getOrCreateGroup(nostrGroupId).recordEpoch(innerEvent.id, it) }
        // Our own removal or dismissal takes effect now, not when the relay echoes it back.
        applyMarmotModeration(nostrGroupId, innerEvent)
    }

    /**
     * Index a decrypted Marmot inner event: cache it, hold it on its note, and link an
     * edit to the message it replaces. Shared by live decryption and the startup restore
     * of the stored message log, so both see the same thing.
     *
     * A kind:1009 edit has no typed class, so `LocalCache` has no case for it and
     * `justConsume` drops it ("Event Not Supported"). The note then had no event and
     * `Note.latestMarmotEdit`, which matches on the event's kind, skipped it: an edit
     * from White Noise decrypted fine and never showed. An edit needs nothing from the
     * cache but its note, so it is attached directly.
     */
    fun indexMarmotInnerEvent(innerEvent: Event): IndexedInnerEvent = indexMarmotInnerEvent(account.cache, innerEvent)

    /**
     * [indexMarmotInnerEvent] for an inner event of [nostrGroupId]: a kind:5 that takes down one of
     * the group's messages leaves a "message deleted" row where it stood, as White Noise does,
     * instead of the message just vanishing.
     */
    fun indexMarmotGroupInnerEvent(
        nostrGroupId: HexKey,
        innerEvent: Event,
    ): IndexedInnerEvent {
        val deleted = account.marmotGroupList.messagesDeletedBy(nostrGroupId, innerEvent)
        val indexed = indexMarmotInnerEvent(innerEvent)
        account.marmotGroupList.leaveDeletedPlaceholders(nostrGroupId, deleted)
        return indexed
    }

    /**
     * Apply an admin's moderation, when its author was an admin of the group in the epoch it was
     * sent in (see [MarmotManager.adminRemovalTargets] and [MarmotManager.dismissedReportIds]):
     * a kind-4891 removal drops the chat message it names, and a kind-1985 dismissal drops the
     * reports it names, so they no longer count against their message. Runs on live delivery,
     * after our own sends and on the restart replay, which re-adds every stored message; the
     * replay reads back the verdict recorded at delivery, so a later demotion undoes neither.
     */
    suspend fun applyMarmotModeration(
        nostrGroupId: HexKey,
        innerEvent: Event,
    ) {
        val manager = account.marmotManager ?: return
        val groups = account.marmotGroupList
        // An admin's authority ends at their group: a target is removed only when it is one of
        // this group's messages, never a message of another group or a public note it names.
        manager.adminRemovalTargets(nostrGroupId, innerEvent).forEach { targetId ->
            val target = account.cache.getNoteIfExists(targetId)
            val removable = groupMessageToRemove(groups, nostrGroupId, target)
            groups.applyAdminRemoval(nostrGroupId, targetId, target)
            removable?.let { account.cache.removeLocally(it) }
        }
        manager.dismissedReportIds(nostrGroupId, innerEvent).forEach { reportId ->
            groups.applyReportDismissal(nostrGroupId, reportId)
            account.cache
                .getNoteIfExists(reportId)
                ?.takeIf { isGroupReport(nostrGroupId, it) }
                ?.let { account.cache.removeLocally(it) }
        }
        // A message or report whose removal arrived first is dropped as it lands.
        val landedRemoved =
            (innerEvent.kind == ChatEvent.KIND && groups.isAdminRemoved(nostrGroupId, innerEvent.id)) ||
                (innerEvent.kind == ReportEvent.KIND && groups.isReportDismissed(nostrGroupId, innerEvent.id))
        if (landedRemoved) {
            account.cache
                .getNoteIfExists(innerEvent.id)
                ?.takeIf { it.isPrivateRumor() }
                ?.let { account.cache.removeLocally(it) }
        }
    }

    /** True when [report] is a report filed inside [nostrGroupId]: a group rumor about one of its messages. */
    private fun isGroupReport(
        nostrGroupId: HexKey,
        report: Note,
    ): Boolean {
        val event = report.event as? ReportEvent ?: return false
        if (!report.isPrivateRumor()) return false
        return event.reportedPost().any { reported ->
            account.cache.getNoteIfExists(reported.eventId)?.let { account.marmotGroupList.isInGroup(nostrGroupId, it) } == true
        }
    }

    /** [note] holds the inner event; [isNew] is true the first time this client indexed it. */
    class IndexedInnerEvent(
        val note: Note,
        val isNew: Boolean,
    )

    /**
     * React to a Marmot message inside its group.
     *
     * A Marmot message is an unsigned rumor, which the generic reaction path
     * handles as a NIP-17 private note: it gift-wrapped the kind:7 to the
     * author as a DM. That never reached the group, so no other client showed
     * it, and it moved group activity out of the group's channel. The reaction
     * is an ordinary inner kind:7 (MIP-03), encrypted to the group like any
     * message.
     */
    suspend fun reactToMarmotMessage(
        nostrGroupId: HexKey,
        target: Note,
        reaction: String,
    ) {
        val manager = account.marmotManager ?: return
        val targetEvent = target.event ?: return
        if (target.reactionsOfAuthorLike(account.userProfile(), reaction).isNotEmpty()) return
        val rumor = manager.buildReactionRumor(targetEvent, reaction)
        sendMarmotGroupMessage(nostrGroupId, rumor, marmotGroupRelays(nostrGroupId))
    }

    /**
     * Retract our own messages or reactions in a Marmot group with an inner
     * kind:5, for the same reason [reactToMarmotMessage] exists: the generic
     * private path sent a gift-wrapped NIP-09 to the target's author, so the
     * other members never saw the deletion.
     */
    suspend fun deleteMarmotMessages(
        nostrGroupId: HexKey,
        notes: List<Note>,
    ): Boolean {
        val manager = account.marmotManager ?: return false
        val mine = notes.filter { it.author == account.userProfile() }.mapNotNull { it.event }
        if (mine.isEmpty()) return false
        val rumor = manager.buildDeletionRumor(mine)
        sendMarmotGroupMessage(nostrGroupId, rumor, marmotGroupRelays(nostrGroupId))
        return true
    }

    /**
     * Whether this account may delete [note] for everyone in [nostrGroupId]: a
     * chat message by someone else, in a group this account is an admin of now.
     * Receivers check the admin set of the epoch the deletion is sent in, which is
     * this one.
     */
    fun canAdminDeleteMarmotMessage(
        nostrGroupId: HexKey,
        note: Note,
    ): Boolean {
        val manager = account.marmotManager ?: return false
        val event = note.event ?: return false
        return manager.canAdminDelete(nostrGroupId, event)
    }

    /**
     * Delete another member's chat message as a group admin: a kind-4891
     * (`features/content-moderation.md`) inside the group. White Noise sends the
     * same event, and hides the message, its edits and its attachments.
     */
    suspend fun adminDeleteMarmotMessage(
        nostrGroupId: HexKey,
        note: Note,
    ): Boolean {
        if (!canAdminDeleteMarmotMessage(nostrGroupId, note)) return false
        val manager = account.marmotManager ?: return false
        val rumor = manager.buildAdminDeletionRumor(note.idHex)
        sendMarmotGroupMessage(nostrGroupId, rumor, marmotGroupRelays(nostrGroupId))
        return true
    }

    /**
     * Fetch a user's KeyPackage from relays and add them to a Marmot group.
     * Returns a status message describing the outcome.
     */
    suspend fun fetchKeyPackageAndAddMember(
        nostrGroupId: HexKey,
        memberPubKey: HexKey,
    ): String {
        Log.d("MarmotDbg") {
            "fetchKeyPackageAndAddMember: group=${nostrGroupId.take(8)}… member=${memberPubKey.take(8)}…"
        }
        val manager = account.marmotManager ?: return "Error: Marmot not initialized"
        if (!account.isWriteable()) return "Error: Account is read-only"

        val lookup = lookupInviteKeyPackages(nostrGroupId, memberPubKey) ?: return "Error: Marmot not initialized"
        val keyPackages = lookup.keyPackages

        if (keyPackages.isEmpty()) {
            Log.w("MarmotDbg") {
                "fetchKeyPackageAndAddMember: NO valid KeyPackage found for ${memberPubKey.take(8)}… on any of ${lookup.relays.size} relay(s): ${lookup.relays.map { it.url }}"
            }
            // A post-quantum chat takes only `0x0020` KeyPackages: say so when the user has others.
            val suite =
                manager.groupManager
                    .getGroup(nostrGroupId)
                    ?.cipherSuite
                    ?.id
            val pqSuite = suite != null && MlsCiphersuite.fromId(suite)?.isPostQuantum == true
            // A chat that requires the post-quantum account proof `0x8011` takes only KeyPackages
            // carrying it, which White Noise publishes from MDK 0.24.
            val pqIdentity = manager.pqGroupStatus(nostrGroupId)?.required?.v3 == true
            if (pqSuite || pqIdentity) {
                val anySuite = lookupInviteKeyPackages(nostrGroupId, memberPubKey) { true }
                if (anySuite != null && anySuite.keyPackages.isNotEmpty()) {
                    if (pqSuite) throw MarmotInviteeLacksChatSuiteException(memberPubKey, suite)
                    throw MarmotInviteeLacksPqIdentityException(memberPubKey)
                }
            }
            return "Error: No KeyPackage found for this user. They may not have published one yet."
        }

        Log.d("MarmotDbg") {
            "fetchKeyPackageAndAddMember: got ${keyPackages.size} KeyPackage(s) " +
                "${keyPackages.map { "id=${it.id.take(8)}… kind=${it.kind}" }} authored=${memberPubKey.take(8)}…"
        }

        // The commit goes to the GROUP's relays (its routing component), where
        // every member listens. Our own outbox is only the fallback for a group
        // that names none: a member reading other relays would never see the
        // commit and fall an epoch behind.
        val groupRelays = marmotGroupRelays(nostrGroupId).toList()

        Log.d("MarmotDbg") {
            "fetchKeyPackageAndAddMember: addMarmotGroupMember → groupRelays=${groupRelays.size}: ${groupRelays.map { it.url }}"
        }

        addMarmotGroupMembers(
            nostrGroupId = nostrGroupId,
            keyPackageEvents = keyPackages,
            groupRelays = groupRelays,
        )

        return "Success: Member added to group"
    }

    /**
     * The KeyPackages [memberPubKey] published where an inviter can find them, one per device, each
     * one [nostrGroupId] can take. A group that does not exist yet takes any, which is how a new
     * group checks that everyone it is for can be invited before it is created. Null while Marmot
     * isn't running on this account.
     */
    suspend fun lookupInviteKeyPackages(
        nostrGroupId: HexKey,
        memberPubKey: HexKey,
        /** Which KeyPackages count; the group's own requirement unless the caller asks otherwise. */
        compatible: ((MlsKeyPackage) -> Boolean)? = null,
    ): KeyPackageFetcher.InviteLookup? {
        val manager = account.marmotManager ?: return null

        // Per MIP-00, invitees advertise the relays that host their
        // KeyPackages in a kind:10051 KeyPackageRelayListEvent. Look
        // there first, then fall back to the invitee's NIP-65 outbox
        // (where KeyPackages typically also land), and finally union
        // with our own outbox so we still find packages that ended up
        // on a shared relay.
        val myOutbox = account.outboxRelays.flow.value
        val memberKeyPackageRelays =
            (
                account.cache
                    .getAddressableNoteIfExists(
                        com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
                            .createAddress(memberPubKey),
                    )?.event as? com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
            )?.dialableRelays()?.toSet().orEmpty()
        val memberOutbox =
            account.cache
                .getOrCreateUser(memberPubKey)
                .outboxRelays()
                ?.toSet()
                .orEmpty()
        // Every device of the account: one KeyPackage per publication slot,
        // fresh (30 days), at most 20, none a kind-5 slot deletion withdrew and
        // none the group could not take (foundation/key-packages.md). Only the
        // current kind:30443 counts: a member who publishes legacy kind:443 alone
        // has to republish before they can be invited. Every package that comes
        // back is valid, so it has content.
        val lookup =
            KeyPackageFetcher.fetchForInvite(
                client = account.client.taggedAs(SubPurpose.ENCRYPTED_GROUPS),
                targetPubKey = memberPubKey,
                targetOutbox = memberOutbox,
                myOutbox = myOutbox,
                targetKeyPackageRelays = memberKeyPackageRelays,
                compatible = compatible ?: manager.inviteCompatibility(nostrGroupId),
            )
        if (lookup.keyPackages.isEmpty()) {
            Log.w("MarmotDbg") {
                "lookupInviteKeyPackages: none for ${memberPubKey.take(8)}… " +
                    "(memberKeyPackageRelays=${memberKeyPackageRelays.size}, memberOutbox=${memberOutbox.size}, myOutbox=${myOutbox.size})"
            }
        }
        return lookup
    }

    /**
     * Add a member to a Marmot MLS group.
     * Publishes the commit GroupEvent, then sends the Welcome gift wrap.
     */
    suspend fun addMarmotGroupMember(
        nostrGroupId: HexKey,
        keyPackageEvent: PublishedKeyPackage,
        groupRelays: List<NormalizedRelayUrl>,
    ) = addMarmotGroupMembers(nostrGroupId, listOf(keyPackageEvent), groupRelays)

    /**
     * Add one account's devices — one leaf per KeyPackage in [keyPackageEvents]
     * — to a Marmot MLS group in ONE commit, then send each device its Welcome.
     */
    suspend fun addMarmotGroupMembers(
        nostrGroupId: HexKey,
        keyPackageEvents: List<PublishedKeyPackage>,
        groupRelays: List<NormalizedRelayUrl>,
    ) {
        if (keyPackageEvents.isEmpty()) return
        val memberPubKey = keyPackageEvents.first().pubKey
        Log.d("MarmotDbg") {
            "addMarmotGroupMember: group=${nostrGroupId.take(8)}… member=${memberPubKey.take(8)}… " +
                "devices=${keyPackageEvents.size} groupRelays=${groupRelays.size}"
        }
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        val (commitEvent, welcomeDeliveries) =
            manager.addMembers(
                nostrGroupId = nostrGroupId,
                keyPackageEvents = keyPackageEvents,
                relays = groupRelays,
            )

        // The MLS commit has already been applied to the local group state —
        // surface the new member list in the chatroom now so observers (e.g.
        // MarmotGroupInfoScreen) update without waiting for our own commit to
        // loop back through the relay.
        val chatroom = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        manager.syncMetadataTo(nostrGroupId, chatroom)

        Log.d("MarmotDbg") {
            val commit =
                commitEvent?.let { "kind=${it.signedEvent.kind} id=${it.signedEvent.id.take(8)}…" }
                    ?: "none (founding add, merged locally)"
            "addMarmotGroupMember: built commit $commit welcomeDeliveries=${welcomeDeliveries.size}"
        }

        // Nothing to publish here either way. A normal commit was already
        // published by the manager, which only advances the group once a relay
        // acknowledged it (publish-before-apply); publishing it again would
        // just duplicate the event. A FOUNDING add has no commit at all — the
        // creator was the group's only member, so it merges locally under the
        // empty publication obligation and the invitee gets epoch 1 from the
        // Welcome.
        Log.d("MarmotDbg") {
            commitEvent?.let { "addMarmotGroupMember: commit kind:${it.signedEvent.kind} published to ${groupRelays.size} relay(s)" }
                ?: "addMarmotGroupMember: founding add merged locally, no commit published"
        }

        // Then send the Welcome gift wrap to the new member.
        //
        // Use the same delivery path that NIP-17 DMs (kind:1059) take —
        // computeRelayListToBroadcast() — which has fallbacks for kind:10050
        // → NIP-65 read → relay hints. Empirically, NIP-17 DMs reach the
        // invitee, so this path is the one we know works. We also union
        // with our own outbox + the recipient's dmInboxRelays() as a
        // belt-and-braces measure in case the cache hasn't been hydrated
        // yet for this contact.
        if (welcomeDeliveries.isEmpty()) {
            Log.w("MarmotDbg") {
                "addMarmotGroupMember: no Welcome — invitee ${memberPubKey.take(8)}… will receive nothing!"
            }
        }
        // One Welcome per added KeyPackage, each naming the KeyPackage event it consumed.
        for (welcomeDelivery in welcomeDeliveries) {
            val relayList = welcomeRelays(welcomeDelivery)
            if (relayList.isEmpty()) {
                Log.w("MarmotDbg") {
                    "addMarmotGroupMember: NO relays to deliver welcome gift wrap to ${memberPubKey.take(8)}… — welcome will be silently dropped"
                }
            } else {
                Log.d("MarmotDbg") {
                    "addMarmotGroupMember: publishing welcome gift wrap id=${welcomeDelivery.giftWrapEvent.id.take(8)}… " +
                        "kind:${welcomeDelivery.giftWrapEvent.kind}/${welcomeDelivery.welcomeKind} → ${relayList.size} relay(s): ${relayList.map { it.url }}"
                }
            }
            account.client.publish(welcomeDelivery.giftWrapEvent, relayList)
        }
    }

    /**
     * Where an invitee's Welcome goes: the NIP-17 DM path ([Account.computeRelayListToBroadcast],
     * with its kind 10050 → NIP-65 read → hint fallbacks), plus this account's outbox and the
     * recipient's DM inbox in case the cache has not loaded that contact yet.
     */
    fun welcomeRelays(delivery: WelcomeDelivery): Set<NormalizedRelayUrl> =
        MarmotWelcomeRelays.choose(
            delivery = delivery,
            wrapRoute = account.broadcaster::computeRelayListToBroadcast,
            cache = account.cache,
            ownOutbox = account.outboxRelays.flow.value,
        )

    /** Puts a group upgrade's successor Welcome on the recipient's relays ([welcomeRelays]): whether one took it. */
    suspend fun publishUpgradeWelcome(delivery: WelcomeDelivery): Boolean = account.client.publishAndConfirm(delivery.giftWrapEvent, welcomeRelays(delivery), untilFirstAccept = true)

    /** The app's group-upgrade timer ([MarmotGroupUpgrades.advance]): the groups it moved on. */
    suspend fun advanceGroupUpgrades(): List<HexKey> {
        val manager = account.marmotManager ?: return emptyList()
        if (!account.isWriteable()) return emptyList()
        return MarmotGroupUpgrades.advance(manager, ::publishUpgradeWelcome)
    }

    /** One step of upgrading [nostrGroupId] to the post-quantum suite ([MarmotGroupUpgrades.step]): its successor once there is one. */
    suspend fun stepGroupUpgrade(nostrGroupId: HexKey): HexKey? {
        val manager = checkNotNull(account.marmotManager) { "This account has no Marmot" }
        return MarmotGroupUpgrades.step(manager, nostrGroupId, ::publishUpgradeWelcome)
    }

    /**
     * Relays where this account publishes kind:30443 KeyPackage events.
     *
     * The NIP-65 write set is the discovery rule now — the spec removed the
     * dedicated kind:10051 KeyPackage relay list. The account's own 10051 is
     * still unioned in so peers that have not migrated keep finding us.
     */
    fun keyPackagePublishRelays(): Set<NormalizedRelayUrl> = keyPackageRelayChoice().relays

    /**
     * [keyPackagePublishRelays] and whether it is only the app's defaults standing in for relay
     * lists that have not loaded yet ([MarmotKeyPackageRelays]). [defaults] stand in without a
     * kind:10002 (amy passes its own, which `AMY_BOOTSTRAP_RELAYS` replaces).
     */
    fun keyPackageRelayChoice(defaults: Set<NormalizedRelayUrl> = Constants.eventFinderRelays): MarmotKeyPackageRelays.Choice =
        MarmotKeyPackageRelays.choose(
            nip65Write =
                account.nip65RelayList
                    .nip65Event(account.nip65RelayList.nip65ListNote)
                    ?.let { it.allWriteRelaysNorm()?.toSet() ?: emptySet() },
            otherChosen = account.privateStorageRelayList.flow.value + account.localRelayList.flow.value + account.broadcastRelayList.flow.value,
            defaults = defaults,
            keyPackageList = account.keyPackageRelayList.normalizeKeyPackageRelayListWithBackup(account.keyPackageRelayList.keyPackageListNote),
        )

    // Re-read from the notes on every change of any input, so no two inputs come from different moments.
    private fun keyPackageRelayChoices(): Flow<MarmotKeyPackageRelays.Choice> =
        combine(
            account.nip65RelayList.getNIP65RelayListFlow(),
            account.keyPackageRelayList.getKeyPackageRelayListFlow(),
            account.privateStorageRelayList.flow,
            account.localRelayList.flow,
            account.broadcastRelayList.flow,
        ) { _, _, _, _, _ -> keyPackageRelayChoice() }.distinctUntilChanged()

    /**
     * Where this account's device group lives: the write relays of its kind:10002, the list every
     * device of the account reads, or null while none has loaded (a first login's outbox is the
     * app's defaults, which its other devices may not read).
     */
    fun deviceGroupRelays(): Set<NormalizedRelayUrl>? =
        account.nip65RelayList
            .nip65Event(account.nip65RelayList.nip65ListNote)
            ?.allWriteRelaysNorm()
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }

    /**
     * Moves the device group to [deviceGroupRelays] whenever the account's relay list loads or
     * changes, so its traffic stays on the relays the account's devices share. Runs until
     * [account]'s scope is cancelled.
     */
    suspend fun runMarmotDeviceGroupRelayWatcher() {
        val devices = account.marmotDevices ?: return
        combine(account.nip65RelayList.getNIP65RelayListFlow(), devices.state.map { it.linked }) { _, linked -> if (linked) deviceGroupRelays() else null }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { relays ->
                try {
                    when (devices.followRelays(relays.map { it.url })) {
                        true -> {
                            Log.d("MarmotDbg") { "moved the device group to ${relays.map { it.url }}" }
                        }

                        false -> {
                            Log.w("MarmotDbg") { "no relay confirmed moving the device group to ${relays.size} relay(s)" }
                        }

                        null -> {}
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("MarmotDbg", "could not move the device group to the account's relays", e)
                }
            }
    }

    /**
     * Chats a sibling added this device to: the account accepted them on that device, so they are
     * Known here too; each gets its name and members and its subscription, as a Welcome's would.
     */
    fun onMarmotChatsJoinedBySibling(chats: List<HexKey>) {
        chats.forEach { id ->
            account.marmotGroupList.markAsKnown(id)
            syncAndNotify(id)
        }
    }

    /** Moves [groupId]'s last-read time to [upTo] unless it is already there. */
    fun markMarmotChatReadUpTo(
        groupId: HexKey,
        upTo: Long,
    ) {
        val route = marmotGroupLastReadRoute(groupId)
        if (account.loadLastRead(route) < upTo) account.markAsRead(route, upTo)
    }

    /**
     * History a linked sibling delivered (`account-sync.md` "History deliveries"): already in the
     * message store, indexed here like a restored message. Importing is not reading, so it moves no
     * read position, but it is not news either: the chat's local last-read time moves past it
     * before the messages are indexed, so they show as neither unread in the chat list nor new in
     * Notifications (where they are listed by their own dates, [isReadMarmotMessage]), and raise no
     * system notification: they never pass through the [MarmotGroupNotifier].
     */
    suspend fun indexImportedMarmotHistory(imports: List<MarmotDeviceGroupManager.ImportedHistory>) {
        for (history in imports) {
            val groupId = history.nostrGroupId
            val chatroom = account.marmotGroupList.getOrCreateGroup(groupId)
            // Read before indexing: a cache observer that sees the notes sees them as read already.
            // Clamped to now (importedHistoryReadUpTo): a message dated ahead must not silence the chat.
            importedHistoryReadUpTo(history.events.map { it.createdAt }, TimeUtils.now())?.let { upTo ->
                markMarmotChatReadUpTo(groupId, upTo)
            }
            for (event in history.events) {
                try {
                    val note = indexMarmotGroupInnerEvent(groupId, event).note
                    account.marmotGroupList.addMessage(groupId, note)
                    history.epochs[event.id]?.let { chatroom.recordEpoch(event.id, it) }
                    applyMarmotModeration(groupId, event)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("MarmotDbg", "could not index an imported message of $groupId", e)
                }
            }
            account.marmotGroupList.notifyGroupChanged(groupId)
        }
    }

    /** Each KeyPackage this session published and the relays that accepted it (see [MarmotKeyPackageReach]). */
    private val keyPackageReach = MarmotKeyPackageReach()

    /** The relays that took [event], or null when the device group's gate held it back. */
    private suspend fun publishKeyPackageTo(
        event: KeyPackageEvent,
        relays: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl>? =
        // Every publication of a KeyPackage, a new one or the current one again, passes the device
        // group's gate first: announced in this device's roster entry (primary) or advertised by its
        // leaf (secondary), never after a timeout. amy publishes through the same gate.
        MarmotKeyPackageUpkeep.publishThroughGate(
            account.marmotDevices,
            event,
            publish = {
                keyPackageReach.publish(event, relays) { e, targets ->
                    account.client.publishAndCollectResults(e, targets).mapValues { it.value.accepted }
                }
            },
            accepted = { it.isNotEmpty() },
        )

    /**
     * Keeps this account's KeyPackages on the relays it currently chose: whenever that set
     * changes and is not just the app's defaults, every KeyPackage held is published to the relays
     * it has not reached. A KeyPackage left by an earlier session (this one published none yet)
     * is found on the relays first. Runs until [account]'s scope is cancelled.
     */
    suspend fun runMarmotKeyPackageRelayWatcher() {
        var lookedUpEarlier = false
        keyPackageRelayChoices()
            .filter { !it.provisional && it.relays.isNotEmpty() }
            .collect { choice ->
                val manager = account.marmotManager ?: return@collect
                if (!account.isWriteable()) return@collect
                try {
                    if (!lookedUpEarlier && keyPackageReach.isEmpty()) {
                        lookedUpEarlier = true
                        if (manager.hasActiveKeyPackages()) {
                            val searchOn = choice.relays + account.outboxRelays.flow.value
                            KeyPackageFetcher
                                .fetchKeyPackage(account.client.taggedAs(SubPurpose.ENCRYPTED_GROUPS), account.signer.pubKey, searchOn)
                                ?.takeIf { manager.ownsKeyPackage(it) }
                                ?.let { keyPackageReach.record(it, emptySet()) }
                        }
                    }
                    val held = keyPackageReach.held()
                    held.forEach { (event, reached) ->
                        val missing = MarmotKeyPackageRelays.missing(choice.relays, reached)
                        if (missing.isEmpty()) return@forEach
                        // A KeyPackage a Welcome consumed (its replacement not out yet) is not handed
                        // to more relays: an invite through it could not be opened here.
                        if (!manager.ownsKeyPackage(event)) {
                            keyPackageReach.forget(event)
                            return@forEach
                        }
                        Log.d("MarmotDbg") { "KeyPackage ${event.id.take(8)}… → ${missing.size} newly chosen relay(s): ${missing.map { it.url }}" }
                        // Not a new KeyPackage, so no replacement clock to start: only its reach grows.
                        publishKeyPackageTo(event, missing)
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("MarmotDbg", "KeyPackage relay sync failed", e)
                }
            }
    }

    /**
     * The relays to publish a first KeyPackage on. On a first login the account's relay lists
     * are still loading and the choice is only the app's defaults: wait a little for them, so the
     * KeyPackage goes where inviters look, then take whatever is known (the watcher moves it later).
     */
    private suspend fun awaitKeyPackageRelays(): Set<NormalizedRelayUrl> {
        val now = keyPackageRelayChoice()
        if (!now.provisional) return now.relays
        return withTimeoutOrNull(KEY_PACKAGE_LIST_WAIT_MS) {
            keyPackageRelayChoices().first { !it.provisional }.relays
        } ?: keyPackagePublishRelays()
    }

    /**
     * The pending post-Welcome replacement ([publishMarmotKeyPackagesAfterWelcome]), so several joins
     * share one. Atomic: Welcomes are ingested on many IO coroutines at once.
     */
    @OptIn(ExperimentalAtomicApi::class)
    private val postWelcomeReplacement = AtomicReference<Job?>(null)

    /** A Welcome asked for a replacement while [postWelcomeReplacement] ran ([publishMarmotKeyPackagesAfterWelcome]). */
    @OptIn(ExperimentalAtomicApi::class)
    private val postWelcomeRequestedAgain = AtomicBoolean(false)

    /**
     * The KeyPackage a Welcome consumed, replaced 5 to 25 s later (MDK #4459) rather than at once,
     * so relays cannot pair the join with the replacement's publication by its timing. Joins inside
     * the window share one replacement. In memory: a restart replaces at its next start instead.
     */
    @OptIn(ExperimentalAtomicApi::class)
    fun publishMarmotKeyPackagesAfterWelcome() {
        val current = postWelcomeReplacement.load()
        // Not completed, rather than active: a replacement another caller just set is not started yet.
        if (current != null && !current.isCompleted) {
            // A Welcome that consumed a KeyPackage after the running replacement read what needs
            // rotating (another slot's, or the replacement it just published): it runs again when done.
            postWelcomeRequestedAgain.store(true)
            // Unless it finished meanwhile, perhaps before its completion handler saw the flag: then
            // whichever of the two clears the flag first starts the next one.
            if (!current.isCompleted || !postWelcomeRequestedAgain.compareAndSet(true, false)) return
        }
        val next =
            account.scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                delay(Random.nextLong(POST_WELCOME_REPLACEMENT_MIN_MS, POST_WELCOME_REPLACEMENT_MAX_MS + 1))
                // A request that came during the delay is served by this run.
                postWelcomeRequestedAgain.store(false)
                publishMarmotKeyPackages()
            }
        next.invokeOnCompletion { if (postWelcomeRequestedAgain.compareAndSet(true, false)) publishMarmotKeyPackagesAfterWelcome() }
        // Only one of two Welcomes ingested together sets its replacement; the other's never runs.
        if (postWelcomeReplacement.compareAndSet(current, next)) next.start() else next.cancel()
    }

    /**
     * Publish or rotate KeyPackage events.
     */
    suspend fun publishMarmotKeyPackages() {
        val manager =
            account.marmotManager ?: run {
                Log.w("MarmotDbg") { "publishMarmotKeyPackages: marmotManager is NULL — no-op" }
                return
            }
        if (!account.isWriteable()) {
            Log.w("MarmotDbg") { "publishMarmotKeyPackages: account is not writeable — no-op" }
            return
        }

        if (manager.isUnlinkedDevice()) {
            Log.d("MarmotDbg") { "publishMarmotKeyPackages: this device was unlinked; it publishes no KeyPackage" }
            return
        }

        val relays = keyPackagePublishRelays()
        val needsRotation = manager.needsKeyPackageRotation()
        Log.d("MarmotDbg") {
            "publishMarmotKeyPackages: needsRotation=$needsRotation relays=${relays.size}"
        }

        if (needsRotation) {
            val rotatedEvents = manager.rotateConsumedKeyPackages(relays.toList())
            Log.d("MarmotDbg") {
                "publishMarmotKeyPackages: rotateConsumedKeyPackages produced ${rotatedEvents.size} event(s)"
            }
            rotatedEvents.forEach { event ->
                account.cache.justConsumeMyOwnEvent(event)
                Log.d("MarmotDbg") {
                    "publishMarmotKeyPackages: publishing rotated kind:${event.kind} id=${event.id.take(8)}… " +
                        "→ ${relays.size} relay(s): ${relays.map { it.url }}"
                }
                // Confirmed, not just queued: a consumed KeyPackage displaced
                // from this slot keeps its private keys for 24 hours after its
                // replacement is CONFIRMED published, then they are deleted
                // (`foundation/key-packages.md`). The manager can only start
                // that clock if it hears a relay accepted the replacement.
                publishKeyPackage(manager, event, relays)
            }
            // A rotation we just published makes this device the newest owner.
            // Leaving the old answer in place would keep the banner warning for
            // up to its full life about a state that no longer exists.
            lastOwnerCheck = null
        }
    }

    /**
     * Publish [event], a KeyPackage [manager] just made active, and start its replacement
     * clock once a relay confirms it. A first failure is retried in the background with
     * backoff: the new KeyPackage is already the active one, so nothing else would publish
     * it again, and inviters would keep finding only the one it replaced.
     */
    private suspend fun publishKeyPackage(
        manager: MarmotManager,
        event: KeyPackageEvent,
        relays: Set<NormalizedRelayUrl>,
    ) {
        // [publishKeyPackageTo] holds it back until the device group took its announcement.
        val reached = publishKeyPackageTo(event, relays)
        if (!reached.isNullOrEmpty()) {
            manager.confirmKeyPackagePublished(event)
            return
        }
        Log.w("MarmotDbg") { "KeyPackage ${event.id.take(8)}… not published yet (no relay confirmed it, or its announcement is held); retrying in the background" }
        val ref = KeyPackageUtils.decodeKeyPackage(Base64.decode(event.content)).reference().toHexKey()
        account.scope.launch(Dispatchers.IO) {
            var wait = KEY_PACKAGE_RETRY_FIRST_MS
            var relayFailures = 0
            // Relay failures give up after a few tries; a publication held for its announcement keeps
            // trying (never published unannounced), until this KeyPackage is no longer one to publish.
            while (relayFailures < KEY_PACKAGE_RETRIES) {
                delay(wait)
                wait = (wait * 4).coerceAtMost(KEY_PACKAGE_RETRY_MAX_MS)
                // Only while it is still its slot's KeyPackage: a replaced one is never announced.
                if (manager.keyPackageRotationManager
                        .getBundle(event.dTag())
                        ?.keyPackage
                        ?.reference()
                        ?.toHexKey() != ref
                ) {
                    return@launch
                }
                // Recomputed each time: the relay lists may have loaded since the first attempt,
                // and retrying the app's defaults would keep missing the relays inviters read.
                val now = keyPackagePublishRelays().ifEmpty { relays }
                // Held again for its announcement: not a relay failure, so it keeps trying.
                val reached = publishKeyPackageTo(event, now) ?: continue
                if (reached.isNotEmpty()) {
                    manager.confirmKeyPackagePublished(event)
                    return@launch
                }
                relayFailures++
            }
            Log.w("MarmotDbg") { "KeyPackage ${event.id.take(8)}… was never confirmed by a relay" }
        }
    }

    /**
     * Refreshes each of this device's KeyPackages when it falls due, 6 to 7 days after it was made
     * (`foundation/key-packages.md`, "Refreshing a slot"; MDK samples the same window). Runs until
     * [account]'s scope is cancelled.
     */
    suspend fun runMarmotKeyPackageRefresher() {
        // Whether the last pass refreshed something: a pass that refreshed nothing leaves the due
        // time where it was (a dropped suite's slot, a read-only account, no relays), and going
        // straight round again would spin.
        var refreshedLastPass = true
        while (currentCoroutineContext().isActive) {
            val manager = account.marmotManager ?: return
            // An unlinked device mints no KeyPackage (`MarmotDeviceUnlinkedException`): look again later.
            val unlinked = manager.isUnlinkedDevice()
            delay(keyPackageRefreshWaitMs(if (unlinked) null else manager.nextKeyPackageRefreshAt(), TimeUtils.now(), refreshedLastPass))
            refreshedLastPass = false
            if (unlinked || !account.isWriteable()) continue
            try {
                val relays = keyPackagePublishRelays()
                if (relays.isEmpty()) continue
                val refreshed = manager.refreshAgedKeyPackages(relays.toList())
                if (refreshed.isNotEmpty()) Log.d("MarmotDbg") { "refreshing ${refreshed.size} KeyPackage(s) that reached their weekly refresh" }
                val publisher = keyPackagePublisher(manager)
                refreshed.forEach { publisher.publishKeyPackage(it, relays) }
                if (refreshed.isNotEmpty()) {
                    lastOwnerCheck = null
                    refreshedLastPass = true
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("MarmotDbg", "KeyPackage refresh failed; tried again later", e)
            }
        }
    }

    /**
     * Generate and publish initial KeyPackage for this account.
     */
    suspend fun publishMarmotKeyPackage() {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        val relays = awaitKeyPackageRelays()
        Log.d("MarmotDbg") {
            "publishMarmotKeyPackage: generating + publishing KeyPackage event → ${relays.size} relay(s): ${relays.map { it.url }}"
        }
        // A fresh mint can displace an earlier bundle in the same slot, so the confirmation starts
        // that bundle's grace period like a rotation does. Each other ciphersuite this device runs
        // goes into its derived secondary slot once the primary that lists it is out; amy's
        // `marmot key-package publish` runs the same steps ([MarmotKeyPackageUpkeep.publishFresh]).
        MarmotKeyPackageUpkeep.publishFresh(manager, relays, keyPackagePublisher(manager))
        // Same as the rotation path: we have just changed who owns the newest
        // KeyPackage, so any cached answer is stale by construction.
        lastOwnerCheck = null
    }

    /**
     * Drop this device's copy of a group it has fallen out of sync with, and make sure a
     * fresh KeyPackage is out there for the admin's re-invite. See
     * [MarmotManager.resetOutOfSyncGroup].
     */
    suspend fun resetOutOfSyncMarmotGroup(nostrGroupId: HexKey) {
        val manager = account.marmotManager ?: return
        // The same reset `amy marmot group reset` runs ([MarmotKeyPackageUpkeep.resetOutOfSyncGroup]).
        manager.resetOutOfSyncGroup(nostrGroupId)
        val chatroom = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        chatroom.isOutOfSync.value = false
        chatroom.awaitingReinvite.value = true
        account.marmotGroupList.notifyGroupChanged(nostrGroupId)
        ensureMarmotKeyPackagePublished()
    }

    /**
     * The app's side of [MarmotKeyPackageUpkeep]: a KeyPackage enters the cache, is announced
     * in the device group and retried until a relay confirms it ([publishKeyPackage]); a slot
     * deletion also goes where earlier KeyPackages were held.
     */
    private fun keyPackagePublisher(manager: MarmotManager) =
        object : MarmotKeyPackageUpkeep.Publisher {
            override suspend fun publishKeyPackage(
                event: KeyPackageEvent,
                relays: Set<NormalizedRelayUrl>,
            ) {
                Log.d("MarmotDbg") { "publishing KeyPackage kind:${event.kind} id=${event.id.take(8)}… → ${relays.size} relay(s)" }
                account.cache.justConsumeMyOwnEvent(event)
                publishKeyPackage(manager, event, relays)
            }

            override suspend fun publishSlotDeletion(
                deletion: DeletionRequestEvent,
                relays: Set<NormalizedRelayUrl>,
            ): Boolean {
                val targets = relays + keyPackageReach.held().flatMap { it.second }
                account.cache.justConsumeMyOwnEvent(deletion)
                val accepted =
                    account.client
                        .publishAndCollectResults(deletion, targets)
                        .values
                        .any { it.accepted }
                if (!accepted) {
                    Log.w("MarmotDbg") { "no relay took the deletion of a turned-off ciphersuite's KeyPackage slot; retried on the next pass" }
                }
                return accepted
            }
        }

    /**
     * Ensure the local user has at least one active KeyPackage bundle and
     * a published KeyPackage event on relays. Called from [init] after
     * Marmot state has been restored from disk.
     *
     * - If [KeyPackageRotationManager] already has an active bundle (from
     *   the persisted snapshot), we trust the previous session and do
     *   nothing. The matching kind:30443 should already be on relays from
     *   when the bundle was first generated.
     * - Otherwise we generate a fresh bundle (which is now persisted to
     *   disk by [KeyPackageRotationManager.generateKeyPackage]) and
     *   publish the corresponding event.
     *
     * Best-effort: failures are logged but never propagated. We don't want
     * a flaky relay or missing outbox config at startup to crash account
     * initialization.
     */
    suspend fun ensureMarmotKeyPackagePublished() {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return
        try {
            val hasBundle = manager.hasActiveKeyPackages()
            Log.d("MarmotDbg") {
                "ensureMarmotKeyPackagePublished: hasActiveKeyPackages=$hasBundle for ${account.signer.pubKey.take(8)}…"
            }
            if (!hasBundle) {
                // A fresh one waits for the relay lists, so it is not published to the defaults only.
                publishMarmotKeyPackage()
                return
            }
            // A suite the user turned off has its slot deleted first; then every KeyPackage minted by
            // an older release (fewer app components) or under another post-quantum key is replaced.
            // amy runs the same decisions ([MarmotKeyPackageUpkeep.ensurePublished]).
            MarmotKeyPackageUpkeep.ensurePublished(manager, keyPackagePublishRelays(), keyPackagePublisher(manager))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("MarmotDbg", "ensureMarmotKeyPackagePublished failed: ${e.message}", e)
        }
    }

    /** Whether this account runs the post-quantum suite now; false without Marmot. */
    fun isMarmotPostQuantumSuiteOn(): Boolean = account.marmotManager?.let { MarmotPostQuantumSuite.isOn(it) } ?: false

    /**
     * Turns this account's post-quantum suite [on] or off ([MarmotPostQuantumSuite] says what that
     * does), saves it ([Account.marmotPostQuantumSwitch]) and applies it to the manager now. The
     * KeyPackages follow on the next pass, [ensureMarmotKeyPackagePublished], which deletes or fills
     * the post-quantum slot; the caller runs it after, since it waits on the relays. Returns why it
     * cannot change, without changing anything; null once changed. Throws when the setting could
     * not be saved.
     */
    suspend fun setMarmotPostQuantumSuite(on: Boolean): MarmotPostQuantumSuite.Refusal? {
        val switch = checkNotNull(account.marmotPostQuantumSwitch) { "this account has no post-quantum setting" }
        val manager = account.marmotManager
        if (manager != null) MarmotPostQuantumSuite.refusal(manager, on)?.let { return it }
        switch.setEnabled(on)
        if (manager != null) MarmotPostQuantumSuite.apply(manager, on)
        return null
    }

    /**
     * Creates this account's post-quantum key on a device that waits to be asked for it
     * (`PqSeedState.NOT_SET_UP`), under the password the user types. The KeyPackages follow on the
     * next pass, [ensureMarmotKeyPackagePublished], as in [setMarmotPostQuantumSuite]. Throws when the
     * key could not be kept, or the user chose not to (`MarmotPqIdentity.isUsersChoice`): nothing
     * changed then.
     */
    suspend fun createMarmotPqIdentity() = MarmotPqIdentity.create(account, checkNotNull(account.marmotManager) { "this account has no Marmot" })

    /**
     * Keep this device's leaf in every group advertising every app component
     * the client supports (`app-components/README.md`, "Advertising support").
     * The manager delays each refresh by a random amount within a window of
     * hours, so a new release does not make a whole group commit at once; this
     * loop only gives it a clock. Runs until [account]'s scope is cancelled.
     *
     * Taking the account's post-quantum key from the linker (kind 478) makes every KeyPackage and
     * leaf under the old key stale at once: the loop wakes, replaces the KeyPackages, and checks
     * every minute while the leaves' bounded random delay (MDK's 0 to 15 minutes) runs out.
     */
    suspend fun runMarmotLeafRefreshLoop() {
        var fastUntil = 0L
        while (currentCoroutineContext().isActive) {
            val manager = account.marmotManager ?: return
            if (account.isWriteable()) {
                try {
                    val refreshed = manager.refreshStaleLeaves()
                    if (refreshed.isNotEmpty()) Log.d("MarmotDbg") { "refreshed our leaf in ${refreshed.size} group(s)" }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("MarmotDbg", "leaf refresh pass failed", e)
                }
            }
            val adoptedAt = manager.accountPqKeyAdoptedAt.value
            val wait = if (TimeUtils.now() < fastUntil) PQ_KEY_CHANGE_CHECK_INTERVAL_MS else LEAF_REFRESH_CHECK_INTERVAL_MS
            val adopted = withTimeoutOrNull(wait) { manager.accountPqKeyAdoptedAt.first { it != adoptedAt } }
            if (adopted != null) {
                Log.i("MarmotDbg") { "took the account's post-quantum key: replacing KeyPackages, refreshing leaves" }
                ensureMarmotKeyPackagePublished()
                fastUntil = TimeUtils.now() + MarmotManager.PQ_KEY_CHANGE_REFRESH_WINDOW_SECS + PQ_KEY_CHANGE_CHECK_INTERVAL_MS / 1000
            }
        }
    }

    /**
     * Check if a KeyPackage has been published in this session.
     * The d-tag is a randomly-generated value stored in the KeyPackageRotationManager's
     * persisted snapshot, so there is no fixed address to query in the cache.
     */
    suspend fun hasPublishedKeyPackage(): Boolean {
        val manager = account.marmotManager ?: return false
        return manager.hasActiveKeyPackages()
    }

    /**
     * Ask the relays which install currently owns this account's invites.
     *
     * Deliberately a read, never a self-correcting one. Republishing whenever
     * the answer is [LatestKeyPackageOwner.OTHER_DEVICE] would deadlock two
     * installs against each other — each device's correction is the other's
     * trigger, and neither ever settles — so the decision belongs to the user,
     * with this as the evidence.
     *
     * Queries the same set we publish our own KeyPackages to, which is the
     * inviter's view of us minus their own outbox: `fetchRelaysFor` unions our
     * NIP-65 write set and our legacy kind:10051 with the inviter's outbox, and
     * the first two are exactly [keyPackagePublishRelays].
     */
    suspend fun latestKeyPackageOwner(maxAgeSeconds: Long = 0L): LatestKeyPackageOwner {
        val manager = account.marmotManager ?: return LatestKeyPackageOwner.NONE
        val relays = keyPackagePublishRelays()
        if (relays.isEmpty()) return LatestKeyPackageOwner.NONE

        // A passive caller (the groups-screen banner) may reuse a recent answer.
        // Without this, every entry to that screen fanned a REQ out across the
        // whole write set — and the thing it asks about only changes when
        // another device publishes, which is rare enough to cache.
        val cached = lastOwnerCheck
        if (maxAgeSeconds > 0 && cached != null) {
            val maxAge =
                if (cached.second == LatestKeyPackageOwner.NONE) {
                    minOf(maxAgeSeconds, NONE_MAX_AGE_SECONDS)
                } else {
                    maxAgeSeconds
                }
            if (TimeUtils.now() - cached.first <= maxAge) return cached.second
        }

        val latest = fetchOwnLatestKeyPackage(relays)
        val owner = ownerOf(latest)
        Log.d("MarmotDbg") {
            "latestKeyPackageOwner: newest KeyPackage id=${latest?.id?.take(8)}… " +
                "createdAt=${latest?.createdAt} owner=$owner"
        }
        // Cached even when nothing was found: that answer cost the same fan-out
        // as any other, so leaving it uncached would re-run the whole query on
        // every entry for exactly the accounts with nothing on their relays.
        lastOwnerCheck = TimeUtils.now() to owner
        return owner
    }

    /** This account's newest KeyPackage on [relays], whichever of its devices published it. */
    suspend fun fetchOwnLatestKeyPackage(relays: Set<NormalizedRelayUrl>): KeyPackageEvent? = KeyPackageFetcher.fetchKeyPackage(account.client.taggedAs(SubPurpose.ENCRYPTED_GROUPS), account.signer.pubKey, relays)

    /** Which install can open an invite made with [latest], the account's newest KeyPackage. */
    suspend fun ownerOf(latest: KeyPackageEvent?): LatestKeyPackageOwner =
        when {
            latest == null -> LatestKeyPackageOwner.NONE
            account.marmotManager?.ownsKeyPackage(latest) == true -> LatestKeyPackageOwner.THIS_DEVICE
            else -> LatestKeyPackageOwner.OTHER_DEVICE
        }

    /**
     * The user-initiated republish behind the invite-device banner and the
     * settings row. Returns whether a relay actually accepted the KeyPackage.
     *
     * Deliberately not [publishMarmotKeyPackage]. That one is the best-effort
     * startup path: it early-returns in silence for a read-only account or an
     * empty relay set and then hands the event to a fire-and-forget
     * `client.publish`, so a caller reporting the outcome to someone watching
     * would call every one of those failures a success.
     */
    suspend fun republishKeyPackageConfirmed(): Boolean {
        val manager = account.marmotManager ?: return false
        if (!account.isWriteable()) return false
        // An unlinked device publishes no KeyPackage (`device-group.md` "On the removed device").
        if (manager.isUnlinkedDevice()) return false
        val relays = keyPackagePublishRelays()
        if (relays.isEmpty()) return false

        // Minting no longer destroys the displaced bundle — the rotation
        // manager retains it, keyed by the event id it was published as — but
        // every regeneration still costs a keypair, a relay round trip, and a
        // slot in the bounded retention map, where it can evict a bundle
        // someone is about to invite us through. Republishing when we already
        // own the newest KeyPackage buys none of that back, since the answer
        // cannot change, so that case is a no-op reporting success truthfully.
        if (latestKeyPackageOwner() == LatestKeyPackageOwner.THIS_DEVICE) {
            Log.d("MarmotDbg") { "republishKeyPackageConfirmed: already the newest; not minting" }
            return true
        }

        val event = manager.generateKeyPackageEvent(relays.toList())
        account.cache.justConsumeMyOwnEvent(event)
        // Null: held for its announcement in the device group, so not published either.
        val reached = publishKeyPackageTo(event, relays)
        val accepted = !reached.isNullOrEmpty()
        Log.d("MarmotDbg") {
            "republishKeyPackageConfirmed: id=${event.id.take(8)}… accepted=$accepted on ${relays.size} relay(s)"
        }
        // The answer we just changed; a stale cache would keep the banner up.
        lastOwnerCheck = if (accepted) TimeUtils.now() to LatestKeyPackageOwner.THIS_DEVICE else null
        return accepted
    }

    /**
     * Create a new Marmot MLS group under the CURRENT profile.
     *
     * Not the legacy `0xF2EE` shape. A current-profile peer refuses a leaf
     * with no account identity proof, and a legacy group cannot be upgraded
     * into one afterwards — its existing leaves have no proofs to add — so the
     * profile is decided here, once, and never migrated. Groups made the old
     * way are joinable only by other legacy clients.
     *
     * The name, description, retention and the routing component (the
     * `nostr_group_id` every kind-445 event is addressed to, and the relays)
     * go in at epoch 0. The avatar and the media policy are later commits:
     * `BaseAccountViewModel.createMarmotGroup` makes them.
     */
    suspend fun createMarmotGroup(
        nostrGroupId: HexKey,
        name: String = "",
        description: String = "",
        /**
         * Disappearing messages (`0x8005`), or null for off. Fixed at creation:
         * promoting a component to required later needs its state installed by
         * a prior commit, which this path does not make.
         */
        disappearingMessageSecs: ULong? = null,
    ) {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return
        val relays =
            account.outboxRelays.flow.value
                .map { it.url }
        val profile = if (name.isEmpty() && description.isEmpty()) null else GroupProfileV1(name, description)
        // No invitee is known yet: a chat with this account's linked devices in it starts on the
        // strongest suite they all run (`0x0020` by default), one founded alone on `0x0001`
        // ([MarmotCiphersuites.founding]). A later invitee needs a KeyPackage of that suite.
        val devices = account.marmotDevices
        val ciphersuite =
            MarmotCiphersuites.foundingForNewChat(
                supported = manager.supportedCiphersuites,
                deviceGroupsOn = devices != null,
                devicesLinked = devices?.state?.value?.linked == true,
                retention = disappearingMessageSecs != null,
            )
        if (devices != null && disappearingMessageSecs == null) {
            // With device groups on, the chat starts with this account's linked devices in it.
            devices.createChat(nostrGroupId, relays, profile, ciphersuite = ciphersuite)
        } else {
            // A retention chat starts alone; linked devices join it through a later gap fill.
            manager.createCurrentProfileGroup(
                nostrGroupId = nostrGroupId,
                relays = relays,
                profile = profile,
                retention = disappearingMessageSecs?.let { MessageRetentionV1(it) },
                ciphersuite = ciphersuite,
            )
        }
        // Creator owns the group — mark it as "known" immediately so it
        // doesn't appear under "New Requests" before the first message.
        account.marmotGroupList.markAsKnown(nostrGroupId)
        syncAndNotify(nostrGroupId)
    }

    /**
     * Copy the group's current MLS state (name, admins, members, relays) into its
     * chatroom and tell the list to re-render it. For actions that commit outside the
     * paths here which already sync.
     */
    fun syncAndNotify(nostrGroupId: HexKey) {
        val manager = account.marmotManager ?: return
        manager.syncMetadataTo(nostrGroupId, account.marmotGroupList.getOrCreateGroup(nostrGroupId))
        account.marmotGroupList.notifyGroupChanged(nostrGroupId)
    }

    /**
     * While a chat is open: shares each settled change of its last-read time with this account's
     * other devices ([shareMarmotReadPosition]). Returns at once while device groups are off. When
     * the chat closes before the last change settled, that change is shared from the account's
     * scope, so a quick look at a chat still moves the other devices' read position.
     */
    @OptIn(FlowPreview::class)
    suspend fun shareMarmotReadPositions(nostrGroupId: HexKey) {
        if (account.marmotDevices == null) return
        val latest = MutableStateFlow<Long?>(null)
        val shared = MutableStateFlow<Long?>(null)
        try {
            account
                .loadLastReadFlow(marmotGroupLastReadRoute(nostrGroupId))
                .onEach { latest.value = it }
                .debounce(READ_POSITION_SETTLE_MS)
                .collect { readUpTo ->
                    shared.value = readUpTo
                    shareMarmotReadPositionQuietly(nostrGroupId, readUpTo)
                }
        } finally {
            val unsent = latest.value
            if (unsent != null && unsent != shared.value) {
                account.scope.launch(Dispatchers.IO) { shareMarmotReadPositionQuietly(nostrGroupId, unsent) }
            }
        }
    }

    private suspend fun shareMarmotReadPositionQuietly(
        nostrGroupId: HexKey,
        readUpTo: Long,
    ) {
        try {
            shareMarmotReadPosition(nostrGroupId, readUpTo)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("MarmotDbg", "could not share the read position of ${nostrGroupId.take(8)}", e)
        }
    }

    /**
     * With device groups on and this device linked: tells the account's other devices that the user
     * read [nostrGroupId] up to [readUpTo] (the chat's last-read time), as the furthest message at or
     * before it whose epoch this run saw. Positions only move forward, so a repeat sends nothing.
     */
    suspend fun shareMarmotReadPosition(
        nostrGroupId: HexKey,
        readUpTo: Long,
    ) {
        val devices = account.marmotDevices ?: return
        if (!devices.state.value.linked || devices.isDeviceGroup(nostrGroupId)) return
        val position =
            account.marmotGroupList.rooms
                .get(nostrGroupId)
                ?.readPositionAt(readUpTo) ?: return
        devices.markRead(nostrGroupId, position.epoch, position.createdAt, position.eventId)
    }

    /**
     * [innerEvent] is new in [nostrGroupId]: a system notification, unless it is no chat
     * ([MarmotGroupNotifier.notifies]), an admin removed it, or the chat is muted.
     */
    suspend fun notifyMarmotGroupMessage(
        nostrGroupId: HexKey,
        innerEvent: Event,
    ) {
        if (!MarmotGroupNotifier.notifies(innerEvent)) return
        if (account.marmotGroupList.isAdminRemoved(nostrGroupId, innerEvent.id)) return
        // The chat's setting is its newest group's: a message still in flight in a predecessor counts too.
        if (account.marmotChatSettings.state.value
                .isMuted(account.marmotGroupList.headOf(nostrGroupId))
        ) {
            return
        }
        account.marmotNotifier().notifyGroupMessage(innerEvent, nostrGroupId, account)
    }

    /**
     * The user pins, mutes or archives [nostrGroupId] on this device (or undoes it). With device
     * groups on and this device linked, the change also goes to the account's other devices
     * (`account-sync.md` "Small state"), which apply it to their copy of the chat. Archiving unpins
     * (both changes go to the siblings); unarchiving lets a pin a sibling settled on meanwhile apply.
     */
    suspend fun setMarmotChatSetting(
        nostrGroupId: HexKey,
        setting: MarmotChatSetting,
        on: Boolean,
    ) {
        val changes = account.marmotChatSettings.setAll(nostrGroupId, setting, on)
        if (changes.isEmpty()) return
        val devices = account.marmotDevices ?: return
        if (!devices.state.value.linked || devices.isDeviceGroup(nostrGroupId)) return
        changes.forEach { (changed, value) -> devices.changeSetting(nostrGroupId, changed, value) }
        if (setting == MarmotChatSetting.ARCHIVE && !on) applyMarmotSmallState(devices.groups.smallState())
    }

    /**
     * Applies the account's small state, as the device group settled it, to this device's chats:
     * each read position marks its chat read up to that message (`Read positions`: only forward),
     * and each pin, mute and archive value becomes this chat's. Chats this device does not hold are
     * skipped; their items wait in the device group's state until they arrive.
     */
    suspend fun applyMarmotSmallState(state: AccountSyncState) {
        val manager = account.marmotManager ?: return
        account.marmotChatSettings.applySmallState(
            state,
            manager,
            skip = { id -> account.marmotDevices?.isDeviceGroup(id) == true },
            // The unpin a sibling's archive brought here is this device's change: the siblings hear it.
            onLocalChange = { nostrId, setting, value -> account.marmotDevices?.changeSetting(nostrId, setting, value) },
        ) { nostrId, read ->
            val route = marmotGroupLastReadRoute(nostrId)
            if (read.at > account.loadLastRead(route)) account.markAsRead(route, read.at)
        }
    }

    /**
     * A ReInit moved [predecessor] to [successor]: its pin, mute and archive move to the successor
     * ([MarmotChatSettings.carry]), whose id the lists, filters and notifications read. With device
     * groups on and this device linked, the carried values go to the account's other devices as a
     * seed; a value the device group already holds for the successor (a sibling followed first, or
     * the user changed it there) wins, here too. Each sibling that follows the lineage carries its
     * own copy, which matches, so the chat keeps its settings wherever the successor arrives first.
     */
    suspend fun carryMarmotChatSettings(
        predecessor: HexKey,
        successor: HexKey,
    ) {
        val devices = account.marmotDevices?.takeIf { it.state.value.linked }
        val settled =
            if (devices == null) {
                emptySet()
            } else {
                val mlsId =
                    account.marmotManager
                        ?.groupManager
                        ?.getGroup(successor)
                        ?.groupId
                        ?.toHexKey()
                val held = devices.groups.smallState()
                if (mlsId == null) emptySet() else MarmotChatSetting.entries.filterTo(HashSet()) { held.held("$mlsId/${it.wireName}") != null }
            }
        val carried = account.marmotChatSettings.carry(predecessor, successor, settled)
        if (devices != null && carried.isNotEmpty()) devices.seedSmallState(carried)
    }

    /** `Starting`: this device's own pins, mutes and archives, given to the device group it now trusts. */
    suspend fun seedMarmotSmallState() {
        val devices = account.marmotDevices ?: return
        if (!devices.state.value.linked) return
        val seeded =
            devices.seedSmallState(
                account.marmotChatSettings.state.value
                    .nonDefault(),
            )
        if (seeded > 0) Log.d("MarmotDbg") { "seeded $seeded chat setting(s) into the device group" }
    }

    /**
     * The user accepts the pending invitation to [nostrGroupId] (the chat was joined when its Welcome
     * arrived; this only stops it asking). With device groups on, the account's acceptance goes to
     * its other devices, whose copies of the same invitation stop asking too. Without them, or on a
     * read-only login, only this device's record changes; a held decision goes out with the next
     * broadcast. Throws when the acceptance could not be recorded.
     */
    suspend fun acceptMarmotInvitation(nostrGroupId: HexKey) {
        val manager = account.marmotManager ?: return
        val devices = account.marmotDevices
        if (devices != null && account.isWriteable() && !devices.isDeviceGroup(nostrGroupId)) {
            devices.acceptInvitation(nostrGroupId)
        } else {
            // No device group to tell: anything this returns waits for the next broadcast.
            manager.acceptInvitation(nostrGroupId)
        }
    }

    /**
     * The user declines the invitation to [nostrGroupId]. Declining is leaving
     * ([leaveMarmotGroup]): the account's decline is recorded first, so its other devices that
     * joined through the same invitation leave the chat as well.
     */
    suspend fun declineMarmotInvitation(
        nostrGroupId: HexKey,
        groupRelays: Set<NormalizedRelayUrl> = marmotGroupRelays(nostrGroupId),
        publish: suspend (Event, Set<NormalizedRelayUrl>) -> Unit = { event, relays -> account.client.publish(event, relays) },
    ) = leaveMarmotGroup(nostrGroupId, groupRelays, publish)

    /** The user saw that [nostrGroupId] was accepted on another of the account's devices. */
    suspend fun acknowledgeMarmotInvitation(nostrGroupId: HexKey) {
        account.marmotManager?.acknowledgeInvitation(nostrGroupId)
    }

    /**
     * Leave a Marmot MLS group: step down if an admin (naming an heir when no
     * other admin is a member, see [MarmotManager.leave]), publish the
     * SelfRemove proposal and drop the chatroom.
     */
    suspend fun leaveMarmotGroup(
        nostrGroupId: HexKey,
        groupRelays: Set<NormalizedRelayUrl>,
        /** How the SelfRemove goes out: the account's client; `amy` waits for the relays' answers. */
        publish: suspend (Event, Set<NormalizedRelayUrl>) -> Unit = { event, relays -> account.client.publish(event, relays) },
    ) {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        // The decline that takes this account's other devices out too, sent while still a member.
        account.marmotDevices?.beforeLeave(nostrGroupId)
        val departure = manager.leave(nostrGroupId, groupRelays.toList())
        // manager.leave already wiped MLS state, relay subscriptions and
        // the persisted message log. Drop the in-memory chatroom too — that
        // releases the strong refs to the decrypted inner notes so LocalCache
        // (which holds them weakly) can GC them, and the Notification feed
        // (which iterates account.marmotGroupList.rooms) stops surfacing the group.
        account.marmotGroupList.removeGroup(nostrGroupId)
        account.marmotChatSettings.forget(nostrGroupId)
        customEmoji.forget(nostrGroupId)
        departure.selfRemove?.let { publish(it.signedEvent, groupRelays) }
    }

    /**
     * User-initiated "nuclear" reset for the Marmot subsystem.
     *
     * Wipes every MLS group, every retained epoch secret, every persisted
     * KeyPackage bundle, every relay subscription and every in-memory
     * chatroom associated with this account. Does NOT broadcast any
     * SelfRemove/leave commits to peers — if the user is in this flow at
     * all, local state may already be unusable and a graceful leave is
     * probably not possible. Peers will see the user as unresponsive until
     * their next commit evicts the stale leaf.
     *
     * A fresh KeyPackage will be republished lazily on the next
     * `ensureMarmotKeyPackagePublished` cycle, so the account remains
     * reachable for future group invites.
     */
    suspend fun resetMarmotState() {
        Log.w("MarmotDbg") { "resetMarmotState(): wiping all Marmot state for ${account.signer.pubKey.take(8)}…" }
        account.marmotManager?.resetAllState()
        for (groupId in account.marmotGroupList.allGroupIds()) {
            account.marmotGroupList.removeGroup(groupId)
            customEmoji.forget(groupId)
        }
    }

    /**
     * Remove a member — an ACCOUNT — from a Marmot MLS group: every leaf it
     * holds, one per device, in one commit, and its admin seat with them
     * (`protocol-core/member-departure.md`). Removing one leaf would leave the
     * account a member through its other devices.
     * Publishes the commit GroupEvent to group relays.
     */
    suspend fun removeMarmotGroupMember(
        nostrGroupId: HexKey,
        targetPubKey: HexKey,
        groupRelays: Set<NormalizedRelayUrl>,
    ) {
        Log.d("MarmotDbg") {
            "removeMarmotGroupMember: group=${nostrGroupId.take(8)}… target=${targetPubKey.take(8)}… " +
                "groupRelays=${groupRelays.size}"
        }
        val manager =
            account.marmotManager ?: run {
                Log.w("MarmotDbg") { "removeMarmotGroupMember: marmotManager is NULL — no-op" }
                return
            }
        if (!account.isWriteable()) {
            Log.w("MarmotDbg") { "removeMarmotGroupMember: account is not writeable — no-op" }
            return
        }

        val outbound = manager.removeAccount(nostrGroupId, targetPubKey, groupRelays.toList())
        Log.d("MarmotDbg") {
            "removeMarmotGroupMember: built commit kind=${outbound.signedEvent.kind} id=${outbound.signedEvent.id.take(8)}…"
        }
        val chatroom = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        manager.syncMetadataTo(nostrGroupId, chatroom)
        Log.d("MarmotDbg") {
            "removeMarmotGroupMember: commit id=${outbound.signedEvent.id.take(8)}… " +
                "published to ${groupRelays.size} relay(s): ${groupRelays.map { it.url }}"
        }
    }

    /**
     * Update a Marmot MLS group's metadata (name, description, etc.).
     * Publishes the commit GroupEvent to group relays.
     */
    suspend fun updateMarmotGroupMetadata(
        nostrGroupId: HexKey,
        metadata: com.vitorpamplona.marmot.mip01Groups.MarmotGroupData,
        groupRelays: Set<NormalizedRelayUrl>,
    ) {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        manager.updateGroupMetadata(nostrGroupId, metadata, groupRelays.toList())
        // The commit was published and acknowledged before it became canonical,
        // so the local state is already the one peers will see — surface it now
        // rather than waiting for our own event to loop back.
        val chatroom = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        manager.syncMetadataTo(nostrGroupId, chatroom)
    }

    /**
     * Disband a Marmot MLS group (`marmot.group.lifecycle.v1`, `0x800c`).
     *
     * Irreversible and absorbing: every member's copy terminalizes when they
     * apply the commit, and there is no commit that walks it back. The caller
     * MUST have confirmed with a human first — this layer only refuses what is
     * structurally impossible (a non-admin, a legacy group, a second disband),
     * which is not the same as asking.
     *
     * Deliberately NOT silent on failure the way the other actions here are: a
     * disband that did not happen must not look like one that did, so the
     * exception propagates to the caller's error path.
     *
     * It is no longer terminal the moment it is published, either: the Commit
     * is admitted as a convergence candidate and only a SELECTED one moves the
     * group to `Disbanded`, so between the two the request sits behind a
     * durable `Disbanding` gate. Reporting that distinction is the whole point
     * of the return value — announcing "group disbanded" for a request that is
     * still pending is the one thing a terminal action must never do.
     *
     * @return true when the group is terminal now; false when the request is
     *   durable and unresolved, which is not a failure.
     */
    suspend fun disbandMarmotGroup(
        nostrGroupId: HexKey,
        groupRelays: Set<NormalizedRelayUrl>,
    ): Boolean {
        val manager = account.marmotManager ?: return false
        if (!account.isWriteable()) return false

        manager.disbandGroup(nostrGroupId, groupRelays.toList())
        val chatroom = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        manager.syncMetadataTo(nostrGroupId, chatroom)
        return manager.lifecycle(nostrGroupId) == GroupLifecycleState.DISBANDED
    }

    /**
     * Commit the `encrypted-media-v2` policy (`0x800b`) for a group.
     *
     * Creation deliberately leaves this off — `CurrentProfileGroupFactory`
     * explains why: carrying it at epoch 0 would make our GroupContext differ
     * from the reference's for the same inputs, and would force every joiner to
     * advertise `0x800b` before it could be added. The spec's answer is that "a
     * group that wants a media policy commits one", and until now nothing on
     * Android could, so `marmotUsesEncryptedMediaV2` was false for every group
     * this app created and attachments always fell back to MIP-04.
     *
     * Enable-only on purpose. Changing the policy later is the same commit;
     * REMOVING it is a different question the component does not answer, and
     * inventing a removal that strands members mid-upload is not something to
     * guess at.
     *
     * The endpoints come from the account's own Blossom server list, because a
     * policy naming servers the uploader does not use would describe a group
     * nobody can actually post media to. An account without one uploads to the
     * default list (the same one the upload picker offers and falls back
     * through), so that is what its policy names. In a local-only run
     * ([LocalOnlyNetwork]) only reachable servers count, so a lab account with no
     * local Blossom server creates groups without a policy.
     */
    fun marmotMediaPolicyServers(): List<String> =
        MarmotMediaPolicyServers.of(
            account.blossomServers.flow.value.ifEmpty {
                account.blossomServers.hostNameFlow.value
                    .filter { it.type == ServerType.Blossom }
                    .map { it.baseUrl }
            },
        )

    suspend fun enableMarmotEncryptedMediaV2(nostrGroupId: HexKey) {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        val servers = marmotMediaPolicyServers()
        require(servers.isNotEmpty()) {
            "Cannot enable encrypted media without at least one Blossom server configured"
        }
        val policy = EncryptedMediaPolicyV2.forBlossom(servers)
        manager.setEncryptedMediaPolicy(nostrGroupId, policy, marmotGroupRelays(nostrGroupId).toList())
        val chatroom = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        manager.syncMetadataTo(nostrGroupId, chatroom)
    }

    /**
     * Set or clear the group's plain-`https` avatar link
     * (`marmot.group.avatar-url.v1`, `0x8007`).
     *
     * The lightweight avatar carrier: no Blossom upload, no key material, just
     * a URL every Marmot client can render. A blank [url] clears it, which
     * falls the group back to its encrypted Blossom image if it has one — the
     * two carriers coexist and this one wins while it is set.
     */
    suspend fun setMarmotGroupAvatarUrl(
        nostrGroupId: HexKey,
        url: String,
        groupRelays: Set<NormalizedRelayUrl>,
    ) {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        val avatar = url.trim().takeIf { it.isNotEmpty() }?.let { GroupAvatarUrlV1(MarmotWebUrl.normalize(it, label = "avatar URL")) }
        manager.setGroupAvatarUrl(nostrGroupId, avatar, groupRelays.toList())
        val chatroom = account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        manager.syncMetadataTo(nostrGroupId, chatroom)
    }

    /**
     * Grant admin privileges to [targetPubKey] in a Marmot MLS group by
     * appending them to `admin_pubkeys` via a GroupContextExtensions commit.
     *
     * No-op if the group has no prior metadata (shouldn't happen outside the
     * first bootstrap commit) or the target is already an admin. Callers
     * must be an admin themselves — the MLS engine enforces this via the
     * MIP-03 authorization gate in `enforceAuthorizedProposalSet`.
     */
    suspend fun grantMarmotGroupAdmin(
        nostrGroupId: HexKey,
        targetPubKey: HexKey,
        groupRelays: Set<NormalizedRelayUrl>,
    ) {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        val view = manager.groupView(nostrGroupId) ?: return
        if (view.adminPubkeys.contains(targetPubKey)) return

        manager.setGroupAdmins(nostrGroupId, view.adminPubkeys + targetPubKey, groupRelays.toList())
        // The commit is canonical once published; without this the roster and the
        // admin badges keep the pre-commit admin list until our own echo or a restart.
        manager.syncMetadataTo(nostrGroupId, account.marmotGroupList.getOrCreateGroup(nostrGroupId))
    }

    /**
     * Revoke admin privileges from [targetPubKey]. Rejects any change that
     * would leave no admin among the members ([MarmotGroupPermissions.canDemote]);
     * peers refuse that commit as admin depletion.
     */
    suspend fun revokeMarmotGroupAdmin(
        nostrGroupId: HexKey,
        targetPubKey: HexKey,
        groupRelays: Set<NormalizedRelayUrl>,
    ) {
        val manager = account.marmotManager ?: return
        if (!account.isWriteable()) return

        val view = manager.groupView(nostrGroupId) ?: return
        if (!view.adminPubkeys.contains(targetPubKey)) return
        val members = manager.memberAccounts(nostrGroupId).map { it.pubkey }
        check(MarmotGroupPermissions.canDemote(view.adminPubkeys, members, account.signer.pubKey, targetPubKey)) {
            "Cannot revoke the last admin among the members of a Marmot group (MIP-03)"
        }

        manager.setGroupAdmins(nostrGroupId, view.adminPubkeys.filter { it != targetPubKey }, groupRelays.toList())
        // The commit is canonical once published; without this the roster and the
        // admin badges keep the pre-commit admin list until our own echo or a restart.
        manager.syncMetadataTo(nostrGroupId, account.marmotGroupList.getOrCreateGroup(nostrGroupId))
    }

    // ---- Encrypted custom emoji, polls (MDK 0.11/0.12 interop) --------------

    /**
     * Where custom-emoji images are fetched from and their ciphertext uploaded
     * to. Set by the platform; null keeps the old public-URL emoji behaviour.
     */
    var emojiMediaPort: MarmotEmojiMediaPort? = null

    /**
     * The custom-emoji encryption every Marmot send shares with amy ([MarmotCustomEmojiAttacher]):
     * same download, upload, reuse per epoch, tag layout and limits.
     */
    val customEmoji by lazy {
        MarmotCustomEmojiAttacher(
            manager = { account.marmotManager },
            port = { emojiMediaPort },
            signerPubKey = account.signer.pubKey,
        )
    }

    /** See [MarmotCustomEmojiAttacher.attach]. */
    suspend fun withEncryptedCustomEmoji(
        nostrGroupId: HexKey,
        rumor: Event,
        emojis: List<EmojiUrlTag>,
        maxTotalTags: Int? = null,
        onEmojiNotAttached: () -> Unit = {},
    ): PinnedRumor = customEmoji.attach(nostrGroupId, rumor, emojis, maxTotalTags, onEmojiNotAttached)

    /**
     * React to a Marmot message, carrying a custom emoji as an encrypted
     * attachment of the reaction (MDK's `reactWithMedia`): `e` names the
     * target, then the `imeta`, then the `emoji` tag. Anything that is not a
     * custom emoji, or a custom emoji that cannot be attached, takes the
     * ordinary [reactToMarmotMessage] path.
     */
    suspend fun reactToMarmotMessageWithMedia(
        nostrGroupId: HexKey,
        target: Note,
        reaction: String,
        /** Called when the custom emoji could not be attached and the reaction goes out as text. */
        onEmojiNotAttached: () -> Unit = {},
    ) {
        val shortcode = MarmotCustomEmoji.reactionShortcode(reaction)
        val targetEvent = target.event
        if (shortcode == null || emojiMediaPort == null || targetEvent == null || account.marmotManager == null) {
            reactToMarmotMessage(nostrGroupId, target, reaction)
            return
        }
        if (target.reactionsOfAuthorLike(account.userProfile(), reaction).isNotEmpty()) return
        // The picture comes from the account's own packs, by shortcode. The URL in [reaction] may be
        // another member's ciphertext (a chip tapped) or any URL a peer wrote, and is never fetched.
        val emoji = account.emoji.findEmojiTags(shortcode).firstOrNull()
        val pinned = emoji?.let { customEmoji.reaction(nostrGroupId, targetEvent.id, it) }
        if (pinned == null) {
            // As text: the bare shortcode carries no emoji tag, so no receiver fetches a public URL.
            onEmojiNotAttached()
            reactToMarmotMessage(nostrGroupId, target, shortcode)
            return
        }
        sendMarmotGroupMessage(nostrGroupId, pinned.rumor, marmotGroupRelays(nostrGroupId), pinned.epoch)
    }

    /**
     * Build a Marmot poll (kind 1068) for [nostrGroupId], or null when the input
     * breaks MDK's profile ([MarmotPolls.pollTags]). Returned rather than sent,
     * so the caller shows it through the usual show-then-publish path.
     */
    suspend fun buildMarmotPoll(
        question: String,
        options: List<String>,
        type: MarmotPolls.PollType,
        endsAt: Long?,
        /** The accounts the question and options mention, `p`-tagged as a message tags them. */
        mentions: List<PTag> = emptyList(),
    ): Event? = MarmotPollRumors.poll(account.signer.pubKey, question, options, type, endsAt, mentions)

    /**
     * Build a vote (kind 1018) on [poll] choosing [optionIds], or null when the
     * poll is closed, invalid, or the selection does not fit it. A vote is the
     * voter's complete selection, replacing any earlier one.
     */
    suspend fun buildMarmotPollVote(
        poll: Event,
        optionIds: List<String>,
    ): Event? {
        val now = TimeUtils.now()
        val revision = MarmotPolls.nextRevision(account.signer.pubKey, poll.id, now, ownPollResponses(poll), withdrawal = false)
        return MarmotPollRumors.vote(account.signer.pubKey, poll, optionIds, now, revision)
    }

    /**
     * This account's responses to [poll] the poll's tally holds, sent or still in flight: what
     * [MarmotPolls.nextRevision] needs so a change within the same second outranks the last one.
     */
    private fun ownPollResponses(poll: Event): List<Event> {
        val me = account.signer.pubKey
        val responses =
            account.cache
                .getNoteIfExists(poll.id)
                ?.pollStateOrNull()
                ?.responses
                ?.value
                ?.allResponses ?: return emptyList()
        return responses.mapNotNull { note -> note.event?.takeIf { it.pubKey == me } }
    }

    /**
     * Withdraw this account's vote on [poll] in [nostrGroupId] (MDK 0.24's withdrawal, which
     * White Noise reads): the account then has no vote, and may vote again while the poll is open.
     * False when the poll is closed or invalid, or (as MDK refuses) a vote of ours is stamped
     * after now, so the withdrawal would not win.
     */
    suspend fun withdrawMarmotPollVote(
        nostrGroupId: HexKey,
        poll: Event,
    ): Boolean =
        pollResponseMutex.withLock {
            val me = account.signer.pubKey
            val now = TimeUtils.now()
            val mine = ownPollResponses(poll)
            if (mine.any { it.createdAt > now }) return@withLock false
            val revision = MarmotPolls.nextRevision(me, poll.id, now, mine, withdrawal = true)
            val withdrawal = MarmotPollRumors.withdraw(me, poll, now, revision) ?: return@withLock false
            sendMarmotGroupMessage(nostrGroupId, withdrawal, marmotGroupRelays(nostrGroupId))
            true
        }

    /**
     * Report [target], a message in [nostrGroupId], to the group's members for [type] (a kind
     * 1984 inside the group, `features/content-moderation.md`). Every member sees the report
     * and who sent it. NIP-56 reasons MDK does not read go as "other", with the reason kept as
     * the explanation when there is none, so White Noise still counts the report.
     */
    suspend fun reportMarmotMessage(
        nostrGroupId: HexKey,
        target: Note,
        type: ReportType,
        explanation: String,
    ): Boolean {
        val manager = account.marmotManager ?: return false
        val targetEvent = target.event ?: return false
        val reason = MarmotReport.Reason.parse(type.code) ?: MarmotReport.Reason.OTHER
        val text = if (explanation.isBlank() && reason.code != type.code) type.code else explanation
        val rumor = manager.buildReportRumor(targetEvent, reason, text)
        sendMarmotGroupMessage(nostrGroupId, rumor, marmotGroupRelays(nostrGroupId))
        return true
    }

    /**
     * Dismiss [reportIds], reports in [nostrGroupId], as a group admin (a kind-1985 label inside
     * the group). False when this account is not an admin now or there is nothing to dismiss.
     */
    suspend fun dismissMarmotReports(
        nostrGroupId: HexKey,
        reportIds: List<HexKey>,
    ): Boolean {
        val manager = account.marmotManager ?: return false
        if (!manager.isGroupAdmin(nostrGroupId)) return false
        val rumor = manager.buildReportDismissalRumor(reportIds.take(MarmotReportDismissal.MAX_REPORTS), "") ?: return false
        sendMarmotGroupMessage(nostrGroupId, rumor, marmotGroupRelays(nostrGroupId))
        return true
    }

    /**
     * Vote for [optionIds] on [poll] in [nostrGroupId], replacing any earlier vote. The options go
     * out in the poll's own order, so the same choice is always the same tags. False when the
     * poll is closed or the selection does not fit it.
     */
    suspend fun respondToMarmotPoll(
        nostrGroupId: HexKey,
        poll: Event,
        optionIds: Set<String>,
    ): Boolean =
        pollResponseMutex.withLock {
            val vote = buildMarmotPollVote(poll, optionIds.toList()) ?: return@withLock false
            sendMarmotGroupMessage(nostrGroupId, vote, marmotGroupRelays(nostrGroupId))
            true
        }

    /**
     * Held from allocating a response's revision ([MarmotPolls.nextRevision]) until the response is
     * in the poll's tally ([sendMarmotGroupMessage] indexes it before publishing), so two quick taps
     * never stamp the same revision in the same second. One lock for every poll: responses are rare.
     */
    private val pollResponseMutex = Mutex()

    companion object {
        /**
         * How long the KeyPackage refresher sleeps before its next pass: until [due] (epoch seconds;
         * null, nothing to refresh or nothing it can do, waits the longest look), at most a look.
         * After a pass that refreshed nothing, at least [KEY_PACKAGE_RETRY_FIRST_MS]: a due time such
         * a pass left in the past would otherwise send it straight round again.
         */
        internal fun keyPackageRefreshWaitMs(
            due: Long?,
            now: Long,
            refreshedLastPass: Boolean,
        ): Long {
            if (due == null) return KEY_PACKAGE_REFRESH_LOOK_MS
            val floor = if (refreshedLastPass) 0L else KEY_PACKAGE_RETRY_FIRST_MS
            return ((due - now) * 1000).coerceIn(floor, KEY_PACKAGE_REFRESH_LOOK_MS)
        }

        /**
         * [target], when an authorized admin removal in [nostrGroupId] may drop it from the cache:
         * only a chat message of that same group. Null for anything else, a message of another
         * group or a public note included.
         */
        fun groupMessageToRemove(
            groups: MarmotGroupList,
            nostrGroupId: HexKey,
            target: Note?,
        ): Note? = target?.takeIf { it.event?.kind == ChatEvent.KIND && groups.isInGroup(nostrGroupId, it) }

        /** How often the leaf-refresh loop asks whether a delayed refresh is due: 30 minutes. */
        private const val LEAF_REFRESH_CHECK_INTERVAL_MS = 30L * 60 * 1000

        /** How often it asks while a post-quantum key change's leaf refreshes are due: a minute. */
        private const val PQ_KEY_CHANGE_CHECK_INTERVAL_MS = 60L * 1000

        // Retries of an unconfirmed KeyPackage publish: after 30 s, 2 min, 8 min and 32 min.
        private const val KEY_PACKAGE_RETRY_FIRST_MS = 30_000L
        private const val KEY_PACKAGE_RETRIES = 4
        private const val KEY_PACKAGE_RETRY_MAX_MS = 30 * 60_000L

        /** The longest the refresher sleeps between looks, so a clock change or a new KeyPackage is noticed. */
        private const val KEY_PACKAGE_REFRESH_LOOK_MS = 60 * 60_000L

        // How long a first KeyPackage waits for the account's relay lists before taking the defaults.
        private const val KEY_PACKAGE_LIST_WAIT_MS = 20_000L

        fun indexMarmotInnerEvent(
            cache: EventCache,
            innerEvent: Event,
        ): IndexedInnerEvent {
            val isEdit = innerEvent.kind == MarmotAppEvent.KIND_EDIT
            val innerNote = cache.getOrCreateNote(innerEvent.id)
            // A message deleted on an earlier pass stays deleted. Relays replay its kind:445 after
            // a restart, the cache refuses the event, and loading it below anyway brought it back.
            if (innerNote.event == null && cache.deletionIndex.hasBeenDeleted(innerEvent)) {
                return IndexedInnerEvent(innerNote, false)
            }
            // wasVerified=true: MIP-03 inner events are unsigned rumors; MLS authenticated the sender.
            // For an edit, "new" is whether its note was empty — which also decides whether it is
            // persisted, so an edit is kept in the local log and survives a restart.
            val isNew = if (isEdit) innerNote.event == null else cache.justConsume(innerEvent, null, true)
            if (isNew || innerNote.event == null) {
                // loadEvent, not a bare `event =`: the overlay also matches the edit's AUTHOR to the
                // message's, and only loadEvent sets it.
                innerNote.loadEvent(innerEvent, cache.getOrCreateUser(innerEvent.pubKey), emptyList())
            }

            // What a group message replies to is MDK's reading (first `q`, else first `e`), not the
            // every-`e`-and-`q` of a generic kind 9: White Noise and Amethyst then quote the same
            // parent when a message's `e` and `q` differ, the `e` being only a reference.
            if (innerEvent.kind == ChatEvent.KIND && innerNote.event?.id == innerEvent.id) {
                val target = MarmotMessageReferences.replyTarget(innerEvent)?.let { cache.checkGetOrCreateNote(it) }
                cache.relinkReplyTo(innerNote, listOfNotNull(target))
            }

            // The overlay's rules (author-only, latest wins) are applied at render time by
            // `Note.latestMarmotEdit`: the target's author may not be known yet.
            if (isEdit) {
                MarmotMessageEdit.fromAppEvent(MarmotAppEvent.fromEvent(innerEvent))?.let { edit ->
                    cache.getOrCreateNote(edit.targetId).addEdit(innerNote)
                }
            }
            return IndexedInnerEvent(innerNote, isNew)
        }
    }
}

/**
 * [AccountMarmotActions.fetchKeyPackageAndAddMember] found KeyPackages of [memberPubKey], but none
 * in the chat's post-quantum [ciphersuite]: their app does not run it yet, so they cannot join it.
 */
class MarmotInviteeLacksChatSuiteException(
    val memberPubKey: HexKey,
    val ciphersuite: Int,
) : IllegalStateException("${memberPubKey.take(8)} has no KeyPackage of the chat's ciphersuite 0x${ciphersuite.toString(16).padStart(4, '0')}")

/**
 * [AccountMarmotActions.fetchKeyPackageAndAddMember] found KeyPackages of [memberPubKey], but the chat
 * requires the post-quantum account proof `0x8011` and none carries it: their app does not support it
 * yet, so they cannot join it.
 */
class MarmotInviteeLacksPqIdentityException(
    val memberPubKey: HexKey,
) : IllegalStateException("${memberPubKey.take(8)} has no KeyPackage carrying the post-quantum account proof 0x8011 the chat requires")
