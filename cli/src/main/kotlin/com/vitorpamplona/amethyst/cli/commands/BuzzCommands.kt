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
import com.vitorpamplona.amethyst.commons.model.BuzzDmAddResult
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzChannelInvites
import com.vitorpamplona.amethyst.commons.model.buzz.toMembershipNotice
import com.vitorpamplona.amethyst.commons.model.buzzDmAddRefusedHistoryTag
import com.vitorpamplona.amethyst.commons.model.buzzDmAddResult
import com.vitorpamplona.amethyst.commons.service.http.Nip98Auth
import com.vitorpamplona.quartz.buzz.dm.BuzzDmRules
import com.vitorpamplona.quartz.buzz.dm.DmAddMemberEvent
import com.vitorpamplona.quartz.buzz.dm.DmHideEvent
import com.vitorpamplona.quartz.buzz.dm.dmHistory
import com.vitorpamplona.quartz.buzz.dm.tags.DmHistoryTag
import com.vitorpamplona.quartz.buzz.dvDmVisibility.DmVisibilityEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleLivenessEvent
import com.vitorpamplona.quartz.buzz.invite.BuzzInviteClaim
import com.vitorpamplona.quartz.buzz.invite.BuzzInviteLink
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.notifications.MemberRemovedNotificationEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageV2Event
import com.vitorpamplona.quartz.buzz.stream.SystemMessageEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync

/**
 * `amy buzz …` — first-class access to the `block/buzz` workspace protocol, driving the
 * same `quartz` models + `commons` aggregator the app uses. Buzz workspaces are NIP-29
 * groups, so join/leave/create still go through `amy relaygroup`; this verb group covers
 * the Buzz-native pieces: channel messages (kind 9 in Buzz's shape), DMs, the workspace itself, the
 * owner attestation (OA), and the agents (jobs, workflows, personas, the console).
 */
object BuzzCommands {
    /** How many one-message filters go in one REQ: relays commonly cap a REQ at ten. */
    private const val MESSAGE_FILTERS_PER_REQ = 10

