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
import com.vitorpamplona.amethyst.commons.actions.notes.NotePoll
import com.vitorpamplona.amethyst.commons.actions.notes.NotePollOption
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip13Pow.signer.PoWNostrSigner
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip70ProtectedEvts.tags.ProtectedTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.math.round

/**
 * The composer's options as `notes post|reply|quote` flags, turned into commons'
 * [NotePostOptions] so `NotePostBuilder` writes the same tags the app's composer does.
 * Parsing only: what each option means is the builder's.
 *
 * ```
 * --cw REASON                content warning (NIP-36)
 * --expire WHEN              NIP-40 expiration: unix seconds, a date, or a span from now (30m, 12h, 7d)
 * --geohash HASH             location (NIP-52 `g` tags, every prefix)
 * --zap-split USER[:W][,…]   NIP-57 zap splits; weight defaults to 1
 * --zapraiser SATS           NIP-57 zapraiser goal
 * --subject TEXT             NIP-14 subject
 * --emoji CODE=URL[,…]       NIP-30 custom emojis; only codes the text uses are tagged
 * --imeta 'URL k=v …'[|…]    NIP-92 attachments; only URLs the text carries are tagged
 * --poll-option TEXT[|…]     makes a NIP-88 poll (2+ options)
 * --poll-closes WHEN         when the poll closes (default: one day, the composer's)
 * --poll-multi               multiple-choice poll
 * --pow BITS [--pow-timeout SECS]   NIP-13 proof of work
 * --created-at WHEN          the time the note says it was written: unix seconds, a date, or a span back
 * --mention USER[,USER]      notify these people too, whether or not the text names them
 * --tag NAME=VALUE[;EXTRA…]  an extra tag, repeatable; `--tag -` is NIP-70's protected mark
 * ```
 */
