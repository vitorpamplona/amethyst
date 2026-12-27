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
import com.vitorpamplona.amethyst.commons.actions.notes.PostExtras
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip13Pow.signer.PoWNostrSigner
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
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
 * --expire WHEN              NIP-40 expiration: unix seconds, or a span (90s, 30m, 12h, 7d)
 * --geohash HASH             location (NIP-52 `g` tags, every prefix)
 * --zap-split USER[:W][,…]   NIP-57 zap splits; weight defaults to 1
 * --zapraiser SATS           NIP-57 zapraiser goal
 * --subject TEXT             NIP-14 subject
 * --emoji CODE=URL[,…]       NIP-30 custom emojis; only codes the text uses are tagged
 * --imeta 'URL k=v …'[|…]    NIP-92 attachments; only URLs the text carries are tagged
 * --poll-option TEXT[|…]     makes a NIP-88 poll (2+ options)
 * --poll-closes WHEN         when the poll closes, or `never` (default: one day, the composer's)
 * --poll-multi               multiple-choice poll
 * --poll-zap                 a zap poll (kind 6969) instead: people vote with sats
 * --poll-min N, --poll-max N the sats a vote takes; --poll-consensus PCT, the share that settles it
 * --attach FILE[|FILE]       upload and add files ([NoteAttachments])
 * --notify USER[,…]          also notify these people (`p` tags)
 * --no-notify                a reply notifies only whom the text names
 * --pow BITS [--pow-timeout SECS]   NIP-13 proof of work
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
    private val pollNeverCloses: Boolean,
    private val pollMulti: Boolean,
    private val zapPoll: ZapPoll?,
    private val notify: List<String>,
    private val noNotify: Boolean,
    val attachments: NoteAttachments,
    val pow: Pow?,
) {
    private class ZapPoll(
        val minSats: Long?,
        val maxSats: Long?,
        val consensus: Double?,
    )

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

    /** [emojiTags] plus the account's emoji packs, which are read only when [texts] use a code `--emoji` lacks. */
    suspend fun emojiResolver(
        ctx: Context,
        texts: List<String>,
    ): (String) -> List<EmojiUrlTag> {
        val missing = NoteDelivery.emojiCodes(texts) - emojis.mapTo(mutableSetOf()) { it.code }
        if (missing.isEmpty() || ctx.anonymous) return ::emojiTags
        val packs = ChatSupport.selectedEmojis(ctx, EMOJI_TIMEOUT_MS)
        return { text -> (emojiTags(text) + customEmojiTagsIn(text, packs)).distinctBy { it.code } }
    }

    /** Whom the post notifies besides the people its text names: [thread] (a reply's) unless `--no-notify`, plus `--notify`. */
    suspend fun audience(
        ctx: Context,
        notes: OneShotNoteCache,
        thread: List<User>?,
    ): List<User>? = (if (noNotify) emptyList() else thread.orEmpty()) + NoteDelivery.resolve(ctx, notes, notify)

    /** What an article, a comment or a message can carry of these flags. [message] is the final text, [imetas] what it kept. */
    suspend fun extras(
        ctx: Context,
        notes: OneShotNoteCache,
        message: String,
        uploaded: List<IMetaTag>,
    ): PostExtras {
        val options = applyTo(NotePostOptions(message, attachments = uploaded), ctx, notes)
        val urls = findURLs(message).toSet()
        return PostExtras(
            geohash = options.geohash,
            zapRaiser = options.zapRaiser,
            zapSplits = options.zapSplits,
            contentWarning = options.contentWarning,
            expiration = options.expiration,
            emojis = emojiResolver(ctx, listOf(message))(message),
            attachments = options.attachments.filter { it.url in urls },
        )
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
        val closesAt = if (pollNeverCloses) null else pollCloses ?: (TimeUtils.now() + TimeUtils.ONE_DAY)
        val poll =
            if (pollOptions.isEmpty()) {
                null
            } else if (zapPoll != null) {
                NotePoll.Zap(
                    options = pollOptions.mapIndexed { index, text -> NotePollOption(index.toString(), text) },
                    closesAt = closesAt,
                    minAmount = zapPoll.minSats,
                    maxAmount = zapPoll.maxSats,
                    consensusThreshold = zapPoll.consensus,
                )
            } else {
                NotePoll.Choice(
                    options = pollOptions.map { NotePollOption(RandomInstance.randomChars(6), it) },
                    closesAt = closesAt,
                    relays = ctx.outboxRelays().toList(),
                    type = if (pollMulti) PollType.MULTI_CHOICE else PollType.SINGLE_CHOICE,
                )
            }
        return base.copy(
            contentWarning = cw ?: base.contentWarning,
            expiration = expire ?: base.expiration,
            geohash = geohash ?: base.geohash,
            zapSplits = splits ?: base.zapSplits,
            zapRaiser = zapraiser ?: base.zapRaiser,
            subject = subject ?: base.subject,
            attachments = base.attachments + imetas,
            poll = poll ?: base.poll,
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
        private const val EMOJI_TIMEOUT_MS = 8_000L

        /** The flags of any post; [USAGE] adds the poll's. */
        const val POST_USAGE =
            "[--cw REASON] [--expire WHEN] [--geohash HASH] [--zap-split USER[:W],…] [--zapraiser SATS] " +
                "[--subject TEXT] [--emoji CODE=URL,…] [--imeta 'URL k=v'|…] [--notify USER,…] [--no-notify] " +
                NoteAttachments.USAGE + " [--pow BITS [--pow-timeout SECS]]"

        const val USAGE =
            POST_USAGE + " [--poll-option TEXT|… [--poll-closes WHEN|never] [--poll-multi | --poll-zap [--poll-min SATS] [--poll-max SATS] [--poll-consensus PCT]]]"

        /** Reads the flags from [args]; a malformed value is an IllegalArgumentException (bad_args). */
        fun parse(
            args: Args,
            allowPoll: Boolean = true,
            /** False for an article, which has no subject and notifies through its text alone. */
            forNote: Boolean = true,
        ): NotePostFlags {
            val cw = args.flag("cw")
            val expire = args.flag("expire")?.let { parseWhen(it, "--expire") }
            val geohash = args.flag("geohash")?.trim()
            if (geohash != null) require(geohash.isNotEmpty() && geohash.all { it in GEOHASH_ALPHABET }) { "--geohash must be a geohash (base32: 0-9, b-z without a, i, l, o)" }
            val splits =
                args
                    .flag("zap-split")
                    ?.split(',')
                    ?.map { entry ->
                        val raw = entry.trim()
                        val colon = raw.lastIndexOf(':')
                        // npubs have no ':'; a nip05 name@domain doesn't either.
                        if (colon > 0 && raw.substring(colon + 1).toDoubleOrNull() != null) {
                            val weight = raw.substring(colon + 1).toDouble()
                            require(weight > 0) { "--zap-split weights must be positive" }
                            raw.substring(0, colon) to weight
                        } else {
                            raw to 1.0
                        }
                    }.orEmpty()
            val zapraiser = args.flag("zapraiser")?.let { raw -> raw.toLongOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("--zapraiser expects a positive number of sats") }
            val subject = if (forNote) args.flag("subject")?.trim() else null
            val notify = if (forNote) NoteDelivery.userList(args, "notify") else emptyList()
            val noNotify = forNote && args.bool("no-notify")
            val emojis =
                args
                    .flag("emoji")
                    ?.split(',')
                    ?.map { entry ->
                        val eq = entry.indexOf('=')
                        require(eq > 0) { "--emoji expects CODE=URL" }
                        EmojiUrlTag(entry.substring(0, eq).trim().trim(':'), entry.substring(eq + 1).trim())
                    }.orEmpty()
            val imetas =
                args
                    .flag("imeta")
                    ?.split('|')
                    ?.map(::parseImeta)
                    .orEmpty()
            val pollOptions =
                if (allowPoll) {
                    args
                        .flag("poll-option")
                        ?.split('|')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
                } else {
                    emptyList()
                }
            val pollClosesRaw = if (allowPoll) args.flag("poll-closes")?.trim() else null
            val pollNeverCloses = pollClosesRaw.equals("never", ignoreCase = true)
            val pollCloses = pollClosesRaw?.takeIf { !pollNeverCloses }?.let { parseWhen(it, "--poll-closes") }
            val pollMulti = allowPoll && args.bool("poll-multi")
            val zapPoll = if (allowPoll) parseZapPoll(args) else null
            if (pollOptions.isNotEmpty()) require(pollOptions.size >= 2) { "a poll needs at least two --poll-option values (separate them with |)" }
            require(pollOptions.map { it.lowercase() }.distinct().size == pollOptions.size) { "poll options must differ" }
            require(pollOptions.isNotEmpty() || (pollClosesRaw == null && !pollMulti && zapPoll == null)) { "a poll needs --poll-option A|B" }
            require(zapPoll == null || !pollMulti) { "--poll-multi is for NIP-88 polls: in a zap poll anyone may vote for several options" }
            return NotePostFlags(cw, expire, geohash, splits, zapraiser, subject, emojis, imetas, pollOptions, pollCloses, pollNeverCloses, pollMulti, zapPoll, notify, noNotify, NoteAttachments.parse(args), parsePow(args))
        }

        private fun parseZapPoll(args: Args): ZapPoll? {
            fun sats(name: String) = args.flag(name)?.let { it.trim().toLongOrNull()?.takeIf { n -> n > 0 } ?: throw IllegalArgumentException("--$name takes a number of sats above 0") }

            val zap = args.bool("poll-zap")
            val minimum = sats("poll-min")
            val maximum = sats("poll-max")
            val consensus =
                args.flag("poll-consensus")?.let {
                    it
                        .trim()
                        .removeSuffix("%")
                        .toIntOrNull()
                        ?.takeIf { n -> n in 1..100 } ?: throw IllegalArgumentException("--poll-consensus takes a percentage, 1 to 100")
                }
            if (!zap) {
                require(minimum == null && maximum == null && consensus == null) { "--poll-min, --poll-max and --poll-consensus need --poll-zap" }
                return null
            }
            require(minimum == null || maximum == null || minimum <= maximum) { "--poll-min is above --poll-max" }
            return ZapPoll(minimum, maximum, consensus?.let { it / 100.0 })
        }

        /** `--pow BITS [--pow-timeout SECS]`. */
        fun parsePow(args: Args): Pow? {
            val raw = args.flag("pow")
            val timeout = args.flag("pow-timeout")?.let { it.toLongOrNull() ?: throw IllegalArgumentException("--pow-timeout expects seconds") }
            if (raw == null) return null
            val target = raw.toIntOrNull()
            require(target != null && target in 0..MAX_DIFFICULTY) { "--pow must be between 0 (not mined) and $MAX_DIFFICULTY leading zero bits" }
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
            val deadline = pow?.timeoutSec?.let { System.nanoTime() + it * 1_000_000_000L }
            val threads = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            System.err.println("mining $difficulty bits… ($threads threads)")
            // Mine under the client tag, never over it: the tag is part of the hashed id, so a tag
            // appended after mining (the account's signer adds it at sign time) voids the work.
            val tagged = signer as? NostrSignerWithClientTag
            val miner = PoWNostrSigner(signer.withoutClientTag(), difficulty, kinds, { deadline == null || System.nanoTime() < deadline }, threads, TimeUtils::now)
            return if (tagged == null) miner else NostrSignerWithClientTag(miner, tagged.clientTag, tagged.disabled)
        }

        private const val GEOHASH_ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"

        /** Unix seconds, or a span from now: `90s`, `30m`, `12h`, `7d`. */
        fun parseWhen(
            raw: String,
            flag: String,
        ): Long {
            val v = raw.trim()
            v.toLongOrNull()?.let { return it }
            val unit =
                when (v.lastOrNull()) {
                    's' -> 1L
                    'm' -> 60L
                    'h' -> 3600L
                    'd' -> 86400L
                    'w' -> 604800L
                    else -> throw IllegalArgumentException("$flag expects unix seconds or a span like 30m, 12h, 7d")
                }
            val n = v.dropLast(1).toLongOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("$flag expects unix seconds or a span like 30m, 12h, 7d")
            return TimeUtils.now() + n * unit
        }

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
