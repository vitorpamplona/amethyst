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
import com.vitorpamplona.amethyst.cli.GeohashIdentityFileStore
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.chats.geohashChat.GeohashChatPow
import com.vitorpamplona.amethyst.commons.chats.geohashChat.geohashReactionTemplate
import com.vitorpamplona.amethyst.commons.chats.geohashChat.mineGeohashChatPost
import com.vitorpamplona.amethyst.commons.chats.geohashChat.prepareGeohashChatPost
import com.vitorpamplona.amethyst.commons.chats.publicChannels.channelMessageTemplate
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.GeohashChatIdentityState
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.geohashChat.GeohashChatChannel
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelayCsvLoader
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelayDirectory
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashChannelLevel
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashChatEvent
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashPresenceEvent
import com.vitorpamplona.quartz.experimental.bitchat.identity.GeohashKeyDerivation
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHash
import com.vitorpamplona.quartz.nip13Pow.miner.PoWRankEvaluator
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip51Lists.geohashList.GeohashListEvent
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlin.time.Duration.Companion.seconds

/**
 * `amy geochat <listen|send|keys>` — Bitchat-interoperable public geohash chat
 * (location channels) over Nostr.
 *
 * Messages are ephemeral kind-20000 events tagged `["g", geohash]`, signed with a
 * per-geohash throwaway identity, and routed to the relays geographically nearest
 * the cell (the [GeoRelayDirectory]). This verb drives the same quartz + commons
 * code the apps use, so it doubles as an interop harness against a real Bitchat
 * client: run `listen` in one place, `send` (or a Bitchat device) in another.
 *
 * Because the events are ephemeral, relays broadcast them live but do not store
 * them — `listen` therefore holds an open subscription for `--seconds` and reports
 * everything that arrives in that window.
 */
object GeochatCommands {
    private const val DEFAULT_LISTEN_SECONDS = 30L
    private const val DEFAULT_LIMIT = 50

