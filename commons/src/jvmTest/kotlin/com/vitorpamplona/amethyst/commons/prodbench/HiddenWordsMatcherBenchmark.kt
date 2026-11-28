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
package com.vitorpamplona.amethyst.commons.prodbench

import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip01Core.UserMetadataCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenWordsMatcher
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.anyHashTag
import com.vitorpamplona.quartz.nip10Notes.BaseThreadedEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.utils.DualCase
import com.vitorpamplona.quartz.utils.containsAny
import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the hidden-words matcher costs as the number of words grows, on every path it runs:
 * a feed page through [Note.isHiddenFor], decrypted DMs (the scan `Account.isDecryptedContentHidden`
 * runs), user search (the profile check `CacheSearch.findUsersStartingWith` runs on each
 * candidate) and building the matcher, once per change of the words. It also splits a note's
 * cost between its content, its hashtags and its author's profile.
 *
 * Why: subscribed mute sets let an account apply up to 5,000 words on top of its own. The linear
 * matcher scanned every note that is not hidden once per word, in its content, its hashtags and
 * every field of its author's profile. This measures both matchers at 0, 20 (a typical list of
 * the account's own words), 100, 1,000, 2,500 and 5,000 words, so the two limits in
 * `MuteSetWordRules` rest on numbers.
 *
 * Every path goes through a [Matcher], and every row is printed once per entry of [MATCHERS].
 * [Linear] is the scan production used to run, kept self-contained so the "before" numbers can be
 * taken again; [MultiPattern] is production's [HiddenWordsMatcher]. The same corpus, guards and
 * rows give the before and the after side by side.
 *
 * The normal test run only checks the corpus and takes one short sample, in well under a second.
 * The full measurement takes several minutes and runs when the environment says so:
 *
 * ```
 * HIDDEN_WORDS_BENCH=full ./gradlew :commons:jvmTest --tests "*HiddenWordsMatcherBenchmark*" --rerun
 * ```
 *
 * `--rerun`: Gradle does not count the environment as an input, so after a normal run it would
 * otherwise skip the test task as up to date.
 *
 * Deterministic (fixed seeds) and offline. Prints the median and the range over the repeats;
 * asserts only on the corpus (what must match does, what must not does not), never on time.
 */
class HiddenWordsMatcherBenchmark {
    /** A way to match hidden words, built once per change of the words, as `HiddenUsersState` builds its terms. */
    interface Matcher {
        val name: String

        fun build(
            ownWords: Set<String>,
            listWords: Set<String>,
        ): Built
    }

    /** A [Matcher] built for one set of words: the checks each path runs. */
    interface Built {
        /** What a feed runs for each note. */
        fun hides(note: Note): Boolean

        /** A text field: a note's content, a hashtag, a decrypted DM. */
        fun matches(text: String): Boolean

        /** Every field of a profile, scanned: what a profile costs the first time it is checked. */
        fun matches(profile: UserMetadataCache): Boolean

        /** What user search runs on a candidate's profile: [matches], or a result remembered from an earlier check. */
        fun searchHides(profile: UserMetadataCache): Boolean = matches(profile)
    }

    /**
     * The scan production ran before the multi-pattern matcher, written out here so the "before"
     * numbers stay reproducible: [HiddenUsersState.matcherTerms], then one `containsAny` per word
     * in each place a word hides a note. [hides] runs production's other checks (hidden users,
     * muted threads, sensitive content) with no words, then the word scan; the corpus has no
     * reposts, so the repost target's words are not followed.
     */
    object Linear : Matcher {
        override val name = "linear"

