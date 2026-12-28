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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.stores.ConcordStore
import com.vitorpamplona.amethyst.cli.stores.StoredCommunity
import com.vitorpamplona.amethyst.commons.actions.ChannelPlane
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatEditEvent
import com.vitorpamplona.quartz.concord.cord03Channels.concordEpoch
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * One Concord channel opened with every plane this account can read (CORD-03 §2): the current one
 * ([plane], where everything new is written), the earlier ones ([earlier]: held prior roots, older
 * channel keys, the planes its `history` publishes) and a restricted channel's writer addresses. A
 * message named by its rumor id is found on whichever plane carried it, as the app's channel shows
 * one timeline across all of them.
 */
internal class ConcordOpenChannel(
    val community: StoredCommunity,
    val state: ConcordCommunityState,
    val channelId: String,
    val plane: ChannelPlane,
    private val earlier: List<ChannelPlane>,
    val relays: Set<NormalizedRelayUrl>,
    /** Every wrap drained off those planes, whatever it opens to. */
    val wraps: List<Event>,
    val rumors: List<Event>,
) {
    /** The planes a pin's evidence may sit on, newest first. */
    val readPlanes: List<ChannelPlane> get() = listOf(plane) + earlier

    /** CORD-08 §2: the folded timer, which rides inside every new rumor. */
    val timerSecs: Long? get() = state.metadata?.messageExpirationSecs()

    fun rumor(id: String): Event? = rumors.firstOrNull { it.id.equals(id, ignoreCase = true) }

    /** The rumor ids of [author]'s own edits (kind 3302) of [targets]. */
    fun editsOf(
        targets: Set<String>,
        author: String,
    ): List<Event> = rumors.filter { r -> r.kind == ConcordChatEditEvent.KIND && r.pubKey.equals(author, ignoreCase = true) && r.tags.any { it.size > 1 && it[0] == "e" && it[1] in targets } }

    /**
     * The plane a delete or a hide of [target] goes on: the one it was written on (its bound epoch),
     * which is where a member who can still read it looks, or the current one when that plane is not
     * held any more. What the app's `deleteConcordRumors` does.
     */
    fun planeOf(target: Event): ChannelPlane {
        val epoch = target.tags.concordEpoch() ?: return plane
        return readPlanes.firstOrNull { it.epoch == epoch && carries(it, target.id) } ?: readPlanes.firstOrNull { it.epoch == epoch } ?: plane
    }

    private fun carries(
        on: ChannelPlane,
        rumorId: String,
    ): Boolean = wraps.any { it.pubKey == on.key.publicKeyHex && ConcordActions.openChannelRumorAnyExpiry(it, on.key, channelId, on.epoch)?.id == rumorId }

    companion object {
        /**
         * Folds [handle]'s community, refuses what a write can't do (kicked, dissolved, banned, a channel
         * we hold no key for) and opens [channelRef]. Returns the channel, or the exit code. A member's
         * delete of their own message outlives Dissolution (CORD-02 §9), so it passes [allowDissolved];
         * a read-only caller passes [readOnly], which the ban and Dissolution don't stop.
         */
        suspend fun open(
            ctx: Context,
            dataDir: DataDir,
            handle: String,
            channelRef: String,
            allowDissolved: Boolean = false,
            readOnly: Boolean = false,
        ): Pair<ConcordOpenChannel?, Int> {
            val sc = ConcordStore(dataDir.concordFile).find(handle) ?: return null to ConcordCommands.notFound(handle)
            val state = ConcordChannelCommands.foldState(ctx, sc)
            ConcordCommands.kickedGuard(ctx, dataDir, sc, state.authority)?.let { return null to it }
            if (state.dissolved && !allowDissolved && !readOnly) {
                return null to Output.error("dissolved", "community '$handle' has been dissolved and is read-only (CORD-02 §9)")
            }
            if (state.authority.isBanned(ctx.signer.pubKey) && !readOnly) {
                return null to Output.error("banned", "this account is banned from '$handle' (CORD-04 §4); its messages are hidden from everyone")
            }
            val channelId = ConcordChannelCommands.resolveIn(state, sc, channelRef) ?: return null to Output.error("not_found", "no channel '$channelRef'")
            val plane =
                ConcordActions.currentChannelPlane(ConcordCommands.entryFor(sc), state, channelId)
                    ?: return null to Output.error("no_channel_key", "channel '$channelRef' is not folded, or is private and this account holds no key for it (CORD-03 §1)")
            return drain(ctx, sc, state, channelId, plane) to 0
        }

        /** [open] past its checks: every plane of [channelId] drained once and opened. */
        suspend fun drain(
            ctx: Context,
            sc: StoredCommunity,
            state: ConcordCommunityState,
            channelId: String,
            plane: ChannelPlane,
        ): ConcordOpenChannel {
            val entry = ConcordCommands.entryFor(sc)
            val channel = state.channels[channelId]
            val earlier =
                ConcordActions
                    .historicalChannelPlanes(entry, channelId, channel?.definition?.private == true, channel?.history.orEmpty())
                    .filter { it.key.publicKeyHex != plane.key.publicKeyHex }
            // A restricted Channel's posts ride its writer addresses (CORD-03 §1), read under the read key.
            val writers = ConcordActions.writerPlanes(entry, state).filter { it.channelIdHex == channelId }
            val relays = ConcordCommands.relaysFor(ctx, sc)
            val planes = listOf(plane) + earlier
            ctx.registerConcordStreamKeys(relays, planes.map { it.key.secretKey })
            val addresses = (planes + writers).map { it.key.publicKeyHex }.distinct()
            val wraps = ctx.drain(relays.associateWith { listOf(ConcordActions.planeFilterFor(addresses)) }, pendingOnAuthRequired = true).map { it.second }.distinctBy { it.id }
            val byAddress = wraps.groupBy { it.pubKey }
            val rumors =
                planes.flatMap { p -> ConcordActions.channelRumors(byAddress[p.key.publicKeyHex].orEmpty(), p.key, channelId, p.epoch) } +
                    writers.flatMap { p -> byAddress[p.key.publicKeyHex].orEmpty().mapNotNull { ConcordActions.openChannelRumorAnyExpiry(it, p.key, channelId, p.epoch, writerEpoch = p.writerEpoch) } }
            return ConcordOpenChannel(sc, state, channelId, plane, earlier, relays, wraps, rumors.distinctBy { it.id })
        }
    }
}
