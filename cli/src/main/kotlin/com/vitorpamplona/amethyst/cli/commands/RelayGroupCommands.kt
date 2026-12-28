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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.newRelayGroupId
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupAddress
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupLeaveAnswer
import com.vitorpamplona.amethyst.commons.model.relayGroupCreateTemplates
import com.vitorpamplona.amethyst.commons.model.relayGroupDeleteTemplate
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.buzz.media.BuzzImeta
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_FORUM
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_GROUP
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_CHANNEL_TYPE_STREAM
import com.vitorpamplona.quartz.buzz.workspace.canonicalBuzzChannelName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupJoinRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupLeaveRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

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
        |
        |  ADDR is a group's address, in any of these forms:
        |    RELAY GID                 wss://groups.example.com abc123 (or a bare host)
        |    naddr1…                   the kind-39000 code clients share, with its relay
        |    RELAY'GID                 as Wisp and 0xchat share it
        |    HOST/PATH                 a web address (draft NIP-AD), looked up at HOST;
        |                              write a relay that has a path with its wss://
        |
        |  relaygroup list [--timeout S]              joined groups (from kind:10009)
        |  relaygroup list add|remove ADDR            put a group on that list or take it off, without
        |                                             joining or leaving it
        |  relaygroup browse RELAY [--timeout S]      every group a relay hosts
        |  relaygroup tree RELAY [--timeout S]        the same groups, nested as subgroups
        |  relaygroup discover [--relay R,R]          groups across relays (default: yours and those of
        |    [--hashtag T,T] [--geohash G,G]          your groups), by topic, place or the people you
        |    [--following] [--timeout S]              follow
        |  relaygroup info ADDR [--no-profiles]       a group's metadata, roster + roles
        |    [--timeout S]
        |  relaygroup members|admins|roles ADDR       that part of it alone
        |  relaygroup create RELAY [GID|--id GID]     create a group (publishes 9007+9002);
        |    [--name NAME] [--about A]                 --name is needed unless you choose the id
        |    [--picture URL] [--banner URL]            (a UUID on Buzz, which needs the name too)
        |    [--parent GID] [--private] [--closed]
        |    [--hidden] [--restricted]                hidden: out of the directory for non-members;
        |                                             restricted: only members can write
        |    [--topics T,T] [--geohash G]             what `discover` finds it by
        |    [--forum]                                Buzz: a forum channel, not a stream
        |    [--group]                                Buzz: a group (a list of people, no posts)
        |    [--admin-adds]                           Buzz: only owners and admins add people
        |    [--unlisted]                             Buzz: left out of non-members' channel lists
        |    [--handle H] [--mentionable]             Buzz group: its @handle, and let people mention it
        |  relaygroup join ADDR [--code CODE]         request to join (kind 9021); an invite
        |    [--reason R]                              code in the address is used too
        |  relaygroup leave ADDR                      leave (kind 9022) and drop it from your list,
        |                                             also when the relay is gone (exit 124)
        |  relaygroup share ADDR                      the naddr1… link others join from
        |  relaygroup await message ADDR              wait for a new message, or one with --match in it
        |    [--match TEXT] [--timeout S]             (exit 124 when none comes; default 30 s)
        |  relaygroup await member ADDR [USER]        wait until USER (default you) is in the roster
        |  relaygroup await metadata ADDR             wait until the group's metadata changes, or is
        |    [--name N]                               named N
        |  relaygroup message ADDR [TEXT…|-]          post a kind-9 chat to the group, as the app
        |    [--reply-to EVENT] [--cw REASON]         does: previous refs, mentions, q, custom
        |    [--expiration TS] [--timeout S]          emoji; --reply-to answers a group message.
        |    [--file PATH] [--imeta 'URL k=v …|…']    No TEXT: stdin. --imeta attaches uploaded
        |                                             files (NIP-92)
        |  relaygroup messages ADDR                   the group's recent messages, oldest first
        |    [--limit N] [--until TS] [--timeout S]   (deleted ones left out; default --limit 50)
        |    [--follow] [--no-profiles]               --follow: one per line, then new ones as
        |                                             they come, until --timeout or Ctrl-C
        |  relaygroup topics ADDR [--limit N]         the forum's topics (kind 11), newest first
        |    [--until TS] [--no-profiles] [--timeout S]  with how many comments each has
        |  relaygroup threads ADDR                    the same as topics
        |  relaygroup topic ADDR ID|PREFIX            one topic with its comments, as a tree; PREFIX
        |    [--limit N] [--timeout S]                is the start of an id, 4 characters or more
        |  relaygroup topic-post ADDR --title T       start a topic; BODY may be `-` or --file PATH.
        |    [BODY|-] [--file PATH] [--edit]          --edit writes it in ${'$'}VISUAL or ${'$'}EDITOR, the
        |    [composer flags]                         first line as the title when there's no --title
        |  relaygroup thread ADDR --title T [BODY]    the same as topic-post
        |  relaygroup topic-comment ADDR ID|PREFIX    comment on a topic (kind 1111), or on one of
        |    [TEXT…|-] [--file PATH] [--edit]         its comments with --reply-to; no TEXT: stdin.
        |    [--reply-to ID|PREFIX] [composer flags]  --edit: write under the comment you answer
        |  relaygroup talk ADDR [--timeout S]         the group's audio/video room (LiveKit): server,
        |                                             your token and a join link. The token admits
        |                                             whoever holds it, and the link hands it to
        |                                             meet.livekit.io, a third party
        |  relaygroup delete-event ADDR ID[,ID…]      remove messages (kind 9005, moderator/author)
        |  relaygroup delete ADDR                     delete the group (kind 9008, owner/admin)
        |  relaygroup edit ADDR [--name N]            edit metadata (kind 9002, admin);
        |    [--about A] [--picture URL]              carries every field you don't pass
        |    [--banner URL] [--parent GID|--orphan]   over from the current kind 39000, and
        |    [--children GID,GID]                     publishes nothing when it can't read it
        |    [--topics T,T] [--geohash G]             (an empty value clears them)
        |    [--private|--public] [--closed|--open]
        |    [--hidden|--visible]                     --children reorders them, all of them
        |    [--restricted|--unrestricted]
        |    [--livekit|--no-livekit]                 audio/video rooms, if the relay runs them
        |    [--supported-kinds K,K|--all-kinds]      which kinds it takes
        |    [--accept-unverified]                    merge into a 39000 not proven to be the relay's
        |    [--force] [--timeout S]                  edit a group that has no 39000 yet
        |    [--admin-adds true|false]                Buzz: only owners and admins add people
        |    [--unlisted true|false]                  Buzz: hide from (or show in) non-members' lists
        |    [--handle H] [--mentionable true|false]  Buzz group: its @handle, and whether people mention it
        |  relaygroup archive|unarchive ADDR          Buzz: hide a channel, or bring it back
        |  relaygroup invite ADDR [--code CODE]       the link to invite people with; for a closed
        |                                             group, or with --code, also mints the code
        |                                             (kind 9009) the link carries
        |  relaygroup requests ADDR                   who asked to join (9021) and still waits;
        |                                             `put-user` lets them in
        |  relaygroup log ADDR [--limit N]            what moderators did (kinds 9000-9010)
        |  relaygroup participants ADDR               who is in the group's audio room (39004)
        |  relaygroup moved [ADDR]                    other relays where this group's admins, or the
        |                                             people you follow, list it now (default: all
        |                                             your groups)
        |  relaygroup move ADDR NEW_RELAY             point your list at the group's new relay
        |    [--force]                                even when that relay doesn't show the group
        |  relaygroup put-user ADDR USER[,USER…]      add/promote users (kind 9000)
        |    [--role admin|moderator]
        |    [--buzz-role owner|admin|member|guest|bot|writer]
        |  relaygroup remove-user ADDR USER[,USER…]   kick users (kind 9001)
        |  relaygroup pin ADDR REF                    pin an event (kind 9010; on Buzz a
        |                                             NIP-PM 40010); REF is a note1/nevent1/hex
        |                                             id or naddr1/kind:pk:d (not on Buzz)
        |  relaygroup unpin ADDR REF                  unpin it, keeping every other pin
        |                                             (on Buzz a NIP-PM 40011)
        |  relaygroup pins ADDR [--timeout S]         the pinned messages (39005; Buzz 30623)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "relaygroup",
            tail,
            "relaygroup <list|browse|tree|discover|info|members|admins|roles|share|create|join|leave|message|messages|await|topics|topic|topic-post|topic-comment|talk|delete-event|delete|edit|archive|unarchive|invite|requests|log|participants|move|moved|put-user|remove-user|pin|unpin|pins> …",
            help = USAGE,
            routes =
                mapOf(
                    "list" to { rest ->
                        when (rest.firstOrNull()) {
                            "add" -> RelayGroupListCommands.edit(dataDir, rest.drop(1).toTypedArray(), add = true)
                            "remove" -> RelayGroupListCommands.edit(dataDir, rest.drop(1).toTypedArray(), add = false)
                            else -> RelayGroupListCommands.list(dataDir, rest)
                        }
                    },
                    "browse" to { rest -> RelayGroupReadCommands.browse(dataDir, rest, tree = false) },
                    "tree" to { rest -> RelayGroupReadCommands.browse(dataDir, rest, tree = true) },
                    "discover" to { rest -> RelayGroupReadCommands.discover(dataDir, rest) },
                    "share" to { rest -> RelayGroupReadCommands.share(dataDir, rest) },
                    "await" to { rest -> RelayGroupAwaitCommands.dispatch(dataDir, rest) },
                    "archive" to { rest -> RelayGroupModerationCommands.archive(dataDir, rest, archived = true) },
                    "unarchive" to { rest -> RelayGroupModerationCommands.archive(dataDir, rest, archived = false) },
                    "requests" to { rest -> RelayGroupReadCommands.requests(dataDir, rest) },
                    "log" to { rest -> RelayGroupReadCommands.log(dataDir, rest) },
                    "participants" to { rest -> RelayGroupReadCommands.participants(dataDir, rest) },
                    "move" to { rest -> RelayGroupListCommands.move(dataDir, rest) },
                    "moved" to { rest -> RelayGroupListCommands.moved(dataDir, rest) },
                    "info" to { rest -> RelayGroupReadCommands.info(dataDir, rest) },
                    "members" to { rest -> RelayGroupReadCommands.part(dataDir, rest, "members") },
                    "admins" to { rest -> RelayGroupReadCommands.part(dataDir, rest, "admins") },
                    "roles" to { rest -> RelayGroupReadCommands.part(dataDir, rest, "roles") },
                    "create" to { rest -> create(dataDir, rest) },
                    "join" to { rest -> join(dataDir, rest) },
                    "leave" to { rest -> leave(dataDir, rest) },
                    "message" to { rest -> message(dataDir, rest) },
                    "messages" to { rest -> RelayGroupReadCommands.messages(dataDir, rest) },
                    "topics" to { rest -> RelayGroupForumCommands.topics(dataDir, rest) },
                    "threads" to { rest -> RelayGroupForumCommands.topics(dataDir, rest) },
                    "thread" to { rest -> RelayGroupForumCommands.post(dataDir, rest) },
                    "topic" to { rest -> RelayGroupForumCommands.topic(dataDir, rest) },
                    "topic-post" to { rest -> RelayGroupForumCommands.post(dataDir, rest) },
                    "topic-comment" to { rest -> RelayGroupForumCommands.comment(dataDir, rest) },
                    "talk" to { rest -> RelayGroupReadCommands.talk(dataDir, rest) },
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
     * `relaygroup create RELAY [GID | --id GID] [--name NAME] [--about A] [--picture URL] [--banner URL]
     * [--parent GID] [--private] [--closed] [--hidden] [--restricted]` → publishes 9007 + 9002, or the
     * 9007 alone for a chosen id with nothing to say about it. Without an id one is made up, and then
     * the group needs a name.
     */
    @OptIn(ExperimentalUuidApi::class)
    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("group", "admin-adds", "unlisted", "mentionable"))
        val usage = "relaygroup create RELAY [GID | --id GID] [--name NAME] [--about A] [--private] [--closed] [--hidden] [--restricted]"
        val first = args.positionalOrNull(0) ?: throw BadArgs(usage)
        val relay: NormalizedRelayUrl
        val typedId: String?
        when (val address = RelayGroupAddress.parse(first)) {
            is RelayGroupAddress.Named -> {
                relay = address.groupId.relayUrl
                typedId = address.groupId.id
            }

            is RelayGroupAddress.OnRelay -> {
                relay = address.relay
                typedId = args.positionalOrNull(1)
            }

            is RelayGroupAddress.OnTheWeb -> {
                throw BadArgs("$first is a web address, which can only name a group that exists; write a relay with a path as wss://$first")
            }

            null -> {
                throw BadArgs("invalid relay url: $first")
            }
        }
        val idFlag = args.flag("id")
        if (idFlag != null && typedId != null) throw BadArgs("give the group id once: as an argument or with --id")
        val chosenId = (idFlag ?: typedId)?.trim()
        if (chosenId != null && chosenId.isEmpty()) throw BadArgs("the group id is blank")
        val name = args.flag("name")
        if (name == null && chosenId == null) throw BadArgs("relaygroup create needs --name, or a group id of your own")
        val about = args.flag("about")
        val picture = args.flag("picture")
        val banner = args.flag("banner")
        val parent = args.flag("parent")
        val isPrivate = args.bool("private")
        val isClosed = args.bool("closed")
        val isHidden = args.bool("hidden")
        val isRestricted = args.bool("restricted")
        val isForum = args.bool("forum")
        val isGroup = args.bool("group")
        val topics = RelayGroupSupport.topics(args.listFlag("topics"))
        val geohashes = args.flag("geohash")?.let(RelayGroupSupport::geohashes).orEmpty()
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
            val isBuzz = RelayGroupSupport.isBuzz(ctx, relay)
            if (isBuzz) {
                if (name == null) throw BadArgs("a Buzz channel needs --name")
                if (chosenId != null && Uuid.parseOrNull(chosenId) == null) throw BadArgs("a Buzz channel id is a UUID, not '$chosenId'")
                if (isHidden || isRestricted) throw BadArgs("--hidden and --restricted are NIP-29 settings; ${relay.url} is a Buzz relay (--unlisted hides a channel there)")
            } else if (chosenId != null && !chosenId.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
                Output.warn("'$chosenId' has characters that RELAY'GID and HOST/PATH addresses can't carry; share this group by its naddr")
            }
            val groupId = chosenId ?: newRelayGroupId(isBuzz)
            val groupName = name?.let { if (isBuzz) canonicalBuzzChannelName(it) else it.trim() }
            if (groupName != null && groupName.isEmpty()) throw BadArgs("relaygroup create requires a non-blank --name")
            // Nothing to describe: the group is just the 9007, as the caller asked.
            val bare = !isBuzz && name == null && listOf(about, picture, banner, parent).all { it == null } && topics.isEmpty() && geohashes.isEmpty() && !(isPrivate || isClosed || isHidden || isRestricted)
            val templates =
                relayGroupCreateTemplates(
                    isBuzz = isBuzz,
                    groupId = groupId,
                    name = groupName.orEmpty(),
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

            val signedEdit = if (bare) null else ctx.signer.sign(templates.edit)
            val editAck = signedEdit?.let { ctx.publish(it, target) }
            // Track it in our own kind:10009 so `relaygroup list` shows it, matching
            // the Android create flow (Account.createRelayGroup → follow).
            val id = GroupId(groupId, relay)
            val listed = RelayGroupSupport.track(ctx, id, add = true, RelayGroupSupport.state(ctx, id, LOOKUP_MS).metadata)
            if (signedEdit != null && editAck != null) {
                RawEventSupport
                    .publishGuard(editAck, signedEdit.id, extra = mapOf("group_id" to groupId, "step" to "edit", "created" to true, "listed" to listed.listed))
                    ?.let { return it }
            }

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
                    "published" to (createAck.values.any { it.accepted } && editAck?.values?.any { it.accepted } != false),
                ) + listed.fields(),
            )
            return 0
        }
    }

    /**
     * `relaygroup join ADDRESS [--code CODE] [--reason R]`: publishes the 9021 join request to the
     * host relay AND adds the group to the caller's kind-10009 list, so `relaygroup list` reflects it.
     * An invite code in the address (`naddr1…?invite=CODE`, `RELAY'GID?code=CODE`) becomes the `code`
     * tag; an explicit `--code` wins.
     */
    private suspend fun join(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup join ${GroupArg.USAGE} [--code CODE] [--reason R]")
        val code = args.flag("code") ?: group.inviteCode
        val reason = args.flag("reason") ?: ""
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                val signed = ctx.signer.sign(GroupJoinRequestEvent.build(target.id, reason = reason, inviteCode = code))
                val ack = ctx.publish(signed, setOf(target.relay))
                RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
                val listed = RelayGroupSupport.track(ctx, target.groupId, add = true, RelayGroupSupport.state(ctx, target, LOOKUP_MS).metadata)
                Output.emit(
                    target.fields() +
                        mapOf(
                            "code" to code,
                            "published" to ack.values.any { it.accepted },
                            "pow" to signed.pow(),
                            "pending" to ack.isPendingRequest(),
                        ) + listed.fields(),
                )
                0
            }
        }
    }

    /**
     * `relaygroup leave ADDRESS`: publishes the 9022 leave request to the host relay AND removes the
     * group from the caller's kind-10009 list, also when the relay is gone or says they are no
     * member ([RelayGroupLeaveAnswer]). A relay that never answered still ends in `timeout` (exit
     * 124), after the result: whether the user left the group there is not known.
     */
    private suspend fun leave(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup leave ${GroupArg.USAGE}")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                val signed = ctx.signer.sign(GroupLeaveRequestEvent.build(target.id))
                val ack = ctx.publish(signed, setOf(target.relay))
                val answer = RelayGroupLeaveAnswer.of(ack.values)
                if (!answer.leavesTheList) RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
                val listed = RelayGroupSupport.track(ctx, target.groupId, add = false)
                Output.emit(
                    target.fields() +
                        mapOf(
                            "published" to (answer == RelayGroupLeaveAnswer.ACCEPTED),
                            "pending" to ack.isPendingRequest(),
                            "answer" to answer.name.lowercase(),
                            "removed_from_list" to !listed.listed,
                        ) + listed.fields() + RawEventSupport.ackFields(ack),
                )
                if (answer != RelayGroupLeaveAnswer.UNREACHABLE) return 0
                val list = if (listed.listed) "your group list was not changed" else "it is no longer in your group list"
                Output.error("timeout", "${target.relay.url} did not answer the leave request, so you may still be a member there; $list", mapOf("event_id" to signed.id))
            }
        }
    }

    /**
     * `relaygroup message ADDRESS TEXT… [--reply-to EVENT] [--cw REASON] [--expiration TS]`:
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
        val usage = "relaygroup message ${GroupArg.USAGE} [TEXT…|-] [--file PATH] [--reply-to EVENT_ID] [--cw REASON] [--expiration TS] [--imeta 'URL k=v …|…'] [--pow BITS [--pow-timeout S]] [--timeout S]"
        val group = GroupArg.read(args, usage)
        val textArg = TextArg.words(args, group.next)
        val replyInput = args.flag("reply-to")
        val replyId = replyInput?.let { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        val warning = args.flag("cw")
        val expiration = args.futureFlag("expiration")
        val files = ChatSupport.attachments(args)
        val timeoutMs = args.timeoutMs(8)
        val pow = NotePostFlags.parsePow(args)
        args.rejectUnknown()
        // A file can be the whole message.
        val text = if (files.isEmpty()) textArg.orStdin("message text") else ChatSupport.withAttachmentUrls(textArg.orNull().orEmpty(), files)
        if (text.isBlank()) return Output.error("bad_args", "message text must not be blank")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
                val channel = notes.cache.getOrCreateRelayGroupChannel(target.groupId)
                ChatSupport.load(ctx, notes, RelayGroupReadCommands.timelineFilters(target.groupId, PREVIOUS_WINDOW), timeoutMs)
                val reply =
                    replyId?.let { id ->
                        ChatSupport.findInChannel(ctx, notes, id, channel.relays(), timeoutMs)
                            ?: return Output.error("not_found", "no message $id in group ${target.id} on ${target.relay.url}")
                    }
                // Buzz refuses an imeta with fields it doesn't know, so the app sends it only those.
                val attachments = if (RelayGroupSupport.isBuzz(target)) BuzzImeta.sanitize(files) else files
                val template =
                    ChatSupport.compose(ctx, notes, channel, text, reply, warning = warning, expiresAt = expiration, attachments = attachments, timeoutMs = timeoutMs)
                        ?: return Output.error("bad_args", "not a chat: ${target.id}")
                val signed = ChatSupport.signMined(ctx, template, pow) ?: return 124
                notes.addMine(signed)
                val ack = ctx.publish(signed, channel.relays())
                RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
                Output.emit(
                    mapOf("event_id" to signed.id, "kind" to signed.kind) + target.fields() +
                        mapOf(
                            "content" to signed.content,
                            "reply_to" to reply?.idHex,
                            "published" to ack.values.any { it.accepted },
                            "tags" to signed.tags.map { it.toList() },
                        ) + RawEventSupport.ackFields(ack),
                )
                0
            }
        }
    }

    /**
     * `relaygroup delete ADDRESS`: the app's delete-group (kind 9008, owner/admin; the
     * relay drops the group and its messages for everyone), then the group leaves our kind-10009
     * list and is recorded in `RelayGroupDeletions`, as the app does.
     */
    private suspend fun deleteGroup(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = GroupArg.read(args, "relaygroup delete ${GroupArg.USAGE}")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return group.on(ctx) { target ->
                val signed = ctx.signer.sign(relayGroupDeleteTemplate(target.id))
                val ack = ctx.publish(signed, setOf(target.relay))
                RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
                val listed = RelayGroupSupport.track(ctx, target.groupId, add = false)
                // As the app's deleteRelayGroup: the deletion is remembered on this device, so the
                // group stays out of the lists built from cached metadata, across runs.
                ctx.graph.relayGroupDeletionStore.markDeletedAndSave(target.groupId)
                Output.emit(
                    mapOf("event_id" to signed.id, "kind" to signed.kind) + target.fields() +
                        RawEventSupport.ackFields(ack) + mapOf("unlisted" to !listed.listed) + listed.fields().filterKeys { it != "listed" },
                )
                0
            }
        }
    }

    /** How many of the group's newest messages a new one may reference as `previous` (the app's open chat holds this window). */
    private const val PREVIOUS_WINDOW = 50

    /** How long to look for the group's name, to list it by, after the relay took a create or a join. */
    private const val LOOKUP_MS = 4_000L
}