        override fun build(
            ownWords: Set<String>,
            listWords: Set<String>,
        ): Built {
            val terms = HiddenUsersState.matcherTerms(ownWords, listWords)
            return object : Built {
                override fun hides(note: Note) = note.isHiddenFor(LiveHiddenUsers.EMPTY) || (terms.isNotEmpty() && wordIn(note, terms))

                // Like `Account.isDecryptedContentHidden`: no words, no scan (`containsAny` of an empty list is true).
                override fun matches(text: String) = terms.isNotEmpty() && text.containsAny(terms)

                override fun matches(profile: UserMetadataCache) =
                    terms.isNotEmpty() && profile.flow.value
                        ?.info
                        ?.anyPropertyContains(terms) == true
            }
        }

        private fun wordIn(
            note: Note,
            terms: List<DualCase>,
        ): Boolean {
            val event = note.event ?: return false
            return (event is BaseThreadedEvent && event.content.containsAny(terms)) ||
                (event is CommentEvent && event.isScoped { it.containsAny(terms) }) ||
                event.anyHashTag { it.containsAny(terms) } ||
                note.author
                    ?.metadataOrNull()
                    ?.flow
                    ?.value
                    ?.info
                    ?.anyPropertyContains(terms) == true
        }
    }

    /**
     * Production's: [HiddenWordsMatcher], one pass over each text whatever the number of words,
     * through [Note.isHiddenFor], with each author's profile result remembered per profile version.
     */
    object MultiPattern : Matcher {
        override val name = "multi"

        override fun build(
            ownWords: Set<String>,
            listWords: Set<String>,
        ): Built {
            val matcher = HiddenWordsMatcher.of(ownWords, listWords)
            val choices =
                LiveHiddenUsers(
                    showSensitiveContent = null,
                    hiddenWordsMatcher = matcher,
                    hiddenUsersHashCodes = emptySet(),
                    spammersHashCodes = emptySet(),
                )
            return object : Built {
                override fun hides(note: Note) = note.isHiddenFor(choices)

                override fun matches(text: String) = !matcher.isEmpty && matcher.matches(text)

                override fun matches(profile: UserMetadataCache) =
                    !matcher.isEmpty && profile.flow.value
                        ?.info
                        ?.let { matcher.matches(it) } == true

                override fun searchHides(profile: UserMetadataCache) = profile.anyPropertyContains(matcher)
            }
        }
    }

