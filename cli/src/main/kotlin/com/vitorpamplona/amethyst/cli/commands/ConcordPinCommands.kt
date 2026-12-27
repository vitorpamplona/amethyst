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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.stores.ConcordStore
import com.vitorpamplona.amethyst.cli.stores.StoredCommunity
import com.vitorpamplona.amethyst.commons.actions.ChannelPlane
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.ConcordChannelPins
import com.vitorpamplona.amethyst.commons.actions.ConcordPinContext
import com.vitorpamplona.amethyst.commons.actions.ConcordPinEvidence
import com.vitorpamplona.amethyst.commons.actions.ConcordPinOutcome
import com.vitorpamplona.amethyst.commons.actions.ConcordPinWrite
import com.vitorpamplona.amethyst.commons.actions.ConcordPinning
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordDisappearing
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip40Expiration.isExpirationBefore
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy concord pins|pin|unpin` — a Channel's Pin List (CORD-04 §7). Thin assembly: the drain is
 * here, the reading, verification, gating, caps and edition building are [ConcordPinning]'s.
 */
object ConcordPinCommands {
    private val HEX64 = Regex("^[0-9a-f]{64}$")

    /** One channel's drained view: its planes, the wraps on them, and the evidence they carry. */
    private class ChannelView(
        val planes: List<ChannelPlane>,
        val wraps: List<Event>,
        val evidence: ConcordPinEvidence,
    )

    /** Drains every plane of [channelIdHex] this account holds (current + held prior epochs). */
    private suspend fun drainChannel(
        ctx: Context,
        sc: StoredCommunity,
        state: ConcordCommunityState,
        channelIdHex: String,
    ): ChannelView {
        val entry = ConcordCommands.entryFor(sc)
        val isPrivate = state.channels[channelIdHex]?.definition?.private == true
        val planes = listOfNotNull(ConcordActions.currentChannelPlane(entry, channelIdHex, isPrivate)) + ConcordActions.historicalChannelPlanes(entry, channelIdHex, isPrivate, state.channels[channelIdHex]?.history.orEmpty())
        if (planes.isEmpty()) return ChannelView(planes, emptyList(), ConcordPinEvidence(emptyList()))
        val relays = ConcordCommands.relaysFor(ctx, sc)
        ctx.registerConcordStreamKeys(relays, planes.map { it.key.secretKey })
        val filter = ConcordActions.planeFilterFor(planes.map { it.key.publicKeyHex })
        val wraps = ctx.drain(relays.associateWith { listOf(filter) }, pendingOnAuthRequired = true).map { it.second }
        val byAddress = planes.associateBy { it.key.publicKeyHex }
        val rumors = wraps.mapNotNull { wrap -> byAddress[wrap.pubKey]?.let { ConcordActions.openChannelRumor(wrap, it.key, channelIdHex, it.epoch) } }
        return ChannelView(planes, wraps, ConcordPinEvidence(rumors))
    }

    private fun read(
        sc: StoredCommunity,
        editions: List<ControlEdition>,
        channelIdHex: String,
        view: ChannelView,
    ): ConcordChannelPins {
        val head = ConcordPinning.headFor(editions, sc.communityId, sc.owner, channelIdHex)
        return ConcordPinning.read(
            head,
            channelIdHex,
            unsealKey = { epoch ->
                view.planes
                    .firstOrNull { it.epoch == epoch }
                    ?.key
                    ?.conversationKey
            },
            // CORD-08 §3: an expired message never shows, pinned or not (the proof stays valid, the rumor says it is gone).
            isKilled = { view.evidence.isKilled(it) || it.tags.isExpirationBefore(TimeUtils.now()) },
            newestEdit = view.evidence::newestEdit,
        )
    }

    private fun render(pins: ConcordChannelPins): Map<String, Any?> =
        mapOf(
            "channel" to pins.channelIdHex,
            "version" to pins.head?.version,
            "count" to pins.count,
            // Unreadable is not empty: the list is sealed under an epoch key this account never held.
            "sealed_unavailable" to pins.sealedUnavailable,
            "sealed" to pins.sealedForm,
            "violating" to pins.violating,
            "invalid_entries" to pins.invalidEntries,
            "deleted" to pins.killed.map { it.rumorId },
            "pins" to
                pins.pins.map {
                    mapOf(
                        "rumor_id" to it.rumorId,
                        "author" to it.author,
                        "kind" to it.pin.kind,
                        "content" to it.content,
                        "created_at" to it.pin.createdAt,
                        "edited" to it.edited,
                        // A newer Edit this account holds but the entry cannot prove yet.
                        "stale_edit" to (it.newerEdit != null),
                        "epoch" to it.pin.epoch,
                        "wrap" to it.pin.wrapHint,
                    )
                },
        )

    /** Everything [ConcordPinning] weighs before it writes one edition of [channelIdHex]'s Pin List. */
    private fun contextFor(
        ctx: Context,
        loaded: ConcordModCommands.LoadedControl,
        state: ConcordCommunityState,
        channelIdHex: String,
        isPrivate: Boolean,
        view: ChannelView,
    ): ConcordPinContext {
        val sc = loaded.community
        val me = ctx.signer.pubKey
        return ConcordPinContext(
            actor = ctx.signer,
            controlPlane = loaded.keys,
            communityId = sc.communityId.hexToByteArray(),
            owner = sc.owner,
            current = loaded.editions,
            channelIdHex = channelIdHex,
            channelIsPrivate = isPrivate,
            currentPlane = ConcordActions.currentChannelPlane(ConcordCommands.entryFor(sc), state, channelIdHex),
            pins = read(sc, loaded.editions, channelIdHex, view),
            authorized = sc.owner.equals(me, ignoreCase = true) || state.authority.hasPermission(me, ConcordPermissions.PIN_MESSAGES),
        )
    }

    /**
     * After a delete of our own [rumorIds] in [channel]: publishes the Pin List without them when it
     * carries one and this account may write pins, as the app does (CORD-04 §7: a member who joins
     * later learns of the erasure only through an omitting edition). Best effort: true when it landed.
     */
    internal suspend fun omitDeleted(
        ctx: Context,
        dataDir: DataDir,
        channel: ConcordOpenChannel,
        rumorIds: Set<String>,
    ): Boolean {
        val loaded = ConcordModCommands.load(ctx, channel.community, dataDir)
        val definition = channel.state.channels[channel.channelId]?.definition ?: return false
        if (ConcordPinning.headFor(loaded.editions, channel.community.communityId, channel.community.owner, channel.channelId) == null) return false
        val view = ChannelView(channel.readPlanes, channel.wraps, ConcordPinEvidence(channel.rumors))
        val pinCtx = contextFor(ctx, loaded, channel.state, channel.channelId, definition.private, view)
        if (pinCtx.pins.rumorIds.none { it in rumorIds }) return false
        val wrap = ConcordPinning.omit(pinCtx, rumorIds, TimeUtils.now()).wrap
        val landed = wrap != null && ctx.publish(wrap, channel.relays).values.any { it.accepted }
        if (!landed) System.err.println("[concord] a deleted message is still in the channel's Pin List: whoever may pin has to `amy concord unpin` it")
        return landed
    }

    /** `concord pins COMMUNITY CHANNEL [--settle]` — the verified Pin List, or the edition that settles what it owes. */
    suspend fun pins(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("settle"))
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val settle = args.bool("settle")
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val loaded = ConcordModCommands.load(ctx, sc, dataDir)
            val state = loaded.state()
            val channelId = ConcordChannelCommands.resolve(ctx, sc, channelRef) ?: return Output.error("not_found", "no channel '$channelRef'")
            if (channelId !in state.channels) return Output.error("not_found", "channel '$channelRef' is not folded")
            val view = drainChannel(ctx, sc, state, channelId)
            if (settle) return settle(ctx, loaded, state, channelId, view)
            Output.emit(render(read(sc, loaded.editions, channelId, view)))
            return 0
        }
    }

    /**
     * `pins --settle`: one edition that drops the entries their authors erased and attaches the newest
     * provable edit to the ones behind it (CORD-04 §7), for readers who hold no key to see either.
     */
    private suspend fun settle(
        ctx: Context,
        loaded: ConcordModCommands.LoadedControl,
        state: ConcordCommunityState,
        channelId: String,
        view: ChannelView,
    ): Int {
        ConcordModCommands.writeGuard(loaded.keys)?.let { return it }
        val pinCtx = contextFor(ctx, loaded, state, channelId, state.channels[channelId]?.definition?.private == true, view)
        val result = ConcordPinning.settle(pinCtx, { pinned -> pinned.newerEdit?.let { ConcordPinning.sourceFrom(view.wraps, view.planes, it.rumorId) } }, TimeUtils.now())
        val wrap = result.wrap
        if (wrap == null) {
            if (result.outcome != ConcordPinOutcome.NOTHING_TO_DO) return Output.error(result.outcome.name.lowercase(), refusalDetail(result.outcome))
            Output.emit(mapOf("channel" to channelId, "settled" to false, "entries" to pinCtx.pins.count))
            return 0
        }
        val ack = ctx.publish(wrap, ConcordCommands.relaysFor(ctx, loaded.community))
        RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
        Output.emit(mapOf("channel" to channelId, "settled" to true, "entries" to result.entries.size, "event_id" to wrap.id) + RawEventSupport.ackFields(ack))
        return 0
    }

    /** `concord pin COMMUNITY CHANNEL RUMOR_ID` */
    suspend fun pin(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = write(dataDir, rest, pin = true)

    /** `concord unpin COMMUNITY CHANNEL RUMOR_ID` */
    suspend fun unpin(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = write(dataDir, rest, pin = false)

    private suspend fun write(
        dataDir: DataDir,
        rest: Array<String>,
        pin: Boolean,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val channelRef = args.positional(1, "channel")
        val rumorId = args.positional(2, "rumor_id").lowercase()
        val force = pin && args.bool("force")
        args.rejectUnknown()
        if (!HEX64.matches(rumorId)) return Output.error("bad_args", "RUMOR_ID must be a 64-char hex rumor id")
        val stored = ConcordStore(dataDir.concordFile).find(handle) ?: return ConcordCommands.notFound(handle)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // CORD-02 §9: after Dissolution no edition can land.
            if (ConcordCommands.isDissolved(ctx, stored)) return Output.error("dissolved", "community '$handle' has been dissolved and is read-only (CORD-02 §9)")
            val loaded = ConcordModCommands.load(ctx, stored, dataDir)
            val sc = loaded.community
            ConcordModCommands.writeGuard(loaded.keys)?.let { return it }
            val state = loaded.state()
            val channelId = ConcordChannelCommands.resolve(ctx, sc, channelRef) ?: return Output.error("not_found", "no channel '$channelRef'")
            val definition = state.channels[channelId]?.definition ?: return Output.error("not_found", "channel '$channelRef' is not folded")
            val view = drainChannel(ctx, sc, state, channelId)
            val pinCtx = contextFor(ctx, loaded, state, channelId, definition.private, view)
            val result =
                if (pin) {
                    val refused = ConcordPinning.refusal(pinCtx)
                    val source = if (refused == null) ConcordPinning.sourceFrom(view.wraps, view.planes, rumorId) else null
                    val expiresAt = source?.let { ConcordDisappearing.expirationOf(it.opened.rumor) }
                    when {
                        refused != null -> {
                            ConcordPinWrite(refused)
                        }

                        source == null -> {
                            ConcordPinWrite(ConcordPinOutcome.MESSAGE_UNAVAILABLE)
                        }

                        // A pin carries the message's words in its proof: pinning a disappearing message
                        // makes it outlive its timer (CORD-08), so that takes an explicit --force.
                        expiresAt != null && !force -> {
                            return Output.error("expiring_message", "that message disappears at $expiresAt (CORD-08) and a pin would keep its words past the timer; pass --force to pin it anyway")
                        }

                        else -> {
                            ConcordPinning.pin(pinCtx, source, TimeUtils.now())
                        }
                    }
                } else {
                    ConcordPinning.unpin(pinCtx, rumorId, TimeUtils.now())
                }
            val wrap = result.wrap ?: return Output.error(result.outcome.name.lowercase(), refusalDetail(result.outcome))
            val ack = ctx.publish(wrap, ConcordCommands.relaysFor(ctx, sc))
            RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
            Output.emit(mapOf("channel" to channelId, "rumor_id" to rumorId, "pinned" to pin, "entries" to result.entries.size, "event_id" to wrap.id) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    private fun refusalDetail(outcome: ConcordPinOutcome): String =
        when (outcome) {
            ConcordPinOutcome.ALREADY_PINNED -> "that message is already pinned"
            ConcordPinOutcome.NOT_PINNED -> "that message is not pinned"
            ConcordPinOutcome.NOT_AUTHORIZED -> "pinning takes PIN_MESSAGES (or ownership) (CORD-04 §3)"
            ConcordPinOutcome.NO_WRITE_KEY -> "no control_root held for this epoch (CORD-02 §2)"
            ConcordPinOutcome.NO_CHANNEL_KEY -> "private channel and this account holds no key for it, so the list cannot be sealed"
            ConcordPinOutcome.LIST_UNAVAILABLE -> "the Pin List is sealed under a key this account never held; writing would drop pins it cannot see (CORD-04 §7)"
            ConcordPinOutcome.MESSAGE_UNAVAILABLE -> "no held wrap carries that rumor, so its seal cannot be proven"
            ConcordPinOutcome.UNVERIFIABLE -> "the message would not verify as a pin (only kind 9 / 1111 messages can be pinned)"
            ConcordPinOutcome.TOO_MANY_PINS -> "the list already has 25 pins; unpin one first"
            ConcordPinOutcome.TOO_LARGE -> "the list would exceed 32,768 bytes; unpin one first"
            else -> outcome.name.lowercase()
        }
}