/**
 * Shared skeleton for the group-scoped write verbs: build a template pinned to [group], sign,
 * publish to the host relay, and emit the ack. The [build] lambda returns the event template.
 * The caller reads its flags and positionals from [args] first: this ends with
 * [Args.rejectUnknown], before it opens anything.
 */
internal suspend fun publishScoped(
    dataDir: DataDir,
    args: Args,
    group: GroupArg,
    build: (groupId: String) -> EventTemplate<out Event>,
): Int {
    args.rejectUnknown()

    Context.open(dataDir).use { ctx ->
        ctx.prepare()
        return group.on(ctx) { target -> publishTo(ctx, target.groupId, build(target.id)) }
    }
}

/** [publishScoped] for the Buzz verbs, whose channel is always `RELAY CHANNEL`. */
internal suspend fun publishScoped(
    dataDir: DataDir,
    args: Args,
    usage: String,
    build: (relay: NormalizedRelayUrl, groupId: String) -> EventTemplate<out Event>,
): Int {
    val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
    val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
    val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
    args.rejectUnknown()

    Context.open(dataDir).use { ctx ->
        ctx.prepare()
        return publishTo(ctx, GroupId(groupId, relay), build(relay, groupId))
    }
}

private suspend fun publishTo(
    ctx: Context,
    group: GroupId,
    template: EventTemplate<out Event>,
): Int {
    val signed = ctx.signer.sign(template)
    val ack = ctx.publish(signed, setOf(group.relayUrl))
    RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
    Output.emit(
        mapOf(
            "event_id" to signed.id,
            "kind" to signed.kind,
            "group_id" to group.id,
            "relay" to group.relayUrl.url,
            "published" to ack.values.any { it.accepted },
        ),
    )
    return 0
}