    companion object {
        private val FULL = System.getenv("HIDDEN_WORDS_BENCH") == "full"

        /** The matchers every row is printed for. */
        val MATCHERS: List<Matcher> = listOf(Linear, MultiPattern)

        val SIZES = listOf(0, 20, 100, 1_000, 2_500, 5_000)
        const val PAGE = 50
        const val AUTHORS_PER_PAGE = 20
        const val DM_BATCH = 200
        const val SEARCH_CANDIDATES = 300

        /** The account's own words in every measured set; the rest come from subscribed lists. */
        const val OWN_WORDS = 100

        /** The one size the normal test run samples. */
        const val QUICK_SIZE = 100

        private val REPEATS = if (FULL) 21 else 3
        private val WARMUP_NS = if (FULL) 300_000_000L else 0L
        private val WARMUP_MIN = if (FULL) 5 else 1

        /** Spam vocabulary for the words. None is a substring of the ordinary text below. */
        private val ROOTS =
            listOf(
                "airdrop",
                "giveaway",
                "presale",
                "whitelist",
                "jackpot",
                "casino",
                "betting",
                "forex",
                "signalz",
                "pumpgroup",
                "moonshot",
                "bonuscode",
                "promocode",
                "referral",
                "cashback",
                "cloudmining",
                "staking",
                "highyield",
                "recovery",
                "hackers",
                "refund",
                "lottery",
                "prizedraw",
                "winner",
                "escort",
                "viagra",
                "payday",
                "creditfix",
                "investor",
                "profits",
                "tradebot",
                "binaryopt",
                "tokensale",
                "freemint",
                "drainer",
                "seedphrase",
                "unlockkey",
                "verifynow",
                "helpdesk",
                "telegram",
                "whatsapp",
                "onlyfans",
                "followers",
                "buylikes",
                "growthhack",
                "getrich",
                "millionaire",
                "guaranteed",
                "doubler",
                "tripled",
                "usdtgift",
                "memecoin",
                "rugpull",
                "exclusive",
                "limitedtime",
                "wireprize",
                "walletsync",
                "metamask",
                "ledgerfix",
                "coinbase",
            )
        private val TLDS = listOf("example", "xyz", "top", "click", "live", "io", "site", "online")
        private val VERBS = listOf("double", "claim", "unlock", "recover", "triple", "multiply", "withdraw", "verify")
        private val NOUNS = listOf("sats", "bitcoin", "wallet", "bonus", "tokens", "reward", "airdrop", "profits")

        /** Ordinary posts. The guards below check no generated word occurs in them. */
        private val SENTENCES =
            listOf(
                "gm nostr, the coffee is ready and the relays are fast today.",
                "Just zapped a great long read about self custody and lightning channels.",
                "Walked the dog by the river this morning, the light was beautiful.",
                "Anyone else running their own relay at home? Mine sits on a tiny box under the desk.",
                "Reading a book on the history of money and it is changing how I think about saving.",
                "The new client update made the feed feel so much smoother on my old phone.",
                "Photography tip: shoot in the blue hour and keep the shutter steady.",
                "Spent the weekend fixing the bike and finally rode it to the market.",
                "Hot take: the best notes are the short ones that make you smile.",
                "Thanks to everyone who came to the meetup last night, see you next month.",
                "My kid asked why the sky is blue and now we are both reading about light.",
                "Baked bread again. The crust came out perfect this time.",
                "Working on a small open source tool to back up notes to a local folder.",
                "Rain all day here, a good excuse to stay in and write.",
                "Music recommendation for the evening: some slow jazz and a cup of tea.",
                "Learning to sail is harder than it looks but the view is worth it.",
            )
        private val HASHTAGS = listOf("nostr", "bitcoin", "coffee", "photography", "art", "music", "grownostr", "plebchain")

        private val machine =
            "${System.getProperty("os.name")} ${System.getProperty("os.arch")}, " +
                "${Runtime.getRuntime().availableProcessors()} cores, " +
                "${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}"

        @Volatile private var blackhole = 0
    }

    // --- Corpus ---

    /** [count] distinct lowercase words shaped like real hidden words: single words, domains, phrases. */
    private fun words(count: Int): List<String> {
        val rnd = Random(20261128L)
        val out = LinkedHashSet<String>(count)
        while (out.size < count) {
            val a = ROOTS[rnd.nextInt(ROOTS.size)]
            val b = ROOTS[rnd.nextInt(ROOTS.size)]
            val word =
                when (rnd.nextInt(10)) {
                    0, 1 -> a + rnd.nextInt(10, 1000)
                    2, 3 -> a + b
                    4, 5, 6 -> "$a-$b.${TLDS[rnd.nextInt(TLDS.size)]}"
                    7 -> "dm me to ${VERBS[rnd.nextInt(VERBS.size)]} your ${NOUNS[rnd.nextInt(NOUNS.size)]}"
                    8 -> "${VERBS[rnd.nextInt(VERBS.size)]} your $a ${NOUNS[rnd.nextInt(NOUNS.size)]} now"
                    else -> "free $a for ${NOUNS[rnd.nextInt(NOUNS.size)]}"
                }
            out.add(word)
        }
        return out.toList()
    }

    /** [size] words split as an account holds them: up to [OWN_WORDS] of its own, the rest from subscribed lists. */
    private class WordSet(
        val all: List<String>,
    ) {
        val own = all.take(OWN_WORDS).toSet()
        val list = all.drop(own.size).toSet()

        fun build(matcher: Matcher) = matcher.build(own, list)
    }

    private fun wordSet(size: Int) = WordSet(words(size))