class NotePostFlags private constructor(
    private val cw: String?,
    private val expire: Long?,
    private val geohash: String?,
    private val zapSplits: List<Pair<String, Double>>,
    private val zapraiser: Long?,
    private val subject: String?,
    private val emojis: List<EmojiUrlTag>,
    private val imetas: List<IMetaTag>,
    private val pollOptions: List<String>,
    private val pollCloses: Long?,
    private val pollMulti: Boolean,
    val pow: Pow?,
    private val createdAt: Long?,
    private val mentions: List<String>,
    private val tags: List<Array<String>>,
) {
    class Pow(
        val target: Int,
        val timeoutSec: Long?,
    )

    /** The `--poll-option` texts, so their mentions can be loaded before building. */
    fun pollOptions(): List<String> = pollOptions

    /** Resolves `:code:`s against the `--emoji` list, the way the app resolves them against its packs. */
    fun emojiTags(message: String): List<EmojiUrlTag> {
        if (emojis.isEmpty()) return emptyList()
        val byCode = emojis.associateBy { it.code }
        return CustomEmoji.findAllEmojiCodes(message).distinct().mapNotNull { byCode[it] }
    }

    /** [base] with these flags applied. Zap-split users are resolved and their relay lists loaded into [notes] for the hint. */
    suspend fun applyTo(
        base: NotePostOptions,
        ctx: Context,
        notes: OneShotNoteCache,
    ): NotePostOptions {
        val splits =
            if (zapSplits.isEmpty()) {
                null
            } else {
                val resolved = zapSplits.map { (user, weight) -> ctx.requireUserHex(user) to weight }
                notes.addUsers(resolved.map { it.first }, fetchMissing = true)
                val total = resolved.sumOf { it.second }
                resolved.map { (hex, weight) ->
                    // The composer's SplitConversor: a share rounded to four places, the user's best hint.
                    ZapSplitSetup(hex, notes.user(hex).bestRelayHint(), round(weight / total * 10000) / 10000)
                }
            }
        val poll =
            if (pollOptions.isEmpty()) {
                null
            } else {
                NotePoll.Choice(
                    options = pollOptions.map { NotePollOption(RandomInstance.randomChars(6), it) },
                    closesAt = pollCloses ?: (TimeUtils.now() + TimeUtils.ONE_DAY),
                    relays = ctx.outboxRelays().toList(),
                    type = if (pollMulti) PollType.MULTI_CHOICE else PollType.SINGLE_CHOICE,
                )
            }
        val people =
            if (mentions.isEmpty()) {
                emptyList()
            } else {
                val keys = mentions.map { ctx.requireUserHex(it) }.distinct()
                // Their relay lists: the tag's hint, and the inbox the note is sent to.
                notes.addUsers(keys, fetchMissing = true)
                keys.map { notes.user(it) }
            }
        return base.copy(
            contentWarning = cw ?: base.contentWarning,
            expiration = expire ?: base.expiration,
            createdAt = createdAt ?: base.createdAt,
            geohash = geohash ?: base.geohash,
            zapSplits = splits ?: base.zapSplits,
            zapRaiser = zapraiser ?: base.zapRaiser,
            subject = subject ?: base.subject,
            attachments = base.attachments + imetas,
            poll = poll ?: base.poll,
            mentions = base.mentions + people,
            extraTags = base.extraTags + tags,
        )
    }

    /** [signer], mining [kinds] at `--pow` first (the app's PoW policy decides whether the kind may be mined). */
    fun signer(
        signer: NostrSigner,
        kind: Int,
        kinds: Set<Int> = setOf(kind),
    ): NostrSigner = powSigner(signer, pow, kind, kinds)

    companion object {
        private const val MAX_DIFFICULTY = 64

        const val USAGE =
            "[--cw REASON] [--expire WHEN] [--geohash HASH] [--zap-split USER[:W],…] [--zapraiser SATS] " +
                "[--subject TEXT] [--emoji CODE=URL,…] [--imeta 'URL k=v'|…] [--poll-option TEXT|…] " +
                "[--poll-closes WHEN] [--poll-multi] [--pow BITS [--pow-timeout SECS]] [--created-at WHEN] " +
                "[--mention USER[,USER]] [--tag NAME=VALUE[;EXTRA]]…"

        /** Reads the flags from [args]; a malformed value is an IllegalArgumentException (bad_args). */
        fun parse(
            args: Args,
            allowPoll: Boolean = true,
        ): NotePostFlags {
            val cw = args.flag("cw")
            val expire = args.futureFlag("expire")
            val geohash = args.flag("geohash")?.trim()
            if (geohash != null) require(geohash.isNotEmpty() && geohash.all { it in GEOHASH_ALPHABET }) { "--geohash must be a geohash (base32: 0-9, b-z without a, i, l, o)" }
            val splits =
                args
                    .listFlag("zap-split")
                    .map { raw ->
                        val colon = raw.lastIndexOf(':')
                        // npubs have no ':'; a nip05 name@domain doesn't either.
                        if (colon > 0 && raw.substring(colon + 1).toDoubleOrNull() != null) {
                            val weight = raw.substring(colon + 1).toDouble()
                            require(weight > 0) { "--zap-split weights must be positive" }
                            raw.substring(0, colon) to weight
                        } else {
                            raw to 1.0
                        }
                    }
            val zapraiser = args.longFlagOrNull("zapraiser", min = 1)
            val subject = args.flag("subject")?.trim()
            val emojis =
                args
                    .flagAll("emoji")
                    .flatMap { it.split(EMOJI_SEPARATOR) }
                    .map { entry ->
                        val eq = entry.indexOf('=')
                        require(eq > 0) { "--emoji expects CODE=URL" }
                        EmojiUrlTag(entry.substring(0, eq).trim().trim(':'), entry.substring(eq + 1).trim())
                    }
            val imetas =
                args
                    .flagAll("imeta")
                    .flatMap { it.split('|') }
                    .map(::parseImeta)
            val pollOptions =
                if (allowPoll) {
                    args
                        .flagAll("poll-option")
                        .flatMap { it.split('|') }
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                } else {
                    emptyList()
                }
            val pollCloses = if (allowPoll) args.futureFlag("poll-closes") else null
            val pollMulti = allowPoll && args.bool("poll-multi")
            if (pollOptions.isNotEmpty()) require(pollOptions.size >= 2) { "a poll needs at least two --poll-option values (repeat the flag or separate them with |)" }
            require(pollOptions.map { it.lowercase() }.distinct().size == pollOptions.size) { "poll options must differ" }
            return NotePostFlags(cw, expire, geohash, splits, zapraiser, subject, emojis, imetas, pollOptions, pollCloses, pollMulti, parsePow(args), args.timeFlag("created-at"), args.listFlag("mention"), args.flagAll("tag").map(::parseExtraTag))
        }

        /** `NAME=VALUE;EXTRA…`, or the bare `-` of NIP-70. */
        private fun parseExtraTag(raw: String): Array<String> = if (raw == ProtectedTag.TAG_NAME) ProtectedTag.assemble() else parseTag(raw)

        /** `--pow BITS [--pow-timeout SECS]`. */
        fun parsePow(args: Args): Pow? {
            val target = args.intFlagOrNull("pow")
            val timeout = args.longFlagOrNull("pow-timeout", min = 0)
            if (target == null) return null
            require(target in 0..MAX_DIFFICULTY) { "--pow must be between 0 (not mined) and $MAX_DIFFICULTY leading zero bits" }
            return Pow(target, timeout)
        }

        /**
         * [signer], wrapped to mine [kinds] at [pow] when the app's policy would mine [kind] at that
         * override ([PoWPolicy.difficultyFor]: never a hard-excluded kind), else at what [settings]
         * says (`Account.powDifficultyFor`, for the verbs that read the account's PoW settings; none
         * by default, so without `--pow` nothing is mined). A `--pow-timeout` that passes makes the
         * sign throw a CancellationException.
         */
        fun powSigner(
            signer: NostrSigner,
            pow: Pow?,
            kind: Int,
            kinds: Set<Int> = setOf(kind),
            settings: () -> Int? = { null },
        ): NostrSigner {
            val difficulty = PoWPolicy.difficultyFor(kind, pow?.target, settings) ?: return signer
            return mining(signer, difficulty, kinds, pow?.timeoutSec, TimeUtils::now)
        }

        /**
         * [signer], wrapped to mine at [pow] an event of any [kind]: `amy event` signs whatever it is
         * given, so no policy says what is worth mining. [keepCreatedAt] mines against the event's own
         * time instead of the current one.
         */
        fun rawPowSigner(
            signer: NostrSigner,
            pow: Pow,
            kind: Int,
            keepCreatedAt: Boolean,
        ): NostrSigner = if (pow.target == 0) signer else mining(signer, pow.target, setOf(kind), pow.timeoutSec, if (keepCreatedAt) null else TimeUtils::now)

        private fun mining(
            signer: NostrSigner,
            difficulty: Int,
            kinds: Set<Int>,
            timeoutSec: Long?,
            refreshCreatedAt: (() -> Long)?,
        ): NostrSigner {
            val deadline = timeoutSec?.let { System.nanoTime() + it * 1_000_000_000L }
            val threads = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            System.err.println("mining $difficulty bits… ($threads threads)")
            // Mine under the client tag, never over it: the tag is part of the hashed id, so a tag
            // appended after mining (the account's signer adds it at sign time) voids the work.
            val tagged = signer as? NostrSignerWithClientTag
            val miner = PoWNostrSigner(signer.withoutClientTag(), difficulty, kinds, { deadline == null || System.nanoTime() < deadline }, threads, refreshCreatedAt)
            return if (tagged == null) miner else NostrSignerWithClientTag(miner, tagged.clientTag, tagged.disabled)
        }

        /** The comma before the next `CODE=http…`: an emoji's URL may hold commas itself. */
        private val EMOJI_SEPARATOR = Regex(",(?=\\s*:?[\\w-]+:?=\\s*https?://)")

        private const val GEOHASH_ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"

        /** `URL k=v k=v`: the NIP-92 `imeta` of one attachment (`m`, `x`, `dim`, `alt`, `blurhash`…). */
        fun parseImeta(entry: String): IMetaTag {
            val parts = entry.trim().split(' ').filter { it.isNotEmpty() }
            require(parts.isNotEmpty()) { "--imeta expects 'URL k=v …'" }
            val props = mutableMapOf<String, List<String>>()
            parts.drop(1).forEach { kv ->
                val eq = kv.indexOf('=')
                require(eq > 0) { "--imeta properties are k=v, got '$kv'" }
                val key = kv.substring(0, eq)
                props[key] = props[key].orEmpty() + kv.substring(eq + 1)
            }
            return IMetaTag(parts[0], props)
        }
    }
}
