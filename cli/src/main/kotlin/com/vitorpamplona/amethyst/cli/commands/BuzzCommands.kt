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
import com.vitorpamplona.amethyst.commons.model.buzz.AgentFleetAggregator
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzGroupMentions
import com.vitorpamplona.amethyst.commons.model.buzzDmAddRefusedHistoryTag
import com.vitorpamplona.amethyst.commons.model.buzzDmAddResult
import com.vitorpamplona.quartz.buzz.amTurnMetrics.AgentTurnMetricEvent
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaEvent
import com.vitorpamplona.quartz.buzz.dm.BuzzDmRules
import com.vitorpamplona.quartz.buzz.dm.DmAddMemberEvent
import com.vitorpamplona.quartz.buzz.dm.DmHideEvent
import com.vitorpamplona.quartz.buzz.dm.dmHistory
import com.vitorpamplona.quartz.buzz.dm.tags.DmHistoryTag
import com.vitorpamplona.quartz.buzz.groupMentions.BuzzGroupMentionTag
import com.vitorpamplona.quartz.buzz.invite.BuzzInviteClaim
import com.vitorpamplona.quartz.buzz.invite.BuzzInviteLink
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.AttestationConditions
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.OwnerAttestation
import com.vitorpamplona.quartz.buzz.stream.BuzzChatMessage
import com.vitorpamplona.quartz.buzz.stream.StreamMessageV2Event
import com.vitorpamplona.quartz.buzz.stream.SystemMessageEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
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
 * the Buzz-native pieces: channel messages (kind 9 in Buzz's shape), the owner-attestation primitive (OA),
 * and the agent console (turn-metric aggregation + personas).
 */
object BuzzCommands {
    /** Buzz message edit (40003, `buzz-core` `KIND_STREAM_MESSAGE_EDIT`). */
    private const val EDIT_KIND = 40003

    private val USAGE =
        """
        |amy buzz join <invite-url> [--accept-policy]  redeem a Buzz invite link (HTTP claim, NIP-98)
        |amy buzz post RELAY GID <text>              post a kind-9 channel message
        |    [--mention P,P]                         …notifying these people (a `p` each)
        |    [--mention-group H,H]                   …and these mentionable groups (a `g` each, `@H` in
        |                                            the text), on a relay with buzz-mentionable-groups
        |amy buzz reply RELAY GID PARENT <text>      reply in PARENT's thread [--mention P,P] [--broadcast]
        |amy buzz edit RELAY GID MSG <text>          edit my message (kind 40003)
        |amy buzz react RELAY GID MSG [EMOJI]        react to a message (kind 7, default +)
        |amy buzz delete RELAY GID MSG [MSG…]        remove messages (kind 9005; mine, or as admin)
        |amy buzz mentions RELAY [--live SECS]       my NIP-LM mentions (history, then live for SECS)
        |    [--since T] [--limit N] [--kinds K,K]
        |amy buzz membership RELAY [--live SECS]     44100/44101 added/removed notices sent to me
        |amy buzz send-later schedule|list|status|cancel …  NIP-SL scheduled messages (30360/30361)
        |amy buzz report list|resolve RELAY …        the moderation queue (owner/admin; 9044)
        |amy buzz read RELAY GID [--limit N]         read recent workspace messages (9/40002/40099)
        |    [--timeout SECS] [--kinds K,K]          …or these kinds; each row carries its tags
        |    [--with-edits]                          …and each message's newest own edit (40003)
        |amy buzz forum post|comment|vote|read …     forum posts, comments, votes (45001/45003/45002)
        |amy buzz canvas get|set RELAY GID …         the channel canvas (40100, expected-revision)
        |amy buzz attest AGENT [--kind K]            issue a NIP-OA attestation (offline; prints the auth tag)
        |    [--after UNIX] [--before UNIX]
        |amy buzz console [--relays R,R]             decrypt + aggregate my kind-44200 turn metrics
        |    [--timeout SECS]
        |amy buzz personas [--relays R,R]            list my kind-30175 personas
        |    [--timeout SECS]
        |amy buzz dm list [--relays R,R]             list my DMs (44100 member-added + 40099 dm_created)
        |    [--limit N] [--timeout SECS]
        |amy buzz dm open RELAY PUBKEY [PUBKEY…]     open a DM (up to 8 more people; agents extra) (kind-41010)
        |amy buzz dm hide RELAY CHANNEL              hide a DM from my sidebar (kind-41012)
        |amy buzz dm add-member RELAY CHANNEL PUBKEY [--history ask|include|exclude|agents] add a member to a DM (kind-41011)
        |amy buzz job …                             file/list/show/cancel agent jobs (43001-43006)
        |amy buzz workflow …                        trigger/run/approve Buzz workflows (30620/46020/46030)
        |amy buzz agent serve RELAY --exec CMD       run a parallel backlog scheduler (worktree-isolated)
        |amy buzz agent grant|retire|grants …       my agents' role grants to groups (kind 30181)
        |amy buzz community members|add|remove|role|grant RELAY …  the community roster, roles and grants (13534, 9030-9032, 9034)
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
                "post" to { rest -> post(dataDir, rest) },
                "read" to { rest -> read(dataDir, rest) },
                "reply" to { rest -> BuzzMessageCommands.reply(dataDir, rest) },
                "edit" to { rest -> BuzzMessageCommands.edit(dataDir, rest) },
                "react" to { rest -> BuzzMessageCommands.react(dataDir, rest) },
                "delete" to { rest -> BuzzMessageCommands.delete(dataDir, rest) },
                "mentions" to { rest -> BuzzMessageCommands.mentions(dataDir, rest) },
                "membership" to { rest -> BuzzMessageCommands.membership(dataDir, rest) },
                "send-later" to { rest -> BuzzSendLaterCommands.dispatch(dataDir, rest) },
                "report" to { rest -> BuzzReportCommands.dispatch(dataDir, rest) },
                "attest" to { rest -> attest(dataDir, rest) },
                "console" to { rest -> console(dataDir, rest) },
                "personas" to { rest -> personas(dataDir, rest) },
                "dm" to { rest -> dm(dataDir, rest) },
                "job" to { rest -> BuzzJobCommands.dispatch(dataDir, rest) },
                "forum" to { rest -> BuzzForumCommands.forum(dataDir, rest) },
                "canvas" to { rest -> BuzzForumCommands.canvas(dataDir, rest) },
                "workflow" to { rest -> BuzzWorkflowCommands.dispatch(dataDir, rest) },
                "agent" to { rest -> BuzzAgentCommands.dispatch(dataDir, rest) },
                "community" to { rest -> BuzzCommunityCommands.dispatch(dataDir, rest) },
            ),
        )

    /** `buzz dm …` — the Buzz direct-message sub-verbs (list / open / hide / add-member). */
    private suspend fun dm(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val usage =
            """
            |amy buzz dm list [--relays R,R] [--limit N] [--timeout SECS]
            |amy buzz dm open RELAY PUBKEY [PUBKEY…]
            |amy buzz dm hide RELAY CHANNEL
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
                "add-member" to { rest -> dmAddMember(dataDir, rest) },
            ),
        )
    }

    /** `buzz dm list` → discovers my DM channels via kind-44100 member-added notifications, filtered to the kind-40099 `dm_created` ones. */
    private suspend fun dmList(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relaysFlag = args.flag("relays")
        val limit = args.flag("limit")?.toIntOrNull() ?: 50
        val timeoutSecs = args.flag("timeout")?.toLongOrNull() ?: 8
        args.rejectUnknown("relays", "limit", "timeout")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val relays = relaysFor(ctx, relaysFlag)
            if (relays.isEmpty()) return Output.error("no_relays", noRelaysMsg(relaysFlag))

            // The deployed Buzz relay does NOT emit kind-41001; instead it (a) confirms a DM's
            // channel id synchronously in the open OK, and (b) addresses each member a kind-44100
            // member-added notification (`#p` = me, `h` = channel). So discover the channels I'm in
            // via 44100, then keep those whose kind-40099 system message marks them a DM.
            val memberFilter = Filter(kinds = listOf(MemberAddedNotificationEvent.KIND), tags = mapOf("p" to listOf(me)))
            val channelIds =
                ctx
                    .drain(relays.associateWith { listOf(memberFilter) }, timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<MemberAddedNotificationEvent>()
                    .mapNotNull { it.channel() }
                    .distinct()
            if (channelIds.isEmpty()) {
                Output.emit(mapOf("count" to 0, "dms" to emptyList<Any>()))
                return 0
            }

            val sysFilter = Filter(kinds = listOf(SystemMessageEvent.KIND), tags = mapOf("h" to channelIds))
            val systemMessages =
                ctx
                    .drain(relays.associateWith { listOf(sysFilter) }, timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<SystemMessageEvent>()
                    .distinctBy { it.id }
            val byChannel = systemMessages.groupBy { it.channel() }
            val dms =
                systemMessages
                    .filter { it.payload()?.type == "dm_created" }
                    .distinctBy { it.channel() }
                    .sortedByDescending { it.createdAt }
                    .take(limit)
                    .map { sys ->
                        mapOf(
                            "dm_id" to sys.channel(),
                            // A DM changes in place (history include, agents added or removed), so
                            // the people are the dm_created list folded with the later joins/leaves.
                            "participants" to
                                foldDmParticipants(
                                    participantsOf(sys.content),
                                    byChannel[sys.channel()].orEmpty().filter { it.createdAt >= sys.createdAt }.map { it.createdAt to it.content },
                                ),
                            "created_at" to sys.createdAt,
                        )
                    }
            Output.emit(mapOf("count" to dms.size, "dms" to dms))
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
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")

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
        publishScoped(dataDir, rest, "buzz dm hide RELAY CHANNEL") { _, channelId, _ ->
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
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val member =
            decodePublicKeyAsHexOrNull(memberInput.trim())?.takeIf { it.isValid() }
                ?: return Output.error("bad_args", "invalid public key (npub or 64-char hex): $memberInput")
        val legacyInclude = args.bool("include-history")
        val history = args.flag("history")?.trim()?.lowercase() ?: if (legacyInclude) HISTORY_INCLUDE else HISTORY_ASK
        if (history !in setOf(HISTORY_ASK, HISTORY_INCLUDE, HISTORY_EXCLUDE, HISTORY_AGENTS)) return Output.error("bad_args", usage)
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
        args.rejectUnknown("accept-policy")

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
            val authEvent = ctx.signer.sign(HTTPAuthorizationEvent.build(claimUrl, "POST", claimReq.encodeToByteArray()))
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
            Output.emit(
                mapOf(
                    "status" to status,
                    // Distinguish a no-op claim (already a member; no invite use consumed) from a join.
                    "already_member" to (status == BuzzInviteClaim.STATUS_ALREADY_MEMBER),
                    "community_id" to (result["community_id"]?.jsonPrimitive?.content ?: invite.communityId),
                    "role" to (result["role"]?.jsonPrimitive?.content ?: invite.role),
                    "host" to invite.host,
                    "relay" to invite.relayUrl(secure),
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

    /** `buzz post RELAY GID <text>` → publishes a kind-9 channel message in Buzz's shape (`build_message`). */
    private suspend fun post(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz post RELAY GID <text> [--mention P,P] [--mention-group H,H]"
        val args = Args(rest)
        val text = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        if (text.isBlank()) return Output.error("bad_args", "message text must not be blank")
        val mentions = BuzzMessageCommands.mentionsOf(args.flag("mention")) ?: return Output.error("bad_args", "--mention takes pubkeys (hex or npub), comma separated")
        val groupHandles =
            args
                .flag("mention-group")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        if (groupHandles.isNotEmpty()) return postMentioningGroups(dataDir, args, usage, text, mentions, groupHandles)
        return publishScoped(dataDir, rest, usage, allowedFlags = arrayOf("mention", "mention-group")) { _, groupId, _ ->
            BuzzChatMessage.build(groupId, text, mentions = mentions)
        }
    }

    /**
     * `buzz post … --mention-group H,H` (buzz #10470): finds each handle's one unarchived, mentionable
     * group ([BuzzGroupMentions]), tags the message `["g", <group id>]` per group and writes `@H` into
     * the text where it is missing. Like Buzz's CLI it refuses on a relay without
     * [BuzzMentionableTag.NIP11_EXTENSION], which would store the tag and notify nobody.
     */
    private suspend fun postMentioningGroups(
        dataDir: DataDir,
        args: Args,
        usage: String,
        text: String,
        mentions: List<HexKey>,
        handles: List<String>,
    ): Int {
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        args.rejectUnknown("mention", "mention-group")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (ctx.relayInfo(relay)?.supportsExtension(BuzzMentionableTag.NIP11_EXTENSION) != true) {
                return Output.error("unsupported", "${relay.url} does not advertise ${BuzzMentionableTag.NIP11_EXTENSION}, so it would notify no group; nothing was sent")
            }
            val filter = Filter(kinds = listOf(GroupMetadataEvent.KIND), tags = mapOf("t" to listOf(BuzzMentionableTag.DISCOVERY_LABEL)), limit = 500)
            val snapshots = ctx.drain(mapOf(relay to listOf(filter)), 6_000).map { it.second }.filterIsInstance<GroupMetadataEvent>()
            val groups =
                handles.map { input ->
                    when (val found = BuzzGroupMentions.resolve(input, snapshots)) {
                        is BuzzGroupMentions.Resolution.Found -> found
                        is BuzzGroupMentions.Resolution.Invalid -> return Output.error("bad_args", "not a group handle: '$input'")
                        is BuzzGroupMentions.Resolution.NotFound -> return Output.error("not_found", "no mentionable group has the handle @${found.handle} on ${relay.url}")
                        is BuzzGroupMentions.Resolution.Ambiguous -> return Output.error("ambiguous", "@${found.handle} names several mentionable groups (${found.groupIds.joinToString()}); not guessing")
                    }
                }
            val content = BuzzGroupMentionTag.withHandles(text, groups.map { it.handle })
            val template =
                BuzzChatMessage.build(groupId, content, mentions = mentions) {
                    groups.forEach { add(BuzzGroupMentionTag.assemble(it.groupId)) }
                }
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "group_id" to groupId,
                    "relay" to relay.url,
                    "content" to content,
                    "mentioned_groups" to groups.map { mapOf("group_id" to it.groupId, "handle" to it.handle) },
                    "published" to ack.values.any { it.accepted },
                ),
            )
            return 0
        }
    }

    /**
     * `buzz read RELAY GID [--limit N] [--timeout SECS] [--kinds K,K] [--with-edits]` → drains the
     * recent human-visible timeline (or the given kinds). With `--with-edits` each message also
     * carries `edited_content`: the newest kind-40003 edit its own author made of it.
     */
    private suspend fun read(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz read RELAY GID [--limit N] [--timeout SECS] [--kinds K,K] [--with-edits]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val limit = args.flag("limit")?.toIntOrNull() ?: 50
        val timeoutSecs = args.flag("timeout")?.toLongOrNull() ?: 8
        val kinds =
            args.flag("kinds")?.split(',')?.map { it.trim().toIntOrNull() ?: return Output.error("bad_args", "--kinds takes numbers") }
                ?: listOf(ChatEvent.KIND, StreamMessageV2Event.KIND, SystemMessageEvent.KIND)
        val withEdits = args.bool("with-edits")
        args.rejectUnknown("limit", "timeout", "kinds", "with-edits")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val filters =
                listOfNotNull(
                    Filter(kinds = kinds, tags = mapOf("h" to listOf(groupId)), limit = limit),
                    if (withEdits) Filter(kinds = listOf(EDIT_KIND), tags = mapOf("h" to listOf(groupId)), limit = 200) else null,
                )
            val all =
                ctx
                    .drain(mapOf(relay to filters), timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .distinctBy { it.id }
            val edits = all.filter { it.kind == EDIT_KIND && EDIT_KIND !in kinds }
            val messages =
                all
                    .filter { it.kind in kinds }
                    .sortedByDescending { it.createdAt }
                    .take(limit)
                    .map { msg ->
                        val edit =
                            if (withEdits) {
                                edits
                                    .filter { e -> e.pubKey == msg.pubKey && e.tags.any { it.size > 1 && it[0] == "e" && it[1] == msg.id } }
                                    .maxByOrNull { it.createdAt }
                            } else {
                                null
                            }
                        buildMap {
                            put("id", msg.id)
                            put("kind", msg.kind)
                            put("author", msg.pubKey)
                            put("created_at", msg.createdAt)
                            put("content", msg.content)
                            put("tags", msg.tags.map { it.toList() })
                            if (withEdits) put("edited_content", edit?.content)
                        }
                    }
            Output.emit(mapOf("group_id" to groupId, "relay" to relay.url, "count" to messages.size, "messages" to messages))
            return 0
        }
    }

    /**
     * `buzz attest AGENT [--kind K] [--after T] [--before T]` → signs a NIP-OA
     * [OwnerAttestation] authorizing AGENT and prints the `auth` tag. Offline (the
     * signature covers a hashed commitment, not an event) and needs a local private key.
     */
    private suspend fun attest(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz attest AGENT [--kind K] [--after UNIX] [--before UNIX]"
        val agentInput = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val agentHex =
            decodePublicKeyAsHexOrNull(agentInput.trim())?.takeIf { it.isValid() }
                ?: return Output.error("bad_args", "invalid agent public key (npub or 64-char hex): $agentInput")
        val kind = args.flag("kind")?.let { it.toIntOrNull() ?: return Output.error("bad_args", "kind must be an integer") }
        val after = args.flag("after")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "after must be a unix time") }
        val before = args.flag("before")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "before must be a unix time") }
        args.rejectUnknown("kind", "after", "before")

        Context.open(dataDir).use { ctx ->
            val keyPair = ctx.identity.keyPair()
            if (keyPair.privKey == null) return Output.error("no_private_key", "attestation signing needs a local private key")
            val conditions = AttestationConditions(kind = kind, createdAtBefore = before, createdAtAfter = after)
            val attestation =
                try {
                    OwnerAttestation.sign(agentHex, conditions, keyPair)
                } catch (e: IllegalArgumentException) {
                    return Output.error("bad_args", e.message ?: "could not sign the attestation")
                }
            Output.emit(
                mapOf(
                    "agent" to agentHex,
                    "owner" to attestation.ownerPubKey,
                    "conditions" to attestation.conditions.ifEmpty { null },
                    "sig" to attestation.sig,
                    "auth_tag" to attestation.toTag().toList(),
                ),
            )
            return 0
        }
    }

    /**
     * `buzz console [--relays R,R] [--timeout SECS]` → fetches my kind-44200 turn metrics
     * (`#p` = me), NIP-44-decrypts them, and aggregates fleet + per-agent cost via the same
     * [AgentFleetAggregator] the app's Agent Console uses.
     */
    private suspend fun console(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relaysFlag = args.flag("relays")
        val timeoutSecs = args.flag("timeout")?.toLongOrNull() ?: 15
        args.rejectUnknown("relays", "timeout")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val relays = relaysFor(ctx, relaysFlag)
            if (relays.isEmpty()) return Output.error("no_relays", noRelaysMsg(relaysFlag))

            val filter = Filter(kinds = listOf(AgentTurnMetricEvent.KIND), tags = mapOf("p" to listOf(me)))
            val decrypted =
                ctx
                    .drain(relays.associateWith { listOf(filter) }, timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<AgentTurnMetricEvent>()
                    .distinctBy { it.id }
                    .mapNotNull { e -> e.decryptOrNull(ctx.signer)?.let { (e.agentPubKey() ?: e.pubKey) to it } }
            val metrics = AgentFleetAggregator.aggregate(decrypted)

            Output.emit(
                mapOf(
                    "total_cost_usd" to metrics.totals.costUsd,
                    "total_tokens" to metrics.totals.totalTokens,
                    "input_tokens" to metrics.totals.inputTokens,
                    "output_tokens" to metrics.totals.outputTokens,
                    // null = never reported (NIP-AM: an omitted cache component is unknown, not zero)
                    "cache_read_tokens" to metrics.totals.cacheReadTokens,
                    "cache_write_tokens" to metrics.totals.cacheWriteTokens,
                    "turns" to metrics.totalTurns,
                    "sessions" to metrics.totalSessions,
                    "agents" to metrics.agents.size,
                    "estimated" to metrics.hasUnreliableEstimates,
                    "breakdown" to
                        metrics.agents.map {
                            mapOf(
                                "agent" to it.agentPubKey,
                                "cost_usd" to it.totals.costUsd,
                                "tokens" to it.totals.totalTokens,
                                "turns" to it.turns,
                                "sessions" to it.sessions,
                                "models" to it.models.sorted(),
                                "last_activity" to it.lastActivity,
                            )
                        },
                ),
            )
            return 0
        }
    }

    /** `buzz personas [--relays R,R] [--timeout SECS]` → lists my kind-30175 persona definitions. */
    private suspend fun personas(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relaysFlag = args.flag("relays")
        val timeoutSecs = args.flag("timeout")?.toLongOrNull() ?: 15
        args.rejectUnknown("relays", "timeout")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val relays = relaysFor(ctx, relaysFlag)
            if (relays.isEmpty()) return Output.error("no_relays", noRelaysMsg(relaysFlag))

            val filter = Filter(kinds = listOf(PersonaEvent.KIND), authors = listOf(me))
            val personas =
                ctx
                    .drain(relays.associateWith { listOf(filter) }, timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<PersonaEvent>()
                    // Newest per addressable slug (replaceable): keep the latest for each d tag.
                    .groupBy { it.slug() }
                    .values
                    .mapNotNull { versions -> versions.maxByOrNull { it.createdAt } }
                    .sortedBy { it.personaOrNull()?.displayName ?: it.slug() }
                    .map {
                        val content = it.personaOrNull()
                        mapOf(
                            "slug" to it.slug(),
                            "display_name" to content?.displayName,
                            "model" to content?.model,
                            "runtime" to content?.runtime,
                            "provider" to content?.provider,
                        )
                    }
            Output.emit(mapOf("count" to personas.size, "personas" to personas))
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

    /**
     * The `no_relays` detail. Passing `--relays` and having every entry rejected also lands here
     * (the flag wins, so the outbox is never consulted), and telling that user to pass the flag
     * they just passed is useless — name the real problem instead.
     */
    private fun noRelaysMsg(relaysFlag: String?) =
        if (relaysFlag == null) {
            "no relays: pass --relays ws://…"
        } else {
            "no usable relays in --relays: expected comma-separated ws:// or wss:// urls, got '$relaysFlag'"
        }

    /** The `--relays` set if given, else the account's outbox relays. */
    private suspend fun relaysFor(
        ctx: Context,
        relaysFlag: String?,
    ) = relaysFlag
        ?.split(",")
        ?.mapNotNull { normalizeGroupRelay(it) }
        ?.toSet()
        ?: ctx.outboxRelays()
}
