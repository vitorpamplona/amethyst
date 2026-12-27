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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.BuzzActions
import com.vitorpamplona.amethyst.commons.actions.BuzzInviteMinter
import com.vitorpamplona.amethyst.commons.actions.RelayGroupListActions
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzChannelInvites
import com.vitorpamplona.amethyst.commons.model.buzz.ChannelClassification
import com.vitorpamplona.amethyst.commons.model.buzz.MembershipNotice
import com.vitorpamplona.amethyst.commons.model.buzz.buzzClassification
import com.vitorpamplona.amethyst.commons.model.buzz.toMembershipNotice
import com.vitorpamplona.amethyst.commons.service.http.Nip98Auth
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.notifications.MemberRemovedNotificationEvent
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.GroupTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent

/**
 * `amy buzz invite|invites|channels|workspaces|profile-share` — this account's place in a workspace:
 * the link that lets someone in, the channels it was added to and what it answered, the workspaces
 * it remembers, and the profile the other members see.
 */
object BuzzWorkspaceCommands {
    private const val READ_TIMEOUT_MS = 8_000L

    /** `buzz invite RELAY [--ttl SECS] [--max-uses N]`: mints a workspace invite link (owner or admin). */
    suspend fun invite(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz invite RELAY [--ttl SECS] [--max-uses N]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val ttl = args.flag("ttl")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--ttl takes seconds") }
        val maxUses = args.flag("max-uses")?.let { it.toIntOrNull() ?: return Output.error("bad_args", "--max-uses takes a number") }
        args.rejectExtraPositionals(1)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val minted =
                try {
                    BuzzInviteMinter.mint(relay, ttl, { ctx.okhttp }, Nip98Auth.signerOf(ctx.signer), maxUses)
                } catch (e: IllegalStateException) {
                    return Output.error("refused", "the relay refused to mint an invite: ${e.message}")
                }
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "url" to minted.url,
                    "code" to minted.code,
                    "expires_at" to minted.expiresAt,
                    "max_uses" to minted.maxUses,
                    "uses_remaining" to minted.usesRemaining,
                ),
            )
            return 0
        }
    }

    suspend fun invites(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        when (tail.firstOrNull()) {
            "accept" -> accept(dataDir, tail.copyOfRange(1, tail.size))
            "decline" -> decline(dataDir, tail.copyOfRange(1, tail.size))
            else -> pending(dataDir, tail)
        }

    /** The membership verdicts [relay] addressed to me, and what it says about the channels they name. */
    private class Memberships(
        val notices: List<MembershipNotice>,
        val channels: Map<String, GroupMetadataEvent>,
    ) {
        fun classify(channelId: String): ChannelClassification = channels[channelId]?.buzzClassification() ?: ChannelClassification.UNKNOWN
    }

    private suspend fun memberships(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): Memberships {
        val filter = Filter(kinds = listOf(MemberAddedNotificationEvent.KIND, MemberRemovedNotificationEvent.KIND), tags = mapOf("p" to listOf(ctx.identity.pubKeyHex)))
        val read = ctx.drainResult(mapOf(relay to listOf(filter)), READ_TIMEOUT_MS)
        if (!read.anyRelayServed) throw CliFailure("no_relays", "${relay.url} did not answer")
        val notices = read.events.mapNotNull { it.second.toMembershipNotice(relay) }
        val channels = BuzzChannelInvites.currentMemberships(notices).keys.toList()
        val metadata =
            if (channels.isEmpty()) {
                emptyMap()
            } else {
                val relayKey = ctx.relayInfo(relay)?.self
                ctx
                    .drain(mapOf(relay to channels.chunked(100).map { Filter(kinds = listOf(GroupMetadataEvent.KIND), tags = mapOf("d" to it)) }), READ_TIMEOUT_MS, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<GroupMetadataEvent>()
                    // Only the relay itself says what its channels are.
                    .filter { relayKey == null || it.pubKey == relayKey }
                    .groupBy { it.groupId() }
                    .mapValues { (_, versions) -> versions.maxBy { it.createdAt } }
            }
        return Memberships(notices, metadata)
    }

    /** This account's kind-10009 list. Fails rather than reading "could not check" as an empty list. */
    private suspend fun groupList(ctx: Context): SimpleGroupListEvent? = ActionSupport.newestOwn(ctx, Filter(kinds = listOf(SimpleGroupListEvent.KIND), limit = 1)) as? SimpleGroupListEvent

    /** `buzz invites RELAY`: the channels somebody else added me to that I have not answered. */
    private suspend fun pending(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz invites RELAY | buzz invites accept|decline RELAY GID"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        args.rejectExtraPositionals(1)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // Read before the account loads: its own sign-in starts without the attestation it holds.
            val memberships = memberships(ctx, relay)
            val joined = RelayGroupListActions.listed(groupList(ctx), ctx.signer).filter { it.second == relay.url }.mapTo(HashSet()) { it.first }
            val dismissed =
                ctx
                    .account()
                    .settings.dismissedChannelInvites.value
            val invites = BuzzChannelInvites.pendingInvites(ctx.identity.pubKeyHex, memberships.notices, dismissed, joined) { id, _ -> memberships.classify(id) }
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "count" to invites.size,
                    "invites" to
                        invites.map {
                            mapOf(
                                "group_id" to it.channelId,
                                "name" to memberships.channels[it.channelId]?.name(),
                                "added_by" to it.actor,
                                "created_at" to it.createdAt,
                                "event_id" to it.eventId,
                            )
                        },
                ),
            )
            return 0
        }
    }

    /**
     * `buzz invites accept RELAY GID`: puts the channel on my list. The relay already made me a member
     * when I was added, so unlike `relaygroup join` nothing is asked of it.
     */
    private suspend fun accept(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz invites accept RELAY GID"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        args.rejectExtraPositionals(2)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val memberships = memberships(ctx, relay)
            if (groupId !in BuzzChannelInvites.currentMemberships(memberships.notices)) return Output.error("not_found", "${relay.url} says nobody added you to $groupId, or you were removed again")
            val ack = addToList(ctx, listOf(GroupTag(groupId, relay.url, memberships.channels[groupId]?.name())))
            ack?.let { (list, results) -> RawEventSupport.publishGuard(results, list.id)?.let { return it } }
            ctx.account().settings.undismissChannelInvite(groupId)
            Output.emit(
                mapOf("group_id" to groupId, "relay" to relay.url, "accepted" to true, "already_listed" to (ack == null), "event_id" to ack?.first?.id) +
                    ack?.second?.let(RawEventSupport::ackFields).orEmpty(),
            )
            return 0
        }
    }

    /** `buzz invites decline RELAY GID`: stops showing the invite, on this device; I stay a member until `relaygroup leave`. */
    private suspend fun decline(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz invites decline RELAY GID"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        args.rejectExtraPositionals(2)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val settings = ctx.account().settings
            val already = settings.isDismissedChannelInvite(groupId)
            settings.dismissChannelInvite(groupId)
            Output.emit(mapOf("group_id" to groupId, "relay" to relay.url, "declined" to true, "already_declined" to already, "still_member" to true))
            return 0
        }
    }

    /** Publishes my kind-10009 list with [groups] on it, or null when it names them already. */
    private suspend fun addToList(
        ctx: Context,
        groups: List<GroupTag>,
    ): Pair<SimpleGroupListEvent, Map<NormalizedRelayUrl, PublishResult>>? {
        val updated = RelayGroupListActions.add(groupList(ctx), groups, ctx.signer) ?: return null
        return updated to ctx.publish(updated, ctx.outboxRelays())
    }

    /** `buzz channels RELAY [--add-all]`: the channels and DMs I am in there, and whether my list has them. */
    suspend fun channels(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz channels RELAY [--add-all]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val addAll = args.bool("add-all")
        args.rejectExtraPositionals(1)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val memberships = memberships(ctx, relay)
            val mine = BuzzChannelInvites.currentMemberships(memberships.notices).keys
            var listed = RelayGroupListActions.listed(groupList(ctx), ctx.signer)
            var added = emptyList<String>()
            if (addAll) {
                // A DM has its own list; an unknown one may be a DM.
                val missing = mine.filter { memberships.classify(it) == ChannelClassification.NAMED && (it to relay.url) !in listed }
                val ack = if (missing.isEmpty()) null else addToList(ctx, missing.map { GroupTag(it, relay.url, memberships.channels[it]?.name()) })
                if (ack != null) {
                    RawEventSupport.publishGuard(ack.second, ack.first.id)?.let { return it }
                    added = missing
                    listed = RelayGroupListActions.listed(ack.first, ctx.signer)
                }
            }
            val rows =
                mine
                    .map { id ->
                        mapOf(
                            "group_id" to id,
                            "name" to memberships.channels[id]?.name(),
                            "type" to memberships.classify(id).name.lowercase(),
                            "listed" to ((id to relay.url) in listed),
                        )
                    }.sortedBy { (it["name"] as? String ?: "\uFFFF").lowercase() }
            Output.emit(mapOf("relay" to relay.url, "count" to rows.size, "channels" to rows) + if (addAll) mapOf("added" to added) else emptyMap())
            return 0
        }
    }

    /** `buzz workspaces [list] | add RELAY | remove RELAY`: the workspaces the other verbs read by default. */
    suspend fun workspaces(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val usage = "buzz workspaces [list | add RELAY | remove RELAY]"
        val args = Args(tail)
        val verb = args.positionalOrNull(0) ?: "list"
        val relayUrl = args.positionalOrNull(1)
        args.rejectExtraPositionals(if (verb == "list") 1 else 2)
        args.rejectUnknown()
        if (verb == "list") {
            Context.open(dataDir).use { ctx ->
                val joined = BuzzWorkspaceRelays.joined(ctx).map { it.url }.sorted()
                Output.emit(mapOf("count" to joined.size, "workspaces" to joined))
                return 0
            }
        }
        if ((verb != "add" && verb != "remove") || relayUrl == null) return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        Context.open(dataDir).use { ctx ->
            val changed = if (verb == "add") BuzzWorkspaceRelays.remember(ctx, relay) else BuzzWorkspaceRelays.forget(ctx, relay)
            Output.emit(mapOf("relay" to relay.url, "changed" to changed, "workspaces" to BuzzWorkspaceRelays.joined(ctx).map { it.url }.sorted()))
            return 0
        }
    }

    /** `buzz profile-share RELAY`: my kind 0, dated now, on the workspace: its members see no other copy. */
    suspend fun profileShare(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", "buzz profile-share RELAY")
        args.rejectExtraPositionals(1)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val profile = myProfile(ctx) ?: return Output.error("not_found", "this account has no profile (kind 0) to share: `amy profile edit` first")
            return BuzzMessageCommands.publishOne(ctx, relay, BuzzActions.freshProfile(profile, ctx.signer))
        }
    }

    /** The profile shared by [profileShare], also after `buzz join`; false when there is none or the relay refused it. */
    internal suspend fun shareProfile(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): Boolean {
        val profile = myProfile(ctx) ?: return false
        return ctx.publish(BuzzActions.freshProfile(profile, ctx.signer), setOf(relay)).values.any { it.accepted }
    }

    private suspend fun myProfile(ctx: Context): MetadataEvent? {
        val me = ctx.identity.pubKeyHex
        val outbox = ctx.outboxRelays()
        if (outbox.isNotEmpty()) ctx.drain(outbox.associateWith { listOf(Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(me), limit = 1)) }, READ_TIMEOUT_MS)
        return ctx.profileOf(me)
    }
}