    val USAGE: String =
        """
        |amy geochat — Bitchat-interoperable public geohash chat (ephemeral kind:20000)
        |
        |  geochat listen GEOHASH [--seconds N]        hold a live subscription to the cell and report
        |          [--limit N] [--relay URL[,URL…]]     messages + present pubkeys seen in the window
        |          [--no-fetch] [--include-hidden]      (default --seconds 30, --limit 50), without the
        |                                              people and words you hide. What it hears is kept
        |                                              for a day, so it can be answered or reacted to
        |  geochat send GEOHASH MESSAGE [--nick NAME]  post as the app does: your per-cell identity
        |          [--teleport] [--as-self]             (or your account with --as-self), 8-bit PoW
        |          [--reply-to ID] [--pow BITS]         (--pow, default 8) for at most --pow-timeout
        |          [--pow-timeout SECS] [--seed HEX]    (default 2s); --seed signs with that seed's
        |          [--relay URL[,URL…]] [--no-fetch]    cell key instead
        |  geochat react GEOHASH EVENT [REACTION]      react (default +) to a message `listen` heard in
        |          [--as-self] [--undo]                the last day, under your per-cell identity (or
        |          [--relay URL[,URL…]] [--no-fetch]    your account with --as-self); --undo takes the
        |                                              same reaction back
        |  geochat presence GEOHASH [--nick NAME]      say you are in the cell (kind 20001)
        |          [--as-self] [--relay URL[,URL…]] [--no-fetch]
        |  geochat join | leave GEOHASH                your location channels (kind 10081), privately:
        |                                             the same list as followed geohashes
        |  geochat joined                              the location channels you joined
        |  geochat relays GEOHASH [--no-fetch]         the relays nearest the cell
        |  geochat cells LAT,LON                       the cells at a place, from region to building
        |  geochat keys GEOHASH [--seed HEX]           your pubkey in that cell (or the seed's)
        |  geochat nick [NAME]                         show or set your location-chat nickname
        |
        |  --relay accepts a comma-separated list; bare wss://… positionals are
        |  also accepted for back-compat. --no-fetch skips the geo-relay
        |  directory refresh.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "geochat",
            tail,
            "geochat <listen|send|react|presence|join|leave|joined|relays|cells|keys|nick> …",
            mapOf(
                "listen" to { rest -> listen(dataDir, rest) },
                "send" to { rest -> send(dataDir, rest) },
                "react" to { rest -> react(dataDir, rest) },
                "presence" to { rest -> presence(dataDir, rest) },
                "join" to { rest -> membership(dataDir, rest, join = true) },
                "leave" to { rest -> membership(dataDir, rest, join = false) },
                "joined" to { rest -> joined(dataDir, rest) },
                "relays" to { rest -> relays(rest) },
                "cells" to { rest -> cells(rest) },
                "keys" to { rest -> keys(dataDir, rest) },
                "nick" to { rest -> nick(dataDir, rest) },
            ),
            help = USAGE,
        )

    /**
     * `amy geochat listen <geohash> [--seconds N] [--limit N] [--relay wss://… ...] [--no-fetch]`
     * Holds a live subscription to kinds 20000/20001 for the cell and reports the
     * chat messages + distinct present pubkeys seen in the window.
     */
    private suspend fun listen(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val geohash =
            args.positional.firstOrNull()?.lowercase()
                ?: return Output.error("bad_args", "geochat listen <geohash> [--seconds N] [--limit N] [--relay …] [--no-fetch]")
        if (!isGeohash(geohash)) return Output.error("bad_args", "not a geohash: $geohash")

        val seconds = args.longFlag("seconds", DEFAULT_LISTEN_SECONDS)
        val limit = args.intFlag("limit", DEFAULT_LIMIT)
        val includeHidden = args.bool("include-hidden")
        rejectLeftovers(args, positionals = 1)
        val relays = resolveRelays(args, geohash)
        if (relays.isEmpty()) return Output.error("no_relays", "no relays for geohash $geohash (directory empty / bad --relay)")

        val since = TimeUtils.now() - seconds.coerceAtLeast(1)
        val filter = Filter(kinds = listOf(GeohashChatEvent.KIND, GeohashPresenceEvent.KIND), tags = mapOf("g" to listOf(geohash)), since = since, limit = limit)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val (heard, hidden) =
                coroutineScope {
                    val hidden = if (includeHidden) null else async { ChatSupport.hiddenUsers(ctx, 8_000) }
                    LiveListen.collect(ctx, relays.associateWith { listOf(filter) }, seconds) to hidden?.await()
                }
            ctx.heardChats.add(heardKey(geohash), heard.filter { it.second is GeohashChatEvent })
            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            notes.addAll(heard)
            val chats = heard.map { it.second }.filterIsInstance<GeohashChatEvent>()
            val shown = chats.filter { event -> hidden == null || notes.cache.getNoteIfExists(event.id)?.isHiddenFor(hidden) != true }
            val messages = shown.sortedBy { it.createdAt }.takeLast(limit).map { messageJson(it) }
            val present = heard.map { it.second.pubKey }.distinct()
            Output.emit(
                mapOf(
                    "geohash" to geohash,
                    "relays" to relays.map { it.url },
                    "listened_seconds" to seconds,
                    "participants" to present.size,
                    "participant_pubkeys" to present,
                    "message_count" to messages.size,
                    "hidden_count" to chats.size - shown.size,
                    "messages" to messages,
                ),
            )
            return 0
        }
    }

    /**
     * `amy geochat send <geohash> <message> [--nick NAME] [--teleport] [--as-self] [--reply-to ID]
     *   [--pow BITS] [--pow-timeout SECS] [--seed HEX] [--relay wss://… ...] [--no-fetch]`
     * The app's location-chat send: the message from `channelMessageTemplate` (tagged, with the
     * account's custom emoji), signed with the account's per-cell identity
     * ([GeohashChatIdentityState], persisted in `~/.amy/<account>/geohash-identity.json` for a
     * bunker account) or with the account itself under `--as-self`, after Bitchat's PoW (8 bits,
     * at most 2 s by default) in [prepareGeohashChatPost]. `--seed` signs with a key derived from
     * that seed instead; with no account and no `--seed`, a random identity for this run.
     */
    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("reply-to"))
        val geohash = args.positional.getOrNull(0)?.lowercase()
        val message = args.positional.getOrNull(1)
        if (geohash == null || message == null) {
            return Output.error("bad_args", "geochat send <geohash> <message> [--nick NAME] [--teleport] [--as-self] [--reply-to ID] [--pow BITS] [--seed HEX] [--relay …] [--no-fetch]")
        }
        if (!isGeohash(geohash)) return Output.error("bad_args", "not a geohash: $geohash")

        val seedHex = args.flag("seed")
        val explicitSeed = seedHex?.let { parseSeed(it) ?: return Output.error("bad_args", "--seed must be 64 hex chars (32 bytes)") }
        val nickFlag = args.flag("nick")?.takeIf { it.isNotBlank() }
        val teleported = args.bool("teleport")
        val asSelf = args.bool("as-self")
        val replyId = args.flag("reply-to")?.let { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        val powBits = args.intFlag("pow", GeohashChatPow.DEFAULT_BITS)
        val powBudget = args.flag("pow-timeout")?.let { (it.toDoubleOrNull() ?: return Output.error("bad_args", "--pow-timeout must be seconds")).seconds } ?: GeohashChatPow.DEFAULT_BUDGET
        if (asSelf && explicitSeed != null) return Output.error("bad_args", "--as-self signs with your account; it can't be combined with --seed")

        rejectLeftovers(args, positionals = 2)
        val relays = resolveRelays(args, geohash)
        if (relays.isEmpty()) return Output.error("no_relays", "no relays for geohash $geohash (directory empty / bad --relay)")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (ctx.anonymous && asSelf) return Output.error("no_account", "--as-self needs an account (amy login)")
            (if (ctx.anonymous) null else CellIdentities(ctx, dataDir)).use { identities ->
                val identity = identities?.state
                val channel = GeohashChatChannel(geohash)
                val notes = OneShotNoteCache(NoteSupport.access(ctx))
                val reply = replyId?.let { heardMessage(ctx, notes, geohash, it, relays) ?: return notHeard(it, geohash) }
                val nickname = nickFlag ?: identity?.nickname()?.ifBlank { null }
                val template =
                    if (ctx.anonymous) {
                        channelMessageTemplate(channel, message, emptyList(), reply, emptyList(), "", nickname = nickname, teleported = teleported)
                    } else {
                        ChatSupport.compose(ctx, notes, channel, message, reply, nickname = nickname, teleported = teleported)
                    } ?: return Output.error("bad_args", "not a geohash chat: $geohash")

                val post =
                    if (identity != null && explicitSeed == null) {
                        prepareGeohashChatPost(template, geohash, identity, ctx.signer, asSelf, defaultThreads(), powBits, powBudget)
                    } else {
                        // `--seed` (or no account): that seed's key for the cell, mined the same way.
                        val seed = explicitSeed ?: RandomInstance.bytes(GeohashKeyDerivation.SEED_SIZE)
                        mineGeohashChatPost(template, NostrSignerInternal(GeohashKeyDerivation.deriveKeyPair(seed, geohash)), defaultThreads(), powBits, powBudget)
                    }
                val event = post.signer.sign(post.template)
                val acks = ctx.publish(event, relays.toSet())
                RawEventSupport.publishGuard(acks, event.id)?.let { return it }
                ctx.heardChats.add(heardKey(geohash), listOf(relays.first() to event))
                Output.emit(
                    mapOf(
                        "event_id" to event.id,
                        "author" to event.pubKey,
                        "geohash" to geohash,
                        "nickname" to nickname,
                        "teleported" to teleported,
                        "as_self" to asSelf,
                        "identity" to
                            when {
                                asSelf -> "account"
                                explicitSeed != null -> "seed"
                                identity != null -> "account_cell"
                                else -> "ephemeral"
                            },
                        "pow" to PoWRankEvaluator.calculatePowRankOf(event.id),
                        "content" to event.content,
                        "reply_to" to reply?.idHex,
                    ) + RawEventSupport.ackFields(acks),
                )
            }
        }
        return 0
    }

    /**
     * `amy geochat react GEOHASH EVENT [REACTION] [--as-self] [--undo]`: the app's tap on a location
     * message ([geohashReactionTemplate]), signed by the per-cell key so it doesn't name the account,
     * or by the account under `--as-self`. A reaction already sent is not sent twice.
     */
    private suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val words = words(args)
        val usage = "geochat react GEOHASH EVENT [REACTION] [--as-self] [--undo] [--relay URL[,URL…]] [--no-fetch]"
        if (words.size !in 2..3) return Output.error("bad_args", usage)
        val geohash = words[0].lowercase()
        if (!isGeohash(geohash)) return Output.error("bad_args", "not a geohash: $geohash")
        val targetId = ChatSupport.eventId(words[1]) ?: return Output.error("bad_args", "not an event id: ${words[1]}")
        val reaction = words.getOrNull(2) ?: "+"
        val asSelf = args.bool("as-self")
        val undo = args.bool("undo")
        rejectLeftovers(args, positionals = 3)
        val relays = resolveRelays(args, geohash)
        if (relays.isEmpty()) return Output.error("no_relays", "no relays for geohash $geohash (directory empty / bad --relay)")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            CellIdentities(ctx, dataDir).use { identities ->
                val signer = if (asSelf) ctx.signer else NostrSignerInternal(identities.state.keyPair(geohash))
                val notes = OneShotNoteCache(NoteSupport.access(ctx))
                val target = heardMessage(ctx, notes, geohash, targetId, relays) ?: return notHeard(targetId, geohash)
                val filter = Filter(kinds = listOf(ReactionEvent.KIND), authors = listOf(signer.pubKey), tags = mapOf("e" to listOf(targetId)))
                notes.addAll(ctx.store.query<Event>(filter).map { null to it } + ctx.drain(relays.associateWith { listOf(filter) }))
                val mine =
                    target.reactions[reaction]
                        ?.filter { it.author?.pubkeyHex == signer.pubKey }
                        ?.mapNotNull { it.event }
                        .orEmpty()
                val fields = mapOf("geohash" to geohash, "target" to targetId, "reaction" to reaction, "author" to signer.pubKey, "as_self" to asSelf, "reacted" to !undo)
                if (undo && mine.isEmpty()) return Output.error("not_found", "you have no $reaction reaction on $targetId there")
                if (!undo && mine.isNotEmpty()) {
                    Output.emit(fields + mapOf("changed" to false, "event_id" to mine.first().id))
                    return 0
                }
                val hint = target.toEventHint<Event>() ?: return notHeard(targetId, geohash)
                val signed: Event = signer.sign(geohashReactionTemplate(hint, reaction, mine))
                return RawEventSupport.publishAndEmit(ctx, signed, relays.toSet(), fields + mapOf("changed" to true, "kind" to signed.kind))
            }
        }
    }

    /** `amy geochat presence GEOHASH [--nick NAME] [--as-self]`: a kind-20001 "I'm here", which `listen` counts. */
    private suspend fun presence(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val geohash = words(args).singleOrNull()?.lowercase() ?: return Output.error("bad_args", "geochat presence GEOHASH [--nick NAME] [--as-self] [--relay URL[,URL…]] [--no-fetch]")
        if (!isGeohash(geohash)) return Output.error("bad_args", "not a geohash: $geohash")
        val nick = args.flag("nick")?.trim()?.ifEmpty { null }
        val asSelf = args.bool("as-self")
        rejectLeftovers(args, positionals = 1)
        val relays = resolveRelays(args, geohash)
        if (relays.isEmpty()) return Output.error("no_relays", "no relays for geohash $geohash (directory empty / bad --relay)")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            CellIdentities(ctx, dataDir).use { identities ->
                val signer = if (asSelf) ctx.signer else NostrSignerInternal(identities.state.keyPair(geohash))
                val nickname = nick ?: identities.state.nickname().ifBlank { null }
                val signed: Event = signer.sign(GeohashPresenceEvent.build(geohash, nickname))
                return RawEventSupport.publishAndEmit(ctx, signed, relays.toSet(), mapOf("kind" to signed.kind, "geohash" to geohash, "nickname" to nickname, "author" to signer.pubKey, "as_self" to asSelf))
            }
        }
    }

    private val CELLS = JoinedListSupport.JoinedList(GeohashListEvent.KIND) { it.geohashList }

    private suspend fun joinedCells(account: Account): List<String> =
        account.geohashList
            .getGeohashList()
            ?.let { account.geohashListDecryptionCache.geohashes(it) }
            .orEmpty()
            .map { it.lowercase() }
            .distinct()

    /** `geochat join|leave GEOHASH`: the account's location channels, which are also its followed geohashes. */
    private suspend fun membership(
        dataDir: DataDir,
        rest: Array<String>,
        join: Boolean,
    ): Int {
        val args = Args(rest)
        val geohash = args.positionalOrNull(0)?.lowercase() ?: return Output.error("bad_args", "geochat ${if (join) "join" else "leave"} GEOHASH [--relay URL[,URL…]]")
        if (!isGeohash(geohash)) return Output.error("bad_args", "not a geohash: $geohash")
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outcome =
                JoinedListSupport.apply(ctx, CELLS, join, extra, { geohash in joinedCells(it) }) {
                    if (join) it.geohashList.follow(geohash) else it.geohashList.unfollow(geohash)
                }
            return JoinedListSupport.emit(outcome, mapOf("geohash" to geohash))
        }
    }

    private suspend fun joined(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        val extra = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val fresh = JoinedListSupport.refreshForReading(ctx, listOf(CELLS), extra, timeoutMs)
            val cells = joinedCells(ctx.account()).sorted()
            Output.emit(mapOf("count" to cells.size, "up_to_date" to fresh, "geohashes" to cells))
            return 0
        }
    }

    /** `geochat relays GEOHASH`: where that cell's messages go, nearest first. */
    private suspend fun relays(rest: Array<String>): Int {
        val args = Args(rest)
        val geohash = args.positionalOrNull(0)?.lowercase() ?: return Output.error("bad_args", "geochat relays GEOHASH [--no-fetch]")
        if (!isGeohash(geohash)) return Output.error("bad_args", "not a geohash: $geohash")
        args.bool("no-fetch")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val relays = resolveRelays(args, geohash)
        Output.emit(mapOf("geohash" to geohash, "count" to relays.size, "relays" to relays.map { it.url }))
        return 0
    }

    /** `geochat cells LAT,LON`: the location channels at a place, as the app's "Near me" lists them. */
    private fun cells(rest: Array<String>): Int {
        val args = Args(rest)
        val parts = args.positionalOrNull(0)?.split(',')?.map { it.trim().toDoubleOrNull() }
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val latitude = parts?.getOrNull(0)
        val longitude = parts?.getOrNull(1)
        if (parts?.size != 2 || latitude == null || longitude == null || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            return Output.error("bad_args", "geochat cells LAT,LON (decimal degrees)")
        }
        val here = GeoHash.encode(latitude, longitude, GeohashChannelLevel.BUILDING.chars).toString()
        Output.emit(
            mapOf(
                "latitude" to latitude,
                "longitude" to longitude,
                "cells" to GeohashChannelLevel.ordered.map { mapOf("level" to it.name.lowercase(), "geohash" to it.cellFor(here)) },
            ),
        )
        return 0
    }

    /**
     * `amy geochat keys <geohash> [--seed HEX]`: the pubkey you post under in that cell: the
     * account's per-cell identity (as `geochat send` and the app use it), or the one derived from
     * `--seed`.
     */
    private suspend fun keys(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val geohash = args.positional.firstOrNull()?.lowercase() ?: return Output.error("bad_args", "geochat keys <geohash> [--seed HEX]")
        if (!isGeohash(geohash)) return Output.error("bad_args", "not a geohash: $geohash")
        val seedHex = args.flag("seed")
        args.rejectUnknown()
        if (seedHex != null) {
            val seed = parseSeed(seedHex) ?: return Output.error("bad_args", "--seed must be 64 hex chars (32 bytes)")
            val keyPair = GeohashKeyDerivation.deriveKeyPair(seed, geohash)
            Output.emit(mapOf("geohash" to geohash, "pubkey" to keyPair.pubKey.toHexKey(), "seed" to seed.toHexKey(), "identity" to "seed"))
            return 0
        }
        Context.open(dataDir).use { ctx ->
            CellIdentities(ctx, dataDir).use { identities ->
                Output.emit(
                    mapOf(
                        "geohash" to geohash,
                        "pubkey" to
                            identities.state
                                .keyPair(geohash)
                                .pubKey
                                .toHexKey(),
                        "identity" to "account_cell",
                    ),
                )
            }
        }
        return 0
    }

    /**
     * `amy geochat nick [NAME]`: the location-chat nickname the account posts under (Bitchat's
     * `n` tag), kept with its geohash identity as the app keeps it. No NAME prints it; `""` clears it.
     */
    private suspend fun nick(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.positionalOrNull(0)
        args.rejectUnknown()
        val store = GeohashIdentityFileStore.of(dataDir)
        Context.open(dataDir).use { _ ->
            if (name != null) store.write(store.read().copy(nickname = name.trim()))
            Output.emit(mapOf("nickname" to store.read().nickname.orEmpty()))
        }
        return 0
    }

    // ------------------------------------------------------------------

    /** The key [com.vitorpamplona.amethyst.cli.HeardChatStore] keeps a cell's messages under. */
    private fun heardKey(geohash: String) = "geohash:$geohash"

    /** The positionals that aren't the bare `wss://…` relays this command also accepts. */
    private fun words(args: Args): List<String> = args.positional.filterNot { isRelayWord(it) }

    private fun isRelayWord(word: String) = word.startsWith("wss://") || word.startsWith("ws://")

    /** Refuses unknown flags and words before anything is dialed. */
    private fun rejectLeftovers(
        args: Args,
        positionals: Int,
    ) {
        args.bool("no-fetch")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val extra = words(args).drop(positionals)
        require(extra.isEmpty()) { "unexpected argument: ${extra.first()}" }
    }

    /** The message [id] of a cell: what `listen` heard, or the copy of a relay that stores it. */
    private suspend fun heardMessage(
        ctx: Context,
        notes: OneShotNoteCache,
        geohash: String,
        id: HexKey,
        relays: List<NormalizedRelayUrl>,
    ): Note? {
        notes.addAll(ctx.heardChats.read(heardKey(geohash)))
        return ChatSupport.findInChannel(ctx, notes, id, relays.toSet(), 8_000)
    }

    private fun notHeard(
        id: HexKey,
        geohash: String,
    ) = Output.error("not_found", "no message $id in $geohash: relays don't store location chat, so it must have been heard with `geochat listen $geohash` in the last day")

    /**
     * Explicit `--relay URL[,URL…]` list wins (strictly validated — a bad entry
     * is a `bad_args` failure, like every other `--relay` in amy); bare
     * `wss://…` positionals are still accepted for back-compat. Otherwise the
     * closest relays from the (optionally refreshed) directory.
     */
    private suspend fun resolveRelays(
        args: Args,
        geohash: String,
    ): List<NormalizedRelayUrl> {
        // Read eagerly so `--relay X --no-fetch` doesn't trip rejectUnknown()
        // when the explicit-relay early return skips the directory branch.
        val noFetch = args.bool("no-fetch")
        val explicit = RawEventSupport.relayFlag(args).toList()
        val allExplicit = (explicit + args.positional.mapNotNull { if (it.startsWith("wss://") || it.startsWith("ws://")) RelayUrlNormalizer.normalizeOrNull(it) else null })
        if (allExplicit.isNotEmpty()) return allExplicit.distinct()

        val directory = GeoRelayDirectory()
        if (!noFetch) {
            val _ = runCatchingCancellable { GeoRelayCsvLoader { LocalOnly.httpClient() }.refresh(directory) }
        }
        return directory.closestRelays(geohash)
    }

    /**
     * The account's per-cell identities, as the app's `Account.geohashIdentity` holds them: derived
     * from the account key for a local key, from the device seed in [GeohashIdentityFileStore] for
     * a bunker. Its scope only runs the nickname save, which amy does through the store directly;
     * [close] cancels it when the command is done.
     */
    private class CellIdentities(
        ctx: Context,
        dataDir: DataDir,
    ) : AutoCloseable {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val state = GeohashChatIdentityState(ctx.signer, scope, GeohashIdentityFileStore.of(dataDir))

        override fun close() = scope.cancel()
    }

    /** A `--seed HEX` value (32 bytes), or null when malformed. */
    private fun parseSeed(hex: String): ByteArray? {
        if (hex.length != GeohashKeyDerivation.SEED_SIZE * 2 || !Hex.isHex(hex)) return null
        return hex.hexToByteArray()
    }

    private fun messageJson(event: GeohashChatEvent): Map<String, Any?> =
        mapOf(
            "event_id" to event.id,
            "author" to event.pubKey,
            "nickname" to event.nickname(),
            "teleported" to event.isTeleported(),
            "content" to event.content,
            "created_at" to event.createdAt,
            "reply_to" to event.tags.filter { it.size > 1 && it[0] == "e" }.map { it[1] },
            "pow" to PoWRankEvaluator.calculatePowRankOf(event.id),
        )

    private fun isGeohash(s: String): Boolean = s.isNotEmpty() && s.length <= 12 && s.all { it in GEOHASH_ALPHABET }

    private fun defaultThreads(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    private const val GEOHASH_ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"
}
