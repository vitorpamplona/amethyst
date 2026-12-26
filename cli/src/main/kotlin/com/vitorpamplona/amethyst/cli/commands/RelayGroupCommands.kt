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
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.newRelayGroupId
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.listedHostFor
import com.vitorpamplona.amethyst.commons.model.relayGroupCreateTemplates
import com.vitorpamplona.amethyst.commons.model.relayGroupDeleteTemplate
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.membershipAuthority.MembershipAuthority
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_FORUM
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_GROUP
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_STREAM
import com.vitorpamplona.quartz.buzz.workspace.canonicalBuzzChannelName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.GroupNAddrInvite
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupJoinRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupLeaveRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.GroupTag
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent

/**
 * `amy relaygroup …` — NIP-29 relay-based groups. Every group lives on exactly
 * one host relay and is addressed by (relay, group id); all reads and writes are
 * pinned to that relay. This object owns the lifecycle verbs (create/join/leave/
 * message); reads live in [RelayGroupReadCommands], moderation in
 * [RelayGroupModerationCommands].
 */
object RelayGroupCommands {
    val USAGE: String =
        """
        |Relay groups (NIP-29):
        |  relaygroup list [--timeout S]              joined groups (from kind:10009)
        |  relaygroup browse RELAY [--timeout S]      every group a relay hosts
        |  relaygroup info RELAY GID [--timeout S]    a group's metadata, roster + roles
        |  relaygroup create RELAY --name NAME        create a group (publishes 9007+9002)
        |    [--about A] [--picture URL] [--banner URL]
        |    [--parent GID] [--private] [--closed]
        |    [--forum]                                Buzz: a forum channel, not a stream
        |    [--group]                                Buzz: a group (a list of people, no posts)
        |    [--admin-adds]                           Buzz: only owners and admins add people
        |    [--unlisted]                             Buzz: left out of non-members' channel lists
        |    [--handle H] [--mentionable]             Buzz group: its @handle, and let people mention it
        |  relaygroup join RELAY GID [--code CODE]    request to join (kind 9021)
        |    [--reason R]
        |  relaygroup join naddr1…[?invite=CODE]      same, from a shared group identifier
        |  relaygroup leave RELAY GID                 leave (kind 9022)
        |  relaygroup message RELAY GID TEXT          post a kind-9 chat to the group, as the app
        |    [--reply-to EVENT] [--cw REASON]         does: previous refs, mentions, q, custom
        |    [--expiration TS] [--timeout S]          emoji; --reply-to answers a group message
        |  relaygroup messages RELAY GID              the group's recent messages, oldest first
        |    [--limit N] [--until TS] [--timeout S]   (deleted ones left out; default --limit 50)
        |  relaygroup delete-event RELAY GID ID[,ID…] remove messages (kind 9005, moderator/author)
        |  relaygroup delete RELAY GID                delete the group (kind 9008, owner/admin)
        |  relaygroup edit RELAY GID [--name N]       edit metadata (kind 9002, admin);
        |    [--about A] [--picture URL]              carries every field you don't pass
        |    [--banner URL] [--parent GID|--root]     over from the current kind 39000
        |    [--private|--public] [--closed|--open]
        |    [--admin-adds true|false]                Buzz: only owners and admins add people
        |    [--unlisted true|false]                  Buzz: hide from (or show in) non-members' lists
        |    [--handle H] [--mentionable true|false]  Buzz group: its @handle, and whether people mention it
        |  relaygroup invite RELAY GID --code CODE    mint an invite code (kind 9009)
        |  relaygroup put-user RELAY GID PUBKEY       add/promote a user (kind 9000)
        |    [--role admin|moderator]
        |    [--buzz-role owner|admin|member|guest|bot|writer]
        |  relaygroup remove-user RELAY GID PUBKEY    kick a user (kind 9001)
        |  relaygroup pin RELAY GID REF               pin an event (kind 9010; on Buzz a
        |                                             NIP-PM 40010); REF is a note1/nevent1/hex
        |                                             id or naddr1/kind:pk:d (not on Buzz)
        |  relaygroup unpin RELAY GID REF             unpin it, keeping every other pin
        |                                             (on Buzz a NIP-PM 40011)
        |  relaygroup pins RELAY GID [--timeout S]    the pinned messages (39005; Buzz 30623)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "relaygroup",
            tail,
            "relaygroup <list|browse|info|create|join|leave|message|messages|delete-event|delete|edit|invite|put-user|remove-user|pin|unpin|pins> …",
            help = USAGE,
            routes =
                mapOf(
                    "list" to { rest -> RelayGroupReadCommands.list(dataDir, rest) },
                    "browse" to { rest -> RelayGroupReadCommands.browse(dataDir, rest) },
                    "info" to { rest -> RelayGroupReadCommands.info(dataDir, rest) },
                    "create" to { rest -> create(dataDir, rest) },
                    "join" to { rest -> join(dataDir, rest) },
                    "leave" to { rest -> leave(dataDir, rest) },
                    "message" to { rest -> message(dataDir, rest) },
                    "messages" to { rest -> RelayGroupReadCommands.messages(dataDir, rest) },
                    "delete-event" to { rest -> RelayGroupModerationCommands.deleteEvents(dataDir, rest) },
                    "delete" to { rest -> deleteGroup(dataDir, rest) },
                    "edit" to { rest -> RelayGroupModerationCommands.edit(dataDir, rest) },
                    "invite" to { rest -> RelayGroupModerationCommands.invite(dataDir, rest) },
                    "put-user" to { rest -> RelayGroupModerationCommands.putUser(dataDir, rest) },
                    "remove-user" to { rest -> RelayGroupModerationCommands.removeUser(dataDir, rest) },
                    "pin" to { rest -> RelayGroupModerationCommands.pin(dataDir, rest, pin = true) },
                    "unpin" to { rest -> RelayGroupModerationCommands.pin(dataDir, rest, pin = false) },
                    "pins" to { rest -> RelayGroupModerationCommands.pins(dataDir, rest) },
                ),
        )

    /**
     * `relaygroup create RELAY --name NAME [--about A] [--picture URL] [--banner URL] [--parent GID]
     * [--private] [--closed]` → publishes 9007 + 9002.
     */
    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", "relaygroup create RELAY --name NAME [--about A] [--private] [--closed]")
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val name = args.flag("name") ?: return Output.error("bad_args", "relaygroup create requires --name")
        val about = args.flag("about")
        val picture = args.flag("picture")
        val banner = args.flag("banner")
        val parent = args.flag("parent")
        val isPrivate = args.bool("private")
        val isClosed = args.bool("closed")
        val isForum = args.bool("forum")
        val isGroup = args.bool("group")
        val adminAdds = args.bool("admin-adds")
        val unlisted = args.bool("unlisted")
        val handleInput = args.flag("handle")
        val mentionable = args.bool("mentionable")
        if (isForum && isGroup) return Output.error("bad_args", "pass at most one of --forum and --group")
        if ((handleInput != null || mentionable) && !isGroup) return Output.error("bad_args", "--handle and --mentionable are group settings: pass --group")
        val handle =
            handleInput?.let {
                BuzzGroupHandleTag.normalize(it)
                    ?: return Output.error("bad_args", "a handle is 1-${BuzzGroupHandleTag.MAX_LENGTH} characters of a-z, 0-9 and -, not '$it'")
            }
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // Buzz keys channels by UUID, wants the name on the 9007 itself and ignores NIP-29 topics:
            // the app's create builds both events the same way (relayGroupCreateTemplates).
            val isBuzz = BuzzRelayDialect.isBuzz(relay) || BuzzRelayDialect.looksLikeBuzzRelay(relay, ctx.relayInfo(relay))
            val groupId = newRelayGroupId(isBuzz)
            val groupName = if (isBuzz) canonicalBuzzChannelName(name) else name.trim()
            if (groupName.isEmpty()) return Output.error("bad_args", "relaygroup create requires a non-blank --name")
            val templates =
                relayGroupCreateTemplates(
                    isBuzz = isBuzz,
                    groupId = groupId,
                    name = groupName,
                    about = about,
                    picture = picture,
                    banner = banner,
                    isPrivate = isPrivate,
                    isClosed = isClosed,
                    parent = parent,
                    channelType =
                        if (!isBuzz) {
                            null
                        } else if (isForum) {
                            BUZZ_CHANNEL_TYPE_FORUM
                        } else if (isGroup) {
                            BUZZ_CHANNEL_TYPE_GROUP
                        } else {
                            BUZZ_CHANNEL_TYPE_STREAM
                        },
                    // A group has admin-only adds unless an edit turns them off (buzz #10464).
                    buzzAdminAdds = if (adminAdds) true else null,
                    buzzUnlisted = unlisted,
                    buzzGroupHandle = handle,
                    buzzMentionable = if (mentionable) true else null,
                )
            val target = setOf(relay)

            // A refused 9007 made nothing: say why and stop, before naming or listing a group that isn't there.
            val signedCreate = ctx.signer.sign(templates.create)
            val createAck = ctx.publish(signedCreate, target)
            RawEventSupport.publishGuard(createAck, signedCreate.id, extra = mapOf("group_id" to groupId, "step" to "create"))?.let { return it }

            val signedEdit = ctx.signer.sign(templates.edit)
            val editAck = ctx.publish(signedEdit, target)
            // Track it in our own kind:10009 so `relaygroup list` shows it, matching
            // the Android create flow (Account.createRelayGroup → follow).
            val listed = updateGroupList(ctx, relay, groupId, add = true)
            RawEventSupport
                .publishGuard(editAck, signedEdit.id, extra = mapOf("group_id" to groupId, "step" to "edit", "created" to true, "listed" to listed.listed))
                ?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to groupId,
                    "relay" to relay.url,
                    "name" to groupName,
                    "parent" to parent,
                    "private" to isPrivate,
                    "closed" to isClosed,
                    "buzz" to isBuzz,
                    "channel_type" to
                        templates.create.tags
                            .firstOrNull { it.size > 1 && it[0] == "channel_type" }
                            ?.get(1),
                    "admin_adds" to (isGroup || adminAdds),
                    "unlisted" to (isBuzz && unlisted),
                    "handle" to handle,
                    "mentionable" to (isGroup && mentionable),
                    "published" to (createAck.values.any { it.accepted } && editAck.values.any { it.accepted }),
                ) + listed.fields(),
            )
            return 0
        }
    }

    /**
     * `relaygroup join RELAY GROUP_ID [--code CODE] [--reason R]` or
     * `relaygroup join naddr1…[?invite=CODE] [--reason R]` — publishes the 9021 join request to the
     * host relay AND adds the group to the caller's kind-10009 list, so `relaygroup list` reflects it.
     * The naddr form is NIP-29's shareable group identifier; its `?invite=` suffix becomes the `code`
     * tag (an explicit `--code` wins).
     */
    private suspend fun join(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup join RELAY GROUP_ID [--code CODE] | relaygroup join naddr1…[?invite=CODE]"
        val first = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val reference = GroupNAddrInvite.parseReference(first)
        val relay: NormalizedRelayUrl
        val groupId: String
        if (reference != null) {
            relay = reference.groupId.relayUrl
            groupId = reference.groupId.id
        } else {
            if (first.trim().removePrefix("nostr:").startsWith("naddr")) {
                return Output.error("bad_args", "not a NIP-29 group naddr (kind 39000 with a relay hint): $first")
            }
            groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
            relay = normalizeGroupRelay(first) ?: return Output.error("bad_args", "invalid relay url: $first")
        }
        val code = args.flag("code") ?: reference?.inviteCode

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val join = GroupJoinRequestEvent.build(groupId, reason = args.flag("reason") ?: "", inviteCode = code)
            args.rejectUnknown()
            val signed = ctx.signer.sign(join)
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val listed = updateGroupList(ctx, relay, groupId, add = true)
            Output.emit(
                mapOf(
                    "group_id" to groupId,
                    "relay" to relay.url,
                    "code" to code,
                    "published" to ack.values.any { it.accepted },
                    "pow" to signed.pow(),
                    "pending" to ack.isPendingRequest(),
                ) + listed.fields(),
            )
            return 0
        }
    }

    /**
     * `relaygroup leave RELAY GROUP_ID` — publishes the 9022 leave request to the
     * host relay AND removes the group from the caller's kind-10009 list.
     */
    private suspend fun leave(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup leave RELAY GROUP_ID"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(GroupLeaveRequestEvent.build(groupId))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val listed = updateGroupList(ctx, relay, groupId, add = false)
            Output.emit(
                mapOf("group_id" to groupId, "relay" to relay.url, "published" to ack.values.any { it.accepted }, "pending" to ack.isPendingRequest()) + listed.fields(),
            )
            return 0
        }
    }

    /**
     * `relaygroup message RELAY GROUP_ID <text> [--reply-to EVENT] [--cw REASON] [--expiration TS]`:
     * the app's group-chat message ([ChatSupport.compose] → `channelMessageTemplate`): a kind 9 with
     * the `h` tag, `previous` references to the group's recent messages (loaded from the host the way
     * the open chat holds them), `p` for everyone cited, `q` for cited notes, the account's custom
     * emoji, and with `--reply-to` the app's reply shape. On a Buzz relay it is Buzz's own kind 9.
     */
    private suspend fun message(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup message RELAY GROUP_ID <text> [--reply-to EVENT_ID] [--cw REASON] [--expiration TS] [--pow BITS [--pow-timeout S]] [--timeout S]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val gid = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val text = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        if (text.isBlank()) return Output.error("bad_args", "message text must not be blank")
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val replyInput = args.flag("reply-to")
        val replyId = replyInput?.let { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        val warning = args.flag("cw")
        val expiration = args.flag("expiration")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--expiration must be a unix time") }
        val timeoutMs = args.timeoutMs(8)
        val pow = NotePostFlags.parsePow(args)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val groupId = GroupId(gid, relay)
            val channel = notes.cache.getOrCreateRelayGroupChannel(groupId)
            ChatSupport.load(ctx, notes, RelayGroupReadCommands.timelineFilters(groupId, PREVIOUS_WINDOW), timeoutMs)
            val reply =
                replyId?.let { id ->
                    ChatSupport.findInChannel(ctx, notes, id, channel.relays(), timeoutMs)
                        ?: return Output.error("not_found", "no message $id in group $gid on ${relay.url}")
                }
            val template =
                ChatSupport.compose(ctx, notes, channel, text, reply, warning = warning, expiresAt = expiration, timeoutMs = timeoutMs)
                    ?: return Output.error("bad_args", "not a chat: $gid")
            val signed = ChatSupport.signMined(ctx, template, pow) ?: return 124
            notes.addMine(signed)
            val ack = ctx.publish(signed, channel.relays())
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "group_id" to gid,
                    "relay" to relay.url,
                    "reply_to" to reply?.idHex,
                    "published" to ack.values.any { it.accepted },
                    "tags" to signed.tags.map { it.toList() },
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /**
     * `relaygroup delete RELAY GROUP_ID`: the app's delete-group (kind 9008, owner/admin; the
     * relay drops the group and its messages for everyone), then the group leaves our kind-10009
     * list and is recorded in `RelayGroupDeletions`, as the app does.
     */
    private suspend fun deleteGroup(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "relaygroup delete RELAY GROUP_ID"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(relayGroupDeleteTemplate(groupId))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val listed = updateGroupList(ctx, relay, groupId, add = false)
            // As the app's deleteRelayGroup: the deletion is remembered on this device, so the
            // group stays out of the lists built from cached metadata, across runs.
            ctx.graph.relayGroupDeletionStore.markDeletedAndSave(GroupId(groupId, relay))
            Output.emit(
                mapOf("event_id" to signed.id, "kind" to signed.kind, "group_id" to groupId, "relay" to relay.url) +
                    RawEventSupport.ackFields(ack) + mapOf("unlisted" to listed.listed) + listed.fields().filterKeys { it != "listed" },
            )
            return 0
        }
    }

    /** How many of the group's newest messages a new one may reference as `previous` (the app's open chat holds this window). */
    private const val PREVIOUS_WINDOW = 50
}

/**
 * NIP-MA: whether a relay stored this membership request (9000, 9001, 9021, 9022) for the channel's
 * membership authority to decide instead of applying it: its `OK true` starts with `pending:`.
 */
internal fun Map<NormalizedRelayUrl, PublishResult>.isPendingRequest(): Boolean = values.any { it.accepted && MembershipAuthority.isPendingReply(it.message) }

/** Normalize a user-supplied relay URL for a group, or null if unparseable. */
internal fun normalizeGroupRelay(url: String): NormalizedRelayUrl? = RelayUrlNormalizer.normalizeOrNull(url.trim())

/**
 * Whether the caller's kind-10009 group list now names the group, and why not when it doesn't.
 * Only bookkeeping: the relay decides membership, so a group that is not listed still works. A Buzz
 * relay refuses 10009 from members, so when it is the only outbox relay the list cannot be stored.
 */
internal class ListUpdate(
    val listed: Boolean,
    val detail: String? = null,
) {
    fun fields(): Map<String, Any?> = if (detail == null) mapOf("listed" to listed) else mapOf("listed" to listed, "list_note" to detail)
}

/**
 * Add or remove a group from the caller's kind-10009 "simple groups" list (private
 * item) and publish the new version to their outbox relays. Mirrors the Android
 * follow/unfollow. Listed when the updated list was published to ≥1 relay.
 */
private suspend fun updateGroupList(
    ctx: Context,
    relay: NormalizedRelayUrl,
    groupId: String,
    add: Boolean,
): ListUpdate {
    val outbox = ctx.outboxRelays()
    if (outbox.isEmpty()) return ListUpdate(false, "no outbox relays: the kind-10009 group list was not updated (`amy relay add` one)")

    // Load the current list from BOTH the local store (amy's source of truth —
    // every list we've published/synced is here) and a fresh relay drain, then
    // take the newest. Relying on the drain alone is unsafe: a slow or empty
    // fetch would look like "no list", and the `create` branch below would then
    // replace the user's entire kind:10009 with just this one group.
    val filter = Filter(kinds = listOf(SimpleGroupListEvent.KIND), authors = listOf(ctx.identity.pubKeyHex), limit = 1)
    val stored = ctx.latestReplaceable(ctx.identity.pubKeyHex, SimpleGroupListEvent.KIND) as? SimpleGroupListEvent
    val drained =
        ctx
            .drain(outbox.associateWith { listOf(filter) }, 5_000)
            .map { it.second }
            .filterIsInstance<SimpleGroupListEvent>()
            .maxByOrNull { it.createdAt }
    val current = listOfNotNull(stored, drained).maxByOrNull { it.createdAt }

    // The host other devices reach, as the app's follow writes it: a group joined through a
    // device-local address (loopback, a private IP) keeps the reachable host the list already names.
    val listed = current?.let { it.publicGroups() + it.privateGroups(ctx.signer).orEmpty() }.orEmpty().toSet()
    val host = if (add) listedHostFor(GroupId(groupId, relay), listed, emptyList()) else relay
    val tag = GroupTag(groupId, host.url, null)
    // Public tags, matching the app and the reference NIP-29 clients (membership is
    // already public via the relay's kind-39002 list); reads still merge legacy
    // private items.
    val updated =
        when {
            add && current == null -> SimpleGroupListEvent.create(publicGroups = listOf(tag), signer = ctx.signer)

            add -> SimpleGroupListEvent.add(current!!, tag, isPrivate = false, signer = ctx.signer)

            // nothing to remove from
            current == null -> return ListUpdate(false)

            else -> SimpleGroupListEvent.remove(current, tag, signer = ctx.signer)
        }

    val ack = ctx.publish(updated, outbox)
    if (ack.values.any { it.accepted }) return ListUpdate(true)
    val reasons = ack.entries.joinToString("; ") { (url, result) -> "${url.url}: ${result.message}" }
    return ListUpdate(false, "no outbox relay accepted the kind-10009 group list ($reasons); the group still works, it just isn't remembered in your list")
}

/**
 * The NIP-29 status flag set for the given visibility. NIP-29 flags are
 * presence-only: a group is public/open by the ABSENCE of the private/closed
 * tags, so we emit only the restrictive flags that are actually on — never a
 * `["public"]`/`["open"]` tag (which are non-canonical and can confuse relays).
 */
internal fun groupStatus(
    isPrivate: Boolean,
    isClosed: Boolean,
): Set<GroupMetadataEvent.GroupStatus> =
    buildSet {
        if (isPrivate) add(GroupMetadataEvent.GroupStatus.PRIVATE)
        if (isClosed) add(GroupMetadataEvent.GroupStatus.CLOSED)
    }

/**
 * Shared skeleton for the group-scoped write verbs: parse RELAY + GROUP_ID from
 * positionals 0/1, build a template pinned to that group, sign, publish to the
 * host relay, and emit the ack. The [build] lambda returns the event template.
 * [allowedFlags] names flags a caller consumed on a *separate* [Args] instance
 * (e.g. invite's `--code`), so [Args.rejectUnknown] doesn't flag them here.
 */
internal suspend fun publishScoped(
    dataDir: DataDir,
    rest: Array<String>,
    usage: String,
    allowedFlags: Array<String> = emptyArray(),
    build: (relay: NormalizedRelayUrl, groupId: String, args: Args) -> EventTemplate<out Event>,
): Int {
    val args = Args(rest)
    val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
    val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
    val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")

    Context.open(dataDir).use { ctx ->
        ctx.prepare()
        val template = build(relay, groupId, args)
        args.rejectUnknown(*allowedFlags)
        val signed = ctx.signer.sign(template)
        val ack = ctx.publish(signed, setOf(relay))
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        Output.emit(
            mapOf(
                "event_id" to signed.id,
                "kind" to signed.kind,
                "group_id" to groupId,
                "relay" to relay.url,
                "published" to ack.values.any { it.accepted },
            ),
        )
        return 0
    }
}
