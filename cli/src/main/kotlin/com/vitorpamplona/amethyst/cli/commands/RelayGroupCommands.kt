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
import com.vitorpamplona.amethyst.commons.model.newRelayGroupId
import com.vitorpamplona.amethyst.commons.model.relayGroupCreateTemplates
import com.vitorpamplona.amethyst.commons.model.relayGroupDeleteTemplate
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.media.BuzzImeta
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_FORUM
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_GROUP
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_STREAM
import com.vitorpamplona.quartz.buzz.workspace.canonicalBuzzChannelName
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.GroupNAddrInvite
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupJoinRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupLeaveRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag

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
        |  relaygroup list add|remove RELAY GID       put a group on that list or take it off, without
        |                                             joining or leaving it
        |  relaygroup browse RELAY [--timeout S]      every group a relay hosts
        |  relaygroup tree RELAY [--timeout S]        the same groups, nested as subgroups
        |  relaygroup discover [--relay R,R]          groups across relays (default: yours and those of
        |    [--hashtag T,T] [--geohash G,G]          your groups), by topic, place or the people you
        |    [--following] [--timeout S]              follow
        |  relaygroup info RELAY GID [--timeout S]    a group's metadata, roster + roles
        |  relaygroup create RELAY --name NAME        create a group (publishes 9007+9002)
        |    [--about A] [--picture URL] [--banner URL]
        |    [--parent GID] [--private] [--closed]
        |    [--hidden] [--restricted]                hidden: out of the directory for non-members;
        |                                             restricted: only members can write
        |    [--topics T,T] [--geohash G]             what `discover` finds it by
        |    [--forum]                                Buzz: a forum channel, not a stream
        |    [--group]                                Buzz: a group (a list of people, no posts)
        |    [--admin-adds]                           Buzz: only owners and admins add people
        |    [--unlisted]                             Buzz: left out of non-members' channel lists
        |    [--handle H] [--mentionable]             Buzz group: its @handle, and let people mention it
        |  relaygroup join RELAY GID [--code CODE]    request to join (kind 9021)
        |    [--reason R]
        |  relaygroup join naddr1…[?invite=CODE]      same, from a shared group identifier
        |  relaygroup leave RELAY GID                 leave (kind 9022)
        |  relaygroup share RELAY GID                 the naddr1… link others join from
        |  relaygroup await message RELAY GID         wait for a new message, or one with --match in it
        |    [--match TEXT] [--timeout S]             (exit 124 when none comes; default 30 s)
        |  relaygroup await member RELAY GID [USER]   wait until USER (default you) is in the roster
        |  relaygroup await metadata RELAY GID        wait until the group's metadata changes, or is
        |    [--name N]                               named N
        |  relaygroup message RELAY GID TEXT          post a kind-9 chat to the group, as the app
        |    [--reply-to EVENT] [--cw REASON]         does: previous refs, mentions, q, custom
        |    [--expiration TS] [--timeout S]          emoji; --reply-to answers a group message;
        |    [--imeta 'URL k=v …|…']                  --imeta attaches uploaded files (NIP-92)
        |  relaygroup thread RELAY GID TEXT           start a forum thread (kind 11); answer it with
        |    --title T [--cw REASON]                  `amy notes reply EVENT TEXT --relay RELAY`
        |    [--expiration TS] [--geohash G]
        |    [--imeta 'URL k=v …|…']
        |  relaygroup threads RELAY GID               the group's threads, newest first
        |    [--limit N] [--until TS] [--timeout S]
        |  relaygroup messages RELAY GID              the group's recent messages, oldest first
        |    [--limit N] [--until TS] [--timeout S]   (deleted ones left out; default --limit 50)
        |  relaygroup delete-event RELAY GID ID[,ID…] remove messages (kind 9005, moderator/author)
        |  relaygroup delete RELAY GID                delete the group (kind 9008, owner/admin)
        |  relaygroup edit RELAY GID [--name N]       edit metadata (kind 9002, admin);
        |    [--about A] [--picture URL]              carries every field you don't pass
        |    [--banner URL] [--parent GID|--root]     over from the current kind 39000
        |    [--private|--public] [--closed|--open]
        |    [--hidden|--visible]
        |    [--restricted|--unrestricted]
        |    [--topics T,T] [--geohash G]             (an empty value clears them)
        |    [--children GID,GID]                     the order of its subgroups
        |    [--admin-adds true|false]                Buzz: only owners and admins add people
        |    [--unlisted true|false]                  Buzz: hide from (or show in) non-members' lists
        |    [--handle H] [--mentionable true|false]  Buzz group: its @handle, and whether people mention it
        |  relaygroup archive|unarchive RELAY GID     Buzz: hide a channel, or bring it back
        |  relaygroup invite RELAY GID [--code CODE]  the link to invite people with; for a closed
        |                                             group, or with --code, also mints the code
        |                                             (kind 9009) the link carries
        |  relaygroup requests RELAY GID              who asked to join (9021) and still waits;
        |                                             `put-user` lets them in
        |  relaygroup log RELAY GID [--limit N]       what moderators did (kinds 9000-9010)
        |  relaygroup participants RELAY GID          who is in the group's audio room (39004)
        |  relaygroup moved [RELAY GID]               other relays where this group's admins, or the
        |                                             people you follow, list it now (default: all
        |                                             your groups)
        |  relaygroup move RELAY GID NEW_RELAY        point your list at the group's new relay
        |    [--force]                                even when that relay doesn't show the group
        |  relaygroup put-user RELAY GID USER[,USER…] add/promote users (kind 9000)
        |    [--role admin|moderator]
        |    [--buzz-role owner|admin|member|guest|bot|writer]
        |  relaygroup remove-user RELAY GID USER[,…]  kick users (kind 9001)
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
            "relaygroup <list|browse|tree|discover|info|share|create|join|leave|message|messages|thread|threads|await|delete-event|delete|edit|archive|unarchive|invite|requests|log|participants|move|moved|put-user|remove-user|pin|unpin|pins> …",
            help = USAGE,
            routes =
                mapOf(
                    "list" to { rest ->
                        when (rest.firstOrNull()) {
                            "add" -> RelayGroupListCommands.edit(dataDir, rest.copyOfRange(1, rest.size), add = true)
                            "remove" -> RelayGroupListCommands.edit(dataDir, rest.copyOfRange(1, rest.size), add = false)
                            else -> RelayGroupListCommands.list(dataDir, rest)
                        }
                    },
                    "browse" to { rest -> RelayGroupReadCommands.browse(dataDir, rest, tree = false) },
                    "tree" to { rest -> RelayGroupReadCommands.browse(dataDir, rest, tree = true) },
                    "discover" to { rest -> RelayGroupReadCommands.discover(dataDir, rest) },
                    "share" to { rest -> RelayGroupReadCommands.share(dataDir, rest) },
                    "thread" to { rest -> RelayGroupThreadCommands.thread(dataDir, rest) },
                    "threads" to { rest -> RelayGroupThreadCommands.threads(dataDir, rest) },
                    "await" to { rest -> RelayGroupAwaitCommands.dispatch(dataDir, rest) },
                    "archive" to { rest -> RelayGroupModerationCommands.archive(dataDir, rest, archived = true) },
                    "unarchive" to { rest -> RelayGroupModerationCommands.archive(dataDir, rest, archived = false) },
                    "requests" to { rest -> RelayGroupReadCommands.requests(dataDir, rest) },
                    "log" to { rest -> RelayGroupReadCommands.log(dataDir, rest) },
                    "participants" to { rest -> RelayGroupReadCommands.participants(dataDir, rest) },
                    "move" to { rest -> RelayGroupListCommands.move(dataDir, rest) },
                    "moved" to { rest -> RelayGroupListCommands.moved(dataDir, rest) },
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
        val isHidden = args.bool("hidden")
        val isRestricted = args.bool("restricted")
        val topics = args.flag("topics")?.let(RelayGroupSupport::topics).orEmpty()
        val geohashes = args.flag("geohash")?.let(RelayGroupSupport::geohashes).orEmpty()
        if (isForum && isGroup) return Output.error("bad_args", "pass at most one of --forum and --group")
        if ((handleInput != null || mentionable) && !isGroup) return Output.error("bad_args", "--handle and --mentionable are group settings: pass --group")
        val handle =
            handleInput?.let {
                BuzzGroupHandleTag.normalize(it)
                    ?: return Output.error("bad_args", "a handle is 1-${BuzzGroupHandleTag.MAX_LENGTH} characters of a-z, 0-9 and -, not '$it'")
            }
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // Buzz keys channels by UUID, wants the name on the 9007 itself and ignores NIP-29 topics:
            // the app's create builds both events the same way (relayGroupCreateTemplates).
            val isBuzz = RelayGroupSupport.isBuzz(ctx, relay)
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
                    isHidden = isHidden,
                    isRestricted = isRestricted,
                    hashtags = topics,
                    geohashes = geohashes,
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
            val id = GroupId(groupId, relay)
            val listed = RelayGroupSupport.track(ctx, id, add = true, RelayGroupSupport.state(ctx, id, LOOKUP_MS).metadata)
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
                    "hidden" to isHidden,
                    "restricted" to isRestricted,
                    "topics" to if (isBuzz) emptyList() else topics,
                    "geohash" to geohashes.firstOrNull(),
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
        val reason = args.flag("reason").orEmpty()
        args.rejectUnknown()
        args.rejectExtraPositionals(if (reference != null) 1 else 2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val join = GroupJoinRequestEvent.build(groupId, reason = reason, inviteCode = code)
            val signed = ctx.signer.sign(join)
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val id = GroupId(groupId, relay)
            val listed = RelayGroupSupport.track(ctx, id, add = true, RelayGroupSupport.state(ctx, id, LOOKUP_MS).metadata)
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
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(GroupLeaveRequestEvent.build(groupId))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val listed = RelayGroupSupport.track(ctx, GroupId(groupId, relay), add = false)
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
        val usage = "relaygroup message RELAY GROUP_ID <text> [--reply-to EVENT_ID] [--cw REASON] [--expiration TS] [--imeta 'URL k=v …|…'] [--pow BITS [--pow-timeout S]] [--timeout S]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val gid = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val text = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        if (text.isBlank()) return Output.error("bad_args", "message text must not be blank")
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val replyInput = args.flag("reply-to")
        val replyId = replyInput?.let { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        val warning = args.flag("cw")
        val expiration = args.flag("expiration")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--expiration must be a unix time") }
        val files = ChatSupport.attachments(args)
        val timeoutMs = args.timeoutMs(8)
        val pow = NotePostFlags.parsePow(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(3)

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
            // Buzz refuses an imeta with fields it doesn't know, so the app sends it only those.
            val attachments = if (RelayGroupSupport.isBuzz(ctx, relay)) BuzzImeta.sanitize(files) else files
            val template =
                ChatSupport
                    .compose(
                        ctx,
                        notes,
                        channel,
                        ChatSupport.withAttachmentUrls(text, files),
                        reply,
                        warning = warning,
                        expiresAt = expiration,
                        attachments = attachments,
                        timeoutMs = timeoutMs,
                    )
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
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(relayGroupDeleteTemplate(groupId))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val listed = RelayGroupSupport.track(ctx, GroupId(groupId, relay), add = false)
            // As the app's deleteRelayGroup: the deletion is remembered on this device, so the
            // group stays out of the lists built from cached metadata, across runs.
            ctx.graph.relayGroupDeletionStore.markDeletedAndSave(GroupId(groupId, relay))
            Output.emit(
                mapOf("event_id" to signed.id, "kind" to signed.kind, "group_id" to groupId, "relay" to relay.url) +
                    RawEventSupport.ackFields(ack) + mapOf("unlisted" to !listed.listed) + listed.fields().filterKeys { it != "listed" },
            )
            return 0
        }
    }

    /** How many of the group's newest messages a new one may reference as `previous` (the app's open chat holds this window). */
    private const val PREVIOUS_WINDOW = 50

    /** How long to look for the group's name, to list it by, after the relay took a create or a join. */
    private const val LOOKUP_MS = 4_000L
}