    private val USAGE =
        """
        |amy buzz join <invite-url> [--accept-policy]  redeem a Buzz invite link (HTTP claim, NIP-98), remember
        |                                            the workspace and share my profile with it
        |amy buzz invite RELAY [--ttl SECS] [--max-uses N]  mint an invite link (owner/admin)
        |amy buzz invites RELAY                      channels someone added me to that I have not answered
        |amy buzz invites accept|decline RELAY GID   put it on my list, or stop showing it
        |amy buzz channels RELAY [--add-all]         the channels and DMs I am in; --add-all lists every channel
        |amy buzz workspaces [list|add RELAY|remove RELAY]  the workspaces console, personas and dm list read
        |amy buzz profile-share RELAY                my profile (kind 0) on a workspace, dated now
        |amy buzz post RELAY GID <text>              post a kind-9 channel message
        |    [--mention P,P]                         …notifying these people (a `p` each)
        |    [--mention-group H,H]                   …and these mentionable groups (a `g` each, `@H` in
        |                                            the text), on a relay with buzz-mentionable-groups
        |    [--file PATH[,PATH]]                    …with files, on the workspace's own media server
        |    [--cw REASON] [--expiration UNIX]
        |amy buzz reply RELAY GID PARENT <text>      reply in PARENT's thread [--broadcast] + post's flags
        |amy buzz edit RELAY GID MSG <text>          edit a message (kind 40003); its attachments stay
        |    [--drop-attachments]                    …unless dropped
        |amy buzz thread RELAY GID MSG [--limit N]   the whole thread MSG is in
        |amy buzz react RELAY GID MSG [EMOJI]        react to a message (kind 7, default +)
        |amy buzz delete RELAY GID MSG [MSG…]        remove messages (kind 9005; mine, or as admin)
        |amy buzz mentions RELAY [--live SECS]       my NIP-LM mentions (history, then live for SECS)
        |    [--since T] [--limit N] [--kinds K,K]
        |amy buzz membership RELAY [--live SECS]     44100/44101 added/removed notices sent to me
        |amy buzz send-later schedule|list|status|cancel …  NIP-SL scheduled messages (30360/30361)
        |amy buzz report file|list|resolve RELAY …   report to the moderators; their queue (owner/admin; 9044)
        |amy buzz read RELAY GID [--limit N]         read recent workspace messages (9/40002/40099)
        |    [--timeout SECS] [--kinds K,K]          …or these kinds; each row carries its tags
        |    [--since T] [--until T]                 …sent in this span (--until pages back)
        |    [--with-edits]                          …and the edit each shows (40003; its author's or owner's)
        |amy buzz forum post|comment|vote|read …     forum posts, comments, votes (45001/45003/45002)
        |amy buzz canvas get|set RELAY GID …         the channel canvas (40100, expected-revision)
        |amy buzz huddle RELAY GID                   the voice huddles live in a channel now (48104)
        |amy buzz attest AGENT [--kind K]            issue a NIP-OA attestation (offline; prints the auth tag)
        |    [--after UNIX] [--before UNIX]
        |amy buzz attest hold TAG_JSON|show|clear    keep the attestation my owner gave me; every sign-in to
        |                                            a workspace then carries it
        |amy buzz console [--relays R,R]             decrypt + aggregate my kind-44200 turn metrics
        |    [--timeout SECS]
        |amy buzz observe RELAY [--live SECS]        my agents' live telemetry (24200, decrypted)
        |amy buzz personas [--relays R,R]            list my kind-30175 personas
        |    [--timeout SECS]
        |amy buzz persona set|show|delete SLUG …     create, change, read or delete one
        |amy buzz dm list [--relays R,R]             list my DMs (44100 member-added + 40099 dm_created)
        |    [--limit N] [--timeout SECS] [--hidden] …only the ones I hid
        |amy buzz dm open RELAY PUBKEY [PUBKEY…]     open a DM (up to 8 more people; agents extra) (kind-41010)
        |amy buzz dm hide|unhide RELAY CHANNEL       hide a DM from my sidebar (kind-41012), or show it again
        |amy buzz dm add-member RELAY CHANNEL PUBKEY [--history ask|include|exclude|agents] add a member to a DM (kind-41011)
        |amy buzz job …                             file/list/show/cancel/upvote agent jobs (43001-43006)
        |amy buzz workflow …                        define/trigger/run/approve Buzz workflows (30620/46020/46030)
        |amy buzz agent up RELAY …                  start an agent on a workspace; `agent doctor RELAY` checks it can
        |amy buzz agent serve RELAY --exec CMD       run a parallel backlog scheduler (worktree-isolated)
        |amy buzz agent grant|retire|grants …       my agents' role grants to groups (kind 30181)
        |amy buzz community members|add|remove|role|grant|icon RELAY …  the roster, roles, grants and icon (13534, 9030-9034)
        |amy buzz community ban|unban|timeout|untimeout RELAY PUBKEY …  keep a person out, or quiet (9040-9043)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz",
            tail,
            USAGE,
            mapOf(
                "join" to { rest -> join(dataDir, rest) },
                "invite" to { rest -> BuzzWorkspaceCommands.invite(dataDir, rest) },
                "invites" to { rest -> BuzzWorkspaceCommands.invites(dataDir, rest) },
                "channels" to { rest -> BuzzWorkspaceCommands.channels(dataDir, rest) },
                "workspaces" to { rest -> BuzzWorkspaceCommands.workspaces(dataDir, rest) },
                "profile-share" to { rest -> BuzzWorkspaceCommands.profileShare(dataDir, rest) },
                "post" to { rest -> BuzzMessageCommands.post(dataDir, rest) },
                "thread" to { rest -> BuzzMessageCommands.thread(dataDir, rest) },
                "huddle" to { rest -> huddle(dataDir, rest) },
                "read" to { rest -> read(dataDir, rest) },
                "reply" to { rest -> BuzzMessageCommands.reply(dataDir, rest) },
                "edit" to { rest -> BuzzMessageCommands.edit(dataDir, rest) },
                "react" to { rest -> BuzzMessageCommands.react(dataDir, rest) },
                "delete" to { rest -> BuzzMessageCommands.delete(dataDir, rest) },
                "mentions" to { rest -> BuzzMessageCommands.mentions(dataDir, rest) },
                "membership" to { rest -> BuzzMessageCommands.membership(dataDir, rest) },
                "send-later" to { rest -> BuzzSendLaterCommands.dispatch(dataDir, rest) },
                "report" to { rest -> BuzzReportCommands.dispatch(dataDir, rest) },
                "attest" to { rest -> BuzzAttestCommands.dispatch(dataDir, rest) },
                "console" to { rest -> BuzzConsoleCommands.console(dataDir, rest) },
                "observe" to { rest -> BuzzConsoleCommands.observe(dataDir, rest) },
                "personas" to { rest -> BuzzPersonaCommands.list(dataDir, rest) },
                "persona" to { rest -> BuzzPersonaCommands.dispatch(dataDir, rest) },
                "dm" to { rest -> dm(dataDir, rest) },
                "job" to { rest -> BuzzJobCommands.dispatch(dataDir, rest) },
                "forum" to { rest -> BuzzForumCommands.forum(dataDir, rest) },
                "canvas" to { rest -> BuzzForumCommands.canvas(dataDir, rest) },
                "workflow" to { rest -> BuzzWorkflowCommands.dispatch(dataDir, rest) },
                "agent" to { rest -> BuzzAgentCommands.dispatch(dataDir, rest) },
                "community" to { rest -> BuzzCommunityCommands.dispatch(dataDir, rest) },
            ),
        )

    /** `buzz dm …` — the Buzz direct-message sub-verbs (list / open / hide / unhide / add-member). */
    private suspend fun dm(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val usage =
            """
            |amy buzz dm list [--relays R,R] [--hidden] [--limit N] [--timeout SECS]
            |amy buzz dm open RELAY PUBKEY [PUBKEY…]
            |amy buzz dm hide RELAY CHANNEL
            |amy buzz dm unhide RELAY CHANNEL
            |amy buzz dm add-member RELAY CHANNEL PUBKEY [--history ask|include|exclude|agents]
            """.trimMargin()
        return route(
            "buzz dm",
            tail,
            usage,
            mapOf(
                "list" to { rest -> dmList(dataDir, rest) },
                "open" to { rest -> dmOpen(dataDir, rest) },
                "hide" to { rest -> dmHide(dataDir, rest) },
                "unhide" to { rest -> dmUnhide(dataDir, rest) },
                "add-member" to { rest -> dmAddMember(dataDir, rest) },
            ),
        )
    }

    /**
     * `buzz dm list` → my DM channels, the latest first. The deployed Buzz relay does NOT emit
     * kind-41001; it addresses each member a kind-44100 member-added notification (`#p` = me,
     * `h` = channel) and a kind-44101 when they are removed. So the channels I am in now are the ones
     * whose newest notice adds me, and the DMs among them the ones with a kind-40099 `dm_created`.
     * Hidden ones (the relay's kind-30622 snapshot) are marked; `--hidden` lists only those.
     */
    private suspend fun dmList(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relaysFlag = args.flag("relays")
        val limit = args.intFlag("limit", 50)
        val timeoutMs = args.timeoutMs(8)
        val onlyHidden = args.bool("hidden")
        args.rejectExtraPositionals(0)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = listOf(ctx.identity.pubKeyHex)
            // A DM lives on its workspace alone: the outbox would only ever answer "none".
            val relays = BuzzWorkspaceRelays.of(ctx, relaysFlag, outbox = false)

            val inboxFilter = Filter(kinds = listOf(MemberAddedNotificationEvent.KIND, MemberRemovedNotificationEvent.KIND, DmVisibilityEvent.KIND), tags = mapOf("p" to me))
            val inbox = ctx.drain(relays.associateWith { listOf(inboxFilter) }, timeoutMs, pendingOnAuthRequired = true)
            val dms =
                relays.flatMap { relay ->
                    val own = inbox.filter { it.first == relay }.map { it.second }.distinctBy { it.id }
                    val channels = BuzzChannelInvites.currentMemberships(own.mapNotNull { it.toMembershipNotice(relay) }).keys.toList()
                    val hidden =
                        own
                            .filterIsInstance<DmVisibilityEvent>()
                            .maxByOrNull { it.createdAt }
                            ?.hiddenChannels()
                            .orEmpty()
                            .toSet()
                    if (channels.isEmpty()) emptyList() else dmRows(ctx, relay, channels, hidden, timeoutMs)
                }
            val rows = dms.filter { !onlyHidden || it["hidden"] == true }.sortedByDescending { it["last_activity"] as Long }.take(limit)
            Output.emit(mapOf("count" to rows.size, "dms" to rows, "relays" to relays.map { it.url }))
            return 0
        }
    }

    private suspend fun dmRows(
        ctx: Context,
        relay: NormalizedRelayUrl,
        channels: List<String>,
        hidden: Set<String>,
        timeoutMs: Long,
    ): List<Map<String, Any?>> {
        val system = dmSystemMessages(ctx, relay, channels, timeoutMs)
        val created = system.filter { it.payload()?.type == "dm_created" }.distinctBy { it.channel() }
        // One filter per DM: the newest message of each, however busy another one is.
        val newest =
            created.mapNotNull { it.channel() }.chunked(MESSAGE_FILTERS_PER_REQ).flatMap { some ->
                ctx.drain(mapOf(relay to some.map { Filter(kinds = listOf(ChatEvent.KIND, StreamMessageV2Event.KIND), tags = mapOf("h" to listOf(it)), limit = 1) }), timeoutMs, pendingOnAuthRequired = true)
            }
        val lastMessage = newest.groupBy({ it.second.tags.hTag() }, { it.second.createdAt }).mapValues { (_, times) -> times.max() }
        return created.map { sys ->
            val last = lastMessage[sys.channel()]
            mapOf(
                "dm_id" to sys.channel(),
                "participants" to dmPeople(sys, system),
                "created_at" to sys.createdAt,
                "relay" to relay.url,
                "hidden" to (sys.channel() in hidden),
                "last_message_at" to last,
                "last_activity" to (last ?: sys.createdAt),
            )
        }
    }

    private suspend fun dmSystemMessages(
        ctx: Context,
        relay: NormalizedRelayUrl,
        channels: List<String>,
        timeoutMs: Long,
    ): List<SystemMessageEvent> =
        ctx
            .drain(mapOf(relay to listOf(Filter(kinds = listOf(SystemMessageEvent.KIND), tags = mapOf("h" to channels)))), timeoutMs, pendingOnAuthRequired = true)
            .map { it.second }
            .filterIsInstance<SystemMessageEvent>()
            .distinctBy { it.id }

    /**
     * Who is in the DM [created] opened. A DM changes in place (history include, agents added or
     * removed), so the people are the dm_created list folded with the later joins and leaves.
     */
    private fun dmPeople(
        created: SystemMessageEvent,
        system: List<SystemMessageEvent>,
    ): List<String> =
        foldDmParticipants(
            participantsOf(created.content),
            system.filter { it.channel() == created.channel() && it.createdAt >= created.createdAt }.map { it.createdAt to it.content },
        )

    /**
     * `buzz dm unhide RELAY CHANNEL` → opens the DM again with the people already in it (kind-41010),
     * which is how Buzz un-hides one: the relay finds the same channel and drops it from my hidden set.
     */
    private suspend fun dmUnhide(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz dm unhide RELAY CHANNEL"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val channelId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        args.rejectExtraPositionals(2)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val system = dmSystemMessages(ctx, relay, listOf(channelId), 8_000)
            val created = system.firstOrNull { it.payload()?.type == "dm_created" } ?: return Output.error("not_found", "$channelId is not a DM you are in on ${relay.url}")
            // A DM with only me in it is opened by naming me.
            val others = dmPeople(created, system).filter { it != me }.ifEmpty { listOf(me) }
            val signed = ctx.signer.sign(BuzzDmRules.openTemplate(others))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val opened = BuzzDmRules.channelIdFromOk(ack.values.firstOrNull { it.accepted }?.message)
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "relay" to relay.url,
                    "group_id" to channelId,
                    "channel_id" to opened,
                    // Another id means the people changed since: the relay opened their other DM instead.
                    "same_dm" to opened?.let { it == channelId },
                    "published" to true,
                ),
            )
            return 0
        }
    }

    /** `buzz huddle RELAY GID` → the huddles the relay says are live in the channel now (kind-48104, never stored). */
    private suspend fun huddle(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz huddle RELAY GID"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        args.rejectExtraPositionals(2)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val live =
                ctx
                    .drain(mapOf(relay to listOf(HuddleLivenessEvent.filter(listOf(groupId)))), 8_000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<HuddleLivenessEvent>()
                    .distinctBy { it.id }
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "group_id" to groupId,
                    "live" to live.isNotEmpty(),
                    "huddles" to live.map { mapOf("id" to it.id, "content" to it.content, "created_at" to it.createdAt) },
                ),
            )
            return 0
        }
    }

    /** `buzz dm open RELAY PUBKEY [PUBKEY…]` → publishes a kind-41010, one `p` per other participant. */
    private suspend fun dmOpen(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz dm open RELAY PUBKEY [PUBKEY…]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")

        val participants = mutableListOf<HexKey>()
        var i = 1
        while (true) {
            val raw = args.positionalOrNull(i) ?: break
            val hex =
                decodePublicKeyAsHexOrNull(raw.trim())?.takeIf { it.isValid() }
                    ?: return Output.error("bad_args", "invalid public key (npub or 64-char hex): $raw")
            if (hex !in participants) participants.add(hex)
            i++
        }
        args.rejectUnknown()
        // At most 9 people, me included, but agents don't count: only the relay knows who is an
        // agent, so the cap is its to enforce (`invalid: a DM may hold at most 9 people…`).
        if (participants.isEmpty()) {
            return Output.error("bad_args", "a DM needs at least one other participant")
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(BuzzDmRules.openTemplate(participants))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            // The relay confirms a DM open synchronously in the OK message as
            // `response:{"channel_id":"…","created":bool}` — the authoritative, relay-assigned
            // channel UUID. Surface it so callers open the chat straight from the ack.
            val okMessage = ack.values.firstOrNull { it.accepted }?.message
            val channelId =
                okMessage
                    ?.substringAfter("response:", "")
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        runCatching {
                            jsonParser
                                .parseToJsonElement(it)
                                .jsonObject["channel_id"]
                                ?.jsonPrimitive
                                ?.content
                        }.getOrNull()
                    }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "relay" to relay.url,
                    "participants" to participants,
                    "published" to ack.values.any { it.accepted },
                    "channel_id" to channelId,
                    "relay_message" to okMessage,
                ),
            )
            return 0
        }
    }

    /** `buzz dm hide RELAY CHANNEL` → publishes a kind-41012 scoped by the DM's `h` tag. */
    private suspend fun dmHide(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        publishToBuzz(dataDir, rest, "buzz dm hide RELAY CHANNEL", words = 2) { _, channelId, _ ->
            DmHideEvent.build(channelId)
        }

    /**
     * `buzz dm add-member RELAY CHANNEL PUBKEY [--history ask|include|exclude|agents]` → publishes a
     * kind-41011 (`h` + new `p`), with the same default as the app: `ask` (`["history", "ask"]`).
     * The relay then decides where there is nothing to decide (a DM of one person forks a new DM
     * without history; people who already share a DM land there) and otherwise refuses with
     * `needs-choice: history`, which this reports as `needs_history_choice` so the caller sends
     * again with `include` (the DM grows in place and PUBKEY sees its history) or `exclude` (no tag:
     * the relay finds or creates the DM of this DM's people plus PUBKEY). `--include-history` is the
     * old spelling of `--history include`. An agent may send no history tag at all (the relay answers
     * `forbidden: only people can share a DM's history`), so for the default `ask` that refusal is
     * answered by sending the add again untagged, and `history` reports `exclude`. `agents` (buzz
     * `5e00da8bb`, NIP-11 `buzz-dm-agents`) adds PUBKEY to this very DM with its history if it is an
     * agent, or changes nothing: the relay refuses `invalid: only agents join this DM in place` for a
     * person. `channel_id` is the DM the conversation is in now, read from the relay's OK, and
     * `created` says whether the relay made it just now.
     */
    private suspend fun dmAddMember(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz dm add-member RELAY CHANNEL PUBKEY [--history ask|include|exclude|agents]"
        val args = Args(rest)
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val channelId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val memberInput = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val member =
            decodePublicKeyAsHexOrNull(memberInput.trim())?.takeIf { it.isValid() }
                ?: return Output.error("bad_args", "invalid public key (npub or 64-char hex): $memberInput")
        val legacyInclude = args.bool("include-history")
        val history = args.flag("history")?.trim()?.lowercase() ?: if (legacyInclude) HISTORY_INCLUDE else HISTORY_ASK
        if (history !in setOf(HISTORY_ASK, HISTORY_INCLUDE, HISTORY_EXCLUDE, HISTORY_AGENTS)) return Output.error("bad_args", usage)
        args.rejectExtraPositionals(3)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            var sentHistory = history
            var signed = ctx.signer.sign(dmAddMemberTemplate(channelId, member, sentHistory))
            var ack = ctx.publish(signed, setOf(relay))
            if (sentHistory == HISTORY_ASK && buzzDmAddRefusedHistoryTag(ack)) {
                // An agent may not send a history tag at all (only people choose): send the default
                // add again untagged, as the app does. An explicit `--history include` keeps the
                // relay's refusal instead of quietly becoming something else.
                sentHistory = HISTORY_EXCLUDE
                signed = ctx.signer.sign(dmAddMemberTemplate(channelId, member, sentHistory))
                ack = ctx.publish(signed, setOf(relay))
            }
            if (buzzDmAddResult(ack, relay, fromChannelId = channelId) == BuzzDmAddResult.NeedsHistoryChoice) {
                return Output.error(
                    "needs_history_choice",
                    "adding $member would let them see this DM's history: send again with --history include or --history exclude",
                    extra = mapOf("event_id" to signed.id, "group_id" to channelId, "member" to member),
                )
            }
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val okMessage = ack.values.firstOrNull { it.accepted }?.message
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "relay" to relay.url,
                    "group_id" to channelId,
                    "member" to member,
                    "history" to sentHistory,
                    "published" to ack.values.any { it.accepted },
                    "channel_id" to BuzzDmRules.channelIdFromOk(okMessage),
                    // false, not null, for an OK that doesn't say: the key's shape before the parser.
                    "created" to (BuzzDmRules.createdFromOk(okMessage) ?: okMessage?.let { false }),
                    "relay_message" to okMessage,
                ),
            )
            return 0
        }
    }

    private fun dmAddMemberTemplate(
        channelId: String,
        member: HexKey,
        history: String,
    ) = DmAddMemberEvent.build(channelId, member) {
        when (history) {
            HISTORY_ASK -> dmHistory(DmHistoryTag.ASK)
            HISTORY_INCLUDE -> dmHistory(DmHistoryTag.INCLUDE)
            HISTORY_AGENTS -> dmHistory(DmHistoryTag.AGENTS)
        }
    }

    private const val HISTORY_ASK = "ask"
    private const val HISTORY_INCLUDE = "include"
    private const val HISTORY_EXCLUDE = "exclude"
    private const val HISTORY_AGENTS = "agents"

    private val jsonMedia = "application/json".toMediaType()
    private val jsonParser = Json { ignoreUnknownKeys = true }

    /**
     * `buzz join <invite-url> [--accept-policy]` → redeems a Buzz workspace invite. A Buzz
     * invite is NOT a NIP-29 code; it's a relay-signed token claimed over HTTP against the
     * tenant host: optionally accept the join policy, then `POST /api/invites/claim`
     * NIP-98-signed by our key. On success we become a relay member and can REQ/publish.
     */
    private suspend fun join(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz join <invite-url> [--accept-policy]"
        val urlArg = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val acceptPolicy = args.bool("accept-policy")
        args.rejectExtraPositionals(1)
        args.rejectUnknown()

        val invite = BuzzInviteLink.parse(urlArg) ?: return Output.error("bad_args", "not a Buzz invite link: $urlArg")
        if (invite.isExpired(TimeUtils.now())) return Output.error("expired", "this invite has expired")
        // The relay writes the link's scheme from its own url: `http://` for a `ws://` deployment.
        val secure = BuzzInviteLink.isSecure(urlArg)
        val httpBase = invite.httpBase(secure)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val http = ctx.okhttp

            // 1. Join policy (optional). A relay with a configured policy requires an accepted
            //    receipt before the claim; one without returns 404 and we skip straight to claim.
            var policyReceipt: String? = null
            val (policyCode, policyBody) = httpGet(http, "$httpBase/api/join-policy")
            if (policyCode == 200) {
                val policy = jsonParser.parseToJsonElement(policyBody).jsonObject["policy"]?.jsonObject
                val version = policy?.get("version")?.jsonPrimitive?.content
                if (version != null) {
                    if (!acceptPolicy) {
                        return Output.error(
                            "policy_required",
                            "this workspace requires accepting its terms + age attestation; re-run with --accept-policy to consent",
                        )
                    }
                    // 2. Accept policy → short-lived, invite-bound receipt (no NIP-98 auth).
                    val acceptReq =
                        buildJsonObject {
                            put("code", invite.code)
                            put("policy_version", version)
                            put("age_confirmed", true)
                        }.toString()
                    val (acceptCode, acceptBody) = httpPost(http, "$httpBase/api/invites/accept-policy", acceptReq, null)
                    if (acceptCode != 200) return Output.error("policy_failed", "accept-policy failed ($acceptCode): $acceptBody")
                    policyReceipt =
                        jsonParser
                            .parseToJsonElement(acceptBody)
                            .jsonObject["receipt"]
                            ?.jsonPrimitive
                            ?.content
                            ?: return Output.error("policy_failed", "accept-policy returned no receipt: $acceptBody")
                }
            }

            // 3. Claim — NIP-98-signed POST. The `u` tag must equal the tenant-host URL.
            val claimUrl = "$httpBase/api/invites/claim"
            val claimReq =
                buildJsonObject {
                    put("code", invite.code)
                    policyReceipt?.let { put("policy_receipt", it) }
                }.toString()
            val authEvent = Nip98Auth.sign(ctx.signer, claimUrl, "POST", claimReq.encodeToByteArray())
            val (claimCode, claimBody) = httpPost(http, claimUrl, claimReq, authEvent.toAuthToken())
            if (claimCode != 200) {
                return when (BuzzInviteClaim.errorOf(claimBody)) {
                    BuzzInviteClaim.ERROR_EXHAUSTED -> {
                        Output.error("exhausted", "this invite has no uses left; ask for a new one")
                    }

                    BuzzInviteClaim.ERROR_EXPIRED -> {
                        Output.error("expired", "this invite has expired")
                    }

                    BuzzInviteClaim.ERROR_INVALID -> {
                        Output.error("invalid", "this invite is not valid for this workspace (revoked, mistyped, or never minted here)")
                    }

                    BuzzInviteClaim.ERROR_JOIN_POLICY_REQUIRED -> {
                        Output.error("policy_required", "this workspace requires accepting its terms + age attestation; re-run with --accept-policy to consent")
                    }

                    else -> {
                        Output.error("claim_failed", "invite claim failed ($claimCode): $claimBody")
                    }
                }
            }

            val result = jsonParser.parseToJsonElement(claimBody).jsonObject
            val status = result["status"]?.jsonPrimitive?.content
            // As the app does on entering one: the verbs that name no relay read it from now on, and its
            // members, who see no other relay's copy of my profile, get one.
            val workspace = buzzRelay(invite.relayUrl(secure))
            workspace?.let { BuzzWorkspaceRelays.remember(ctx, it) }
            val profileShared = workspace != null && BuzzWorkspaceCommands.shareProfile(ctx, workspace)
            Output.emit(
                mapOf(
                    "status" to status,
                    // Distinguish a no-op claim (already a member; no invite use consumed) from a join.
                    "already_member" to (status == BuzzInviteClaim.STATUS_ALREADY_MEMBER),
                    "community_id" to (result["community_id"]?.jsonPrimitive?.content ?: invite.communityId),
                    "role" to (result["role"]?.jsonPrimitive?.content ?: invite.role),
                    "host" to invite.host,
                    "relay" to invite.relayUrl(secure),
                    "profile_shared" to profileShared,
                ),
            )
            return 0
        }
    }

    private suspend fun httpGet(
        http: OkHttpClient,
        url: String,
    ): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            http
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .get()
                        .build(),
                ).executeAsync()
                .use { it.code to it.body.string() }
        }

    private suspend fun httpPost(
        http: OkHttpClient,
        url: String,
        body: String,
        auth: String?,
    ): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url).post(body.toRequestBody(jsonMedia))
            if (auth != null) builder.header("Authorization", auth)
            http.newCall(builder.build()).executeAsync().use { it.code to it.body.string() }
        }

    /**
     * `buzz read RELAY GID [--limit N] [--since T] [--until T] [--kinds K,K] [--with-edits]` → drains
     * the human-visible timeline (or the given kinds), newest first. With `--with-edits` each message
     * also carries `edited_content`: the kind-40003 edit the app shows for it ([BuzzEdits]).
     */
    private suspend fun read(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz read RELAY GID [--limit N] [--since T] [--until T] [--timeout SECS] [--kinds K,K] [--with-edits]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val limit = args.intFlag("limit", 50)
        val timeoutMs = args.timeoutMs(8)
        val since = args.flag("since")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--since must be a unix time") }
        val until = args.flag("until")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--until must be a unix time") }
        val kinds =
            args.flag("kinds")?.split(',')?.map { it.trim().toIntOrNull() ?: return Output.error("bad_args", "--kinds takes numbers") }
                ?: listOf(ChatEvent.KIND, StreamMessageV2Event.KIND, SystemMessageEvent.KIND)
        val withEdits = args.bool("with-edits")
        args.rejectExtraPositionals(2)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val messages =
                ctx
                    .drain(mapOf(relay to listOf(Filter(kinds = kinds, tags = mapOf("h" to listOf(groupId)), since = since, until = until, limit = limit))), timeoutMs, pendingOnAuthRequired = true)
                    .map { it.second }
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt }
                    .take(limit)
            val edits = if (withEdits) BuzzEdits.load(ctx, relay, groupId, messages, timeoutMs) else null
            val rows = messages.map { msg -> BuzzMessageCommands.row(msg) + if (edits != null) mapOf("edited_content" to edits.of(msg)?.content) else emptyMap() }
            Output.emit(mapOf("group_id" to groupId, "relay" to relay.url, "count" to rows.size, "messages" to rows))
            return 0
        }
    }

    /**
     * The DM's people now: [created] (the `dm_created` participants) with each later 40099
     * `member_joined` / `member_added` added and each `member_left` / `member_removed` taken out,
     * oldest first. [changes] are (created_at, content) pairs of that channel's system messages.
     */
    internal fun foldDmParticipants(
        created: List<String>,
        changes: List<Pair<Long, String>>,
    ): List<String> {
        val people = LinkedHashSet(created)
        changes.sortedBy { it.first }.forEach { (_, content) ->
            val obj = runCatching { jsonParser.parseToJsonElement(content).jsonObject }.getOrNull() ?: return@forEach
            val type = (obj["type"] as? JsonPrimitive)?.contentOrNull
            val who =
                ((obj["target"] ?: obj["actor"]) as? JsonPrimitive)?.contentOrNull?.takeIf { it.length == 64 }
                    ?: return@forEach
            when (type) {
                "member_joined", "member_added" -> people.add(who)
                "member_left", "member_removed" -> people.remove(who)
            }
        }
        return people.toList()
    }

    /**
     * The relay's `dm_created` content carries a `participants` array our [SystemMessageEvent]
     * payload model drops, so read it off the raw content.
     *
     * Decoded as JSON, not string-munged: anything that isn't a flat array of non-blank strings is
     * dropped rather than stringified into a plausible-looking pubkey. A pubkey is hex so it can't
     * itself contain a comma, but a nested object or a non-array `participants` used to come back
     * as garbage entries the caller had no way to tell from real ones.
     */
    internal fun participantsOf(content: String): List<String> =
        runCatching {
            jsonParser
                .parseToJsonElement(content)
                .jsonObject["participants"]
                ?.jsonArray
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
        }.getOrNull().orEmpty()
}
