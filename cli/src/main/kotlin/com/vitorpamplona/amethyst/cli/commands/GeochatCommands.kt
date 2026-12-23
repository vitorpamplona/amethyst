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
import com.vitorpamplona.amethyst.commons.chats.geohashChat.mineGeohashChatPost
import com.vitorpamplona.amethyst.commons.chats.geohashChat.prepareGeohashChatPost
import com.vitorpamplona.amethyst.commons.chats.publicChannels.channelMessageTemplate
import com.vitorpamplona.amethyst.commons.model.GeohashChatIdentityState
import com.vitorpamplona.amethyst.commons.model.geohashChat.GeohashChatChannel
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelayCsvLoader
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelayDirectory
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashChatEvent
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashPresenceEvent
import com.vitorpamplona.quartz.experimental.bitchat.identity.GeohashKeyDerivation
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip13Pow.miner.PoWRankEvaluator
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import java.util.concurrent.CopyOnWriteArrayList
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
        |          [--no-fetch]                         (default --seconds 30, --limit 50)
        |  geochat send GEOHASH MESSAGE [--nick NAME]  post as the app does: your per-cell identity
        |          [--teleport] [--as-self]             (or your account with --as-self), 8-bit PoW
        |          [--reply-to ID] [--pow BITS]         (--pow, default 8) for at most --pow-timeout
        |          [--pow-timeout SECS] [--seed HEX]    (default 2s); --seed signs with that seed's
        |          [--relay URL[,URL…]] [--no-fetch]    cell key instead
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
            "geochat <listen|send|keys|nick> …",
            mapOf(
                "listen" to { rest -> listen(dataDir, rest) },
                "send" to { rest -> send(dataDir, rest) },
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
        val relays = resolveRelays(args, geohash)
        args.rejectUnknown()
        if (relays.isEmpty()) return Output.error("no_relays", "no relays for geohash $geohash (directory empty / bad --relay)")

        val since = TimeUtils.now() - seconds.coerceAtLeast(1)
        val filter = Filter(kinds = listOf(GeohashChatEvent.KIND, GeohashPresenceEvent.KIND), tags = mapOf("g" to listOf(geohash)), since = since, limit = limit)

        val collected = CopyOnWriteArrayList<Event>()
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val subId = newSubId()
            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        if (event.verify()) collected.add(event)
                    }
                }
            try {
                ctx.client.subscribe(subId, relays.associateWith { listOf(filter) }, listener)
                delay(seconds * 1000)
            } finally {
                ctx.client.unsubscribe(subId)
            }
        }

        // Dedup by id (the same event can arrive from several relays).
        val unique = collected.associateBy { it.id }.values
        val messages =
            unique
                .filterIsInstance<GeohashChatEvent>()
                .sortedBy { it.createdAt }
                .map { messageJson(it) }
        val presentPubkeys = unique.filter { it.kind == GeohashChatEvent.KIND || it.kind == GeohashPresenceEvent.KIND }.map { it.pubKey }.toSet()

        Output.emit(
            mapOf(
                "geohash" to geohash,
                "relays" to relays.map { it.url },
                "listened_seconds" to seconds,
                "participants" to presentPubkeys.size,
                "message_count" to messages.size,
                "messages" to messages,
            ),
        )
        return 0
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
        val args = Args(rest)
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

        val relays = resolveRelays(args, geohash)
        if (relays.isEmpty()) return Output.error("no_relays", "no relays for geohash $geohash (directory empty / bad --relay)")
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            if (ctx.anonymous && asSelf) return Output.error("no_account", "--as-self needs an account (amy login)")
            (if (ctx.anonymous) null else CellIdentities(ctx, dataDir)).use { identities ->
                val identity = identities?.state
                val channel = GeohashChatChannel(geohash)
                val notes = OneShotNoteCache(NoteSupport.access(ctx))
                val reply = replyId?.let { notes.cache.getNoteIfExists(it) ?: ChatSupport.findInChannel(ctx, notes, it, relays.toSet(), 8_000) }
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
            "pow" to PoWRankEvaluator.calculatePowRankOf(event.id),
        )

    private fun isGeohash(s: String): Boolean = s.isNotEmpty() && s.length <= 12 && s.all { it in GEOHASH_ALPHABET }

    private fun defaultThreads(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    private const val GEOHASH_ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"
}
