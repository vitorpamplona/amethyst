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
import com.vitorpamplona.amethyst.commons.actions.notes.NotePoll
import com.vitorpamplona.amethyst.commons.actions.notes.NotePollOption
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.actions.notes.PostExtras
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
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
 * --poll-closes WHEN         when the poll closes, or `never` (default: one day, the composer's)
 * --poll-multi               multiple-choice poll
 * --poll-zap                 a zap poll (kind 6969) instead: people vote with sats
 * --poll-min N, --poll-max N the sats a vote takes; --poll-consensus PCT, the share that settles it
 * --attach FILE[|FILE]       upload and add files ([NoteAttachments])
 * --no-notify                a reply notifies only whom the text names
 * --pow BITS [--pow-timeout SECS]   NIP-13 proof of work
 * --created-at WHEN          the time the note says it was written: unix seconds, a date, or a span back
 * --mention USER[,USER]      notify these people too (`p` tags), whether or not the text names them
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
    private val pollNeverCloses: Boolean,
    private val pollMulti: Boolean,
    private val zapPoll: ZapPoll?,
    private val noNotify: Boolean,
    val attachments: NoteAttachments,
    val pow: Pow?,
    val createdAt: Long?,
    private val mentions: List<String>,
    private val tags: List<Array<String>>,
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

    /** Whom the post notifies besides the people its text names: [thread] (a reply's) unless `--no-notify`, plus `--mention`. */
    suspend fun audience(
        ctx: Context,
        notes: OneShotNoteCache,
        thread: List<User>?,
    ): List<User>? = (if (noNotify) emptyList() else thread.orEmpty()) + NoteDelivery.resolve(ctx, notes, mentions)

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
        // Their relay lists too: the tag's hint, and the inbox the note is sent to.
        val people = NoteDelivery.resolve(ctx, notes, mentions)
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
    ): NostrSigner = powSigner(signer, pow, kind, kinds, keepCreatedAt = createdAt != null)

    /** [template] with `--tag` and `--created-at`, for an event the note builder doesn't make. */
    fun <T : Event> finish(template: EventTemplate<T>): EventTemplate<T> = NotePostBuilder.finish(template, NotePostOptions("", createdAt = createdAt, extraTags = tags))

    /**
     * The text of a post, from [given] or stdin: read it once every argument was checked, for it may
     * wait. With files attached it may be left out. [what] names it in errors.
     */
    fun textOf(
        given: TextArg,
        what: String,
    ): String {
        val text = if (attachments.isEmpty()) given.orStdin(what) else given.orNull().orEmpty()
        if (text.isBlank() && attachments.isEmpty()) throw BadArgs("$what must not be blank")
        return text
    }

    companion object {
        private const val MAX_DIFFICULTY = 64
        private const val EMOJI_TIMEOUT_MS = 8_000L

        /** The flags of any post; [USAGE] adds the poll's. */
        const val POST_USAGE =
            "[--cw REASON] [--expire WHEN] [--geohash HASH] [--zap-split USER[:W],…] [--zapraiser SATS] " +
                "[--subject TEXT] [--emoji CODE=URL,…] [--imeta 'URL k=v'|…] [--mention USER,…] [--no-notify] " +
                "[--tag NAME=VALUE[;EXTRA]]… [--created-at WHEN] " + NoteAttachments.USAGE + " [--pow BITS [--pow-timeout SECS]]"

        const val USAGE =
            POST_USAGE + " [--poll-option TEXT|… [--poll-closes WHEN|never] [--poll-multi | --poll-zap [--poll-min SATS] [--poll-max SATS] [--poll-consensus PCT]]]"

        /** Reads the flags from [args]; a malformed value is an IllegalArgumentException (bad_args). */
        fun parse(
            args: Args,
            allowPoll: Boolean = true,
            /** False for an article, which has no subject and notifies through its text alone. */
            forNote: Boolean = true,
            /** False for a verb that sends without [NoteDelivery], which is what uploads `--attach` and hears `--no-notify`. */
            delivered: Boolean = true,
            /** False for a DM: it reaches its room alone, and its tags and time are the sender's to write. */
            retagged: Boolean = true,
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
            val subject = if (forNote) args.flag("subject")?.trim() else null
            val mentions = if (forNote && retagged) args.listFlag("mention") else emptyList()
            val noNotify = forNote && delivered && args.bool("no-notify")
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
            val pollNeverCloses = allowPoll && args.flag("poll-closes")?.trim().equals("never", ignoreCase = true)
            val pollCloses = if (allowPoll && !pollNeverCloses) args.futureFlag("poll-closes") else null
            val pollMulti = allowPoll && args.bool("poll-multi")
            val zapPoll = if (allowPoll) parseZapPoll(args) else null
            if (pollOptions.isNotEmpty()) require(pollOptions.size >= 2) { "a poll needs at least two --poll-option values (repeat the flag or separate them with |)" }
            require(pollOptions.map { it.lowercase() }.distinct().size == pollOptions.size) { "poll options must differ" }
            require(pollOptions.isNotEmpty() || (!pollNeverCloses && pollCloses == null && !pollMulti && zapPoll == null)) { "a poll needs --poll-option A|B" }
            require(zapPoll == null || !pollMulti) { "--poll-multi is for NIP-88 polls: in a zap poll anyone may vote for several options" }
            return NotePostFlags(
                cw = cw,
                expire = expire,
                geohash = geohash,
                zapSplits = splits,
                zapraiser = zapraiser,
                subject = subject,
                emojis = emojis,
                imetas = imetas,
                pollOptions = pollOptions,
                pollCloses = pollCloses,
                pollNeverCloses = pollNeverCloses,
                pollMulti = pollMulti,
                zapPoll = zapPoll,
                noNotify = noNotify,
                attachments = if (delivered) NoteAttachments.parse(args) else NoteAttachments.NONE,
                pow = parsePow(args),
                createdAt = if (retagged) args.timeFlag("created-at") else null,
                mentions = mentions,
                tags = if (retagged) args.flagAll("tag").map(::parseExtraTag) else emptyList(),
            )
        }

        private fun parseZapPoll(args: Args): ZapPoll? {
            val zap = args.bool("poll-zap")
            val minimum = args.longFlagOrNull("poll-min", min = 1)
            val maximum = args.longFlagOrNull("poll-max", min = 1)
            val percent = args.flag("poll-consensus")?.trim()?.removeSuffix("%")
            val consensus = percent?.let { it.toIntOrNull()?.takeIf { n -> n in 1..100 } ?: throw BadArgs("--poll-consensus takes a percentage, 1 to 100") }
            if (!zap) {
                require(minimum == null && maximum == null && consensus == null) { "--poll-min, --poll-max and --poll-consensus need --poll-zap" }
                return null
            }
            require(minimum == null || maximum == null || minimum <= maximum) { "--poll-min is above --poll-max" }
            return ZapPoll(minimum, maximum, consensus?.let { it / 100.0 })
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
            /** For an event dated by hand: mined against its own time instead of the current one. */
            keepCreatedAt: Boolean = false,
            settings: () -> Int? = { null },
        ): NostrSigner {
            val difficulty = PoWPolicy.difficultyFor(kind, pow?.target, settings) ?: return signer
            return mining(signer, difficulty, kinds, pow?.timeoutSec, if (keepCreatedAt) null else TimeUtils::now)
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