    /** Ordinary text of about [length] characters. */
    private fun prose(
        rnd: Random,
        length: Int,
    ): String {
        val sb = StringBuilder(length + 120)
        while (sb.length < length) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(SENTENCES[rnd.nextInt(SENTENCES.size)])
        }
        return sb.toString()
    }

    enum class NoteLength(
        val chars: Int,
    ) {
        SHORT(140),
        LONG(1_500),
    }

    enum class Profile {
        /** No kind 0 seen yet: `metadataOrNull()` is null and the profile costs nothing. */
        EMPTY,

        /** Every field set, an about of about 200 characters. */
        TYPICAL,

        /** Every field set, an about of about 2,000 characters. */
        LONG_ABOUT,
    }

    private fun hex(rnd: Random) = rnd.nextBytes(32).toHexKey()

    /** A user as `LocalCache` holds one after its kind 0, built the way the hiding tests' `userWithAbout` builds one. */
    private fun author(
        rnd: Random,
        profile: Profile,
    ): User {
        val pubKey = hex(rnd)
        val user = User(pubKey) { Note(it.toValue()) }
        if (profile == Profile.EMPTY) return user
        val handle = "pleb" + rnd.nextInt(100_000)
        val info =
            UserMetadata().apply {
                name = handle
                displayName = "Pleb ${rnd.nextInt(1000)}"
                picture = "https://image.nostr.build/${hex(rnd)}.jpg"
                banner = "https://image.nostr.build/${hex(rnd)}.png"
                about = prose(rnd, if (profile == Profile.LONG_ABOUT) 2_000 else 200)
                nip05 = "$handle@nostrplebs.com"
                lud16 = "$handle@getalby.com"
                website = "https://$handle.blog"
            }
        user.updateUserInfo(info, MetadataEvent("meta-$pubKey", pubKey, 0L, emptyArray(), "{}", "sig"))
        return user
    }

    /**
     * A feed page of [PAGE] notes by [AUTHORS_PER_PAGE] authors. The first [hits] carry one of
     * [words], picked at random so the hit sits anywhere in the word list, at a random place in
     * the content.
     */
    private fun page(
        length: NoteLength,
        profile: Profile,
        words: List<String>,
        hits: Int,
        seed: Long,
    ): List<Note> {
        val rnd = Random(seed)
        val authors = List(AUTHORS_PER_PAGE) { author(rnd, profile) }
        return List(PAGE) { i ->
            var content = prose(rnd, length.chars)
            if (i < hits) {
                val at = rnd.nextInt(content.length)
                content = content.substring(0, at) + " " + words[rnd.nextInt(words.size)] + " " + content.substring(at)
            }
            val tags = Array(rnd.nextInt(4)) { arrayOf("t", HASHTAGS[rnd.nextInt(HASHTAGS.size)]) }
            val author = authors[i % AUTHORS_PER_PAGE]
            val id = hex(rnd)
            Note(id).also {
                it.event = TextNoteEvent(id, author.pubkeyHex, 1_700_000_000L + i, tags, content, "sig")
                it.author = author
            }
        }
    }

    // --- Timing ---

    class Stats(
        val median: Double,
        val min: Double,
        val max: Double,
    )

    /** Runs [work] [times] times and keeps the results alive, with one write to [blackhole]. */
    private inline fun batch(
        times: Int,
        work: () -> Int,
    ) {
        var acc = 0
        repeat(times) { acc += work() }
        blackhole += acc
    }

    /** How many calls of [work] last about a millisecond, at its current speed. */
    private fun callsPerMillisecond(work: () -> Int): Int {
        var inner = 1
        while (inner < (1 shl 20)) {
            val t0 = System.nanoTime()
            batch(inner, work)
            if (System.nanoTime() - t0 >= 1_000_000) break
            inner *= 2
        }
        return inner
    }

    /**
     * Nanoseconds per call of [work], over [REPEATS] samples after a warm-up. A sample runs [work]
     * often enough to last about a millisecond, counted again after the warm-up so the compiled
     * code sets it, and the fastest paths are not lost in the clock.
     *
     * Not `inline`: [work] stays an opaque call, so the JIT cannot hoist it out of the loop.
     */
    private fun measure(work: () -> Int): Stats {
        val warmUntil = System.nanoTime() + WARMUP_NS
        var warmed = 0
        while (warmed < WARMUP_MIN || System.nanoTime() < warmUntil) {
            batch(callsPerMillisecond(work), work)
            warmed++
        }
        val inner = callsPerMillisecond(work)
        val samples =
            DoubleArray(REPEATS) {
                val t0 = System.nanoTime()
                batch(inner, work)
                (System.nanoTime() - t0).toDouble() / inner
            }
        samples.sort()
        return Stats(samples[samples.size / 2], samples.first(), samples.last())
    }

    /** [stats] divided by [per] and then by [unit], as `median [min-max]`. */
    private fun spread(
        stats: Stats,
        per: Int,
        unit: Double,
        decimals: Int,
    ) = "%.${decimals}f [%.${decimals}f-%.${decimals}f]".format(Locale.ROOT, stats.median / per / unit, stats.min / per / unit, stats.max / per / unit)

    /** One row: per item in µs and per batch in ms, each as median [min-max]. */
    private fun row(
        matcher: Matcher,
        label: String,
        perBatch: Stats,
        items: Int,
        extra: String = "",
    ) = println(
        "%-8s %-46s per item %24s µs   per %d %26s ms%s".format(
            Locale.ROOT,
            matcher.name,
            label,
            spread(perBatch, items, 1_000.0, 2),
            items,
            spread(perBatch, 1, 1_000_000.0, 3),
            extra,
        ),
    )

    private fun hiddenCount(
        notes: List<Note>,
        built: Built,
    ) = notes.count { built.hides(it) }

    /** The sizes a test measures: all of them in the full run, one otherwise; [withZero] keeps the no-words row. */
    private fun sizes(withZero: Boolean = true) =
        when {
            !FULL -> listOf(QUICK_SIZE)
            withZero -> SIZES
            else -> SIZES.filter { it > 0 }
        }

    /** A clean page for every (length, profile): it depends on neither the words nor the matcher, so it is built once. */
    private fun cleanPages(
        lengths: List<NoteLength>,
        profiles: List<Profile>,
        seed: Long,
    ) = lengths.flatMap { length -> profiles.map { profile -> Triple(length, profile, page(length, profile, emptyList(), hits = 0, seed = seed)) } }

    // --- Guards: a benchmark that hides the wrong notes measures nothing ---

    @Test
    fun corpusMatchesOnlyWhereItShould() {
        val words = wordSet(if (FULL) SIZES.last() else QUICK_SIZE)
        val clean = cleanPages(NoteLength.entries, Profile.entries, seed = 1)
        val withWords = NoteLength.entries.flatMap { length -> Profile.entries.map { profile -> page(length, profile, words.all, hits = 5, seed = 2) } }
        val rnd = Random(3)
        val dms = List(DM_BATCH) { prose(rnd, 120) }
        for (matcher in MATCHERS) {
            val built = words.build(matcher)
            for ((length, profile, notes) in clean) {
                assertEquals(0, hiddenCount(notes, built), "${matcher.name}: clean $length/$profile notes must not be hidden")
            }
            for (notes in withWords) {
                assertEquals(5, hiddenCount(notes, built), "${matcher.name}: each note with a word must be hidden")
            }
            assertEquals(0, dms.count { built.matches(it) }, "${matcher.name}: clean DMs must not match")
            assertEquals(DM_BATCH, dms.count { built.matches(it + " " + words.all.last()) }, "${matcher.name}: DMs with a word must match")
        }
    }

    // --- Measurements ---

    @Test
    fun feedPages() {
        println("\n=== Hidden words: feed page of $PAGE notes through Note.isHiddenFor ($machine) ===")
        val pages =
            cleanPages(
                if (FULL) NoteLength.entries else listOf(NoteLength.SHORT),
                if (FULL) Profile.entries else listOf(Profile.TYPICAL),
                seed = 10,
            )
        for (size in sizes()) {
            val words = wordSet(size)
            for (matcher in MATCHERS) {
                val built = words.build(matcher)
                for ((length, profile, notes) in pages) {
                    row(matcher, "no match  words=$size note=$length profile=$profile", measure { hiddenCount(notes, built) }, PAGE)
                }
            }
        }
    }

    /**
     * A page the first time it is filtered for these words: each of its [AUTHORS_PER_PAGE] authors'
     * profiles is scanned once, and their other notes on the page reuse the result. The rows of
     * [feedPages] are a refilter, where every profile's result is already remembered. Two matchers
     * built from the same words take turns, so each page starts with none of its own results
     * remembered. A matcher that remembers nothing costs the same in both.
     */
    @Test
    fun feedPagesFirstPass() {
        println("\n=== Hidden words: feed page of $PAGE notes by $AUTHORS_PER_PAGE authors, the first pass for these words ===")
        val pages =
            if (FULL) {
                listOf(NoteLength.SHORT to Profile.TYPICAL, NoteLength.LONG to Profile.TYPICAL, NoteLength.SHORT to Profile.LONG_ABOUT)
            } else {
                listOf(NoteLength.SHORT to Profile.TYPICAL)
            }.map { (length, profile) -> Triple(length, profile, page(length, profile, emptyList(), hits = 0, seed = 10)) }
        for (size in sizes(withZero = false)) {
            val words = wordSet(size)
            for (matcher in MATCHERS) {
                val turns = arrayOf(words.build(matcher), words.build(matcher))
                var turn = 0
                for ((length, profile, notes) in pages) {
                    row(matcher, "1st pass  words=$size note=$length profile=$profile", measure { hiddenCount(notes, turns[turn++ and 1]) }, PAGE)
                }
            }
        }
    }

    @Test
    fun feedPagesWithHits() {
        if (!FULL) return
        println("\n=== Hidden words: feed page with 5 of $PAGE notes hidden by a word in the content ===")
        for (size in sizes(withZero = false)) {
            val words = wordSet(size)
            for (length in NoteLength.entries) {
                val notes = page(length, Profile.TYPICAL, words.all, hits = 5, seed = 20)
                for (matcher in MATCHERS) {
                    val built = words.build(matcher)
                    row(matcher, "10% hit  words=$size note=$length profile=TYPICAL", measure { hiddenCount(notes, built) }, PAGE, "   hidden=${hiddenCount(notes, built)}")
                }
            }
        }
    }

    /**
     * A clean note's cost in its three parts, scanned on their own: the content, the hashtags and
     * the author's profile. For the linear matcher their sum is close to the whole `isHiddenFor`,
     * which adds only set lookups before them. A matcher that remembers each profile's result pays
     * the profile part once per author and profile version, not once per note, so its whole is
     * close to the content and the hashtags alone.
     */
    @Test
    fun costSplitPerNote() {
        if (!FULL) return
        println("\n=== Hidden words: where a clean note's cost goes (page of $PAGE, each part on its own) ===")
        val pages =
            listOf(NoteLength.SHORT to Profile.TYPICAL, NoteLength.LONG to Profile.TYPICAL, NoteLength.SHORT to Profile.LONG_ABOUT).map { (length, profile) ->
                Triple(length, profile, page(length, profile, emptyList(), hits = 0, seed = 10))
            }
        for (size in listOf(20, 100, 1_000, 5_000)) {
            val words = wordSet(size)
            for (matcher in MATCHERS) {
                val built = words.build(matcher)
                for ((length, profile, notes) in pages) {
                    val events = notes.map { checkNotNull(it.event) { "a page note has no event" } }
                    val profiles = notes.map { checkNotNull(it.author?.metadataOrNull()) { "a $profile author has no profile" } }
                    val shape = "words=$size note=$length profile=$profile"
                    row(matcher, "whole     $shape", measure { hiddenCount(notes, built) }, PAGE)
                    row(matcher, "content   $shape", measure { events.count { built.matches(it.content) } }, PAGE)
                    row(matcher, "hashtags  $shape", measure { events.count { event -> event.anyHashTag { built.matches(it) } } }, PAGE)
                    row(matcher, "profile   $shape", measure { profiles.count { built.matches(it) } }, PAGE)
                }
            }
        }
    }

    @Test
    fun decryptedDms() {
        println("\n=== Hidden words: $DM_BATCH decrypted DMs (the scan Account.isDecryptedContentHidden runs) ===")
        val rnd = Random(30)
        // Most DMs are a line or two; some are long.
        val dms = List(DM_BATCH) { prose(rnd, if (it % 10 < 7) 100 else 500) }
        for (size in sizes()) {
            val words = wordSet(size)
            for (matcher in MATCHERS) {
                val built = words.build(matcher)
                row(matcher, "no match  words=$size", measure { dms.count { built.matches(it) } }, DM_BATCH)
            }
        }
    }

    @Test
    fun userSearch() {
        println("\n=== Hidden words: user search, the hidden-word check on $SEARCH_CANDIDATES candidates (CacheSearch) ===")
        val rnd = Random(40)
        val candidates = List(SEARCH_CANDIDATES) { checkNotNull(author(rnd, Profile.TYPICAL).metadataOrNull()) { "a typical author has no profile" } }
        for (size in sizes()) {
            val words = wordSet(size)
            for (matcher in MATCHERS) {
                val built = words.build(matcher)
                row(matcher, "no match  words=$size", measure { candidates.count { built.matches(it) } }, SEARCH_CANDIDATES)
                // The same candidates searched again (the next keystroke), with the words and the profiles unchanged.
                row(matcher, "again     words=$size", measure { candidates.count { built.searchHides(it) } }, SEARCH_CANDIDATES)
            }
        }
    }

    /**
     * The heap the production matcher holds at the largest size, measured as the difference
     * with and without it, against its terms alone (the list the linear scan held), over a few
     * copies kept alive at once. Approximate: it rests on `System.gc()`.
     */
    @Test
    fun matcherMemory() {
        if (!FULL) return
        println("\n=== Hidden words: heap held by the matcher ===")
        val copies = 10
        for (size in listOf(1_000, 5_000)) {
            val words = wordSet(size)
            val terms = heapPerCopy(copies) { HiddenUsersState.matcherTerms(words.own, words.list) }
            val matcher = heapPerCopy(copies) { HiddenWordsMatcher.of(words.own, words.list) }
            val nodes = HiddenWordsMatcher.of(words.own, words.list).nodeCount
            println(
                "%-8s words=%-5d terms only %8.0f KB   matcher with its terms %8.0f KB   automaton %8.0f KB   nodes %d".format(
                    Locale.ROOT,
                    MultiPattern.name,
                    size,
                    terms / 1024.0,
                    matcher / 1024.0,
                    (matcher - terms) / 1024.0,
                    nodes,
                ),
            )
        }
    }

    /** Bytes of heap one result of [build] holds, over [copies] kept alive at once. */
    private fun heapPerCopy(
        copies: Int,
        build: () -> Any,
    ): Double {
        val before = usedHeap()
        val kept = List(copies) { build() }
        val after = usedHeap()
        blackhole += kept.size
        return (after - before).toDouble() / copies
    }

    private fun usedHeap(): Long {
        val runtime = Runtime.getRuntime()
        repeat(3) {
            System.gc()
            Thread.sleep(50)
        }
        return runtime.totalMemory() - runtime.freeMemory()
    }

    @Test
    fun buildingTheMatcher() {
        println("\n=== Hidden words: building the matcher, once per change of the words ===")
        for (size in sizes(withZero = false)) {
            val words = wordSet(size)
            for (matcher in MATCHERS) {
                row(matcher, "build     words=$size", measure { words.build(matcher).hashCode() }, 1)
            }
        }
    }
}
