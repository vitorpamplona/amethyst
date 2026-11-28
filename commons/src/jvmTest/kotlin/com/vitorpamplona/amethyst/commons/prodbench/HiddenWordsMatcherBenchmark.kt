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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.utils.DualCase
import com.vitorpamplona.quartz.utils.containsAny
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the hidden-words matcher costs as the number of words grows, on every path it runs:
 * a feed page through [Note.isHiddenFor], decrypted DMs (the scan `Account.isDecryptedContentHidden`
 * runs), user search (the profile check `CacheSearch.findUsersStartingWith` runs on each
 * candidate) and building the terms ([HiddenUsersState.matcherTerms]).
 *
 * Why: subscribed mute sets let an account apply up to 5,000 words on top of its own, and the
 * matcher is linear: every note that is not hidden is scanned once per word in its content, its
 * hashtags and every field of its author's profile. This measures what that costs at 0, 100,
 * 1,000, 2,500 and 5,000 words, so the two limits in `MuteSetWordRules` rest on numbers.
 *
 * The normal test run only checks the corpus and takes one short sample, in well under a second.
 * The full measurement takes a few minutes and runs when the environment says so:
 *
 * ```
 * HIDDEN_WORDS_BENCH=full ./gradlew :commons:jvmTest --tests "*HiddenWordsMatcherBenchmark*"
 * ```
 *
 * Deterministic (fixed seeds) and offline. Prints the median and the range over the repeats;
 * asserts only on the corpus (what must match does, what must not does not), never on time.
 */
class HiddenWordsMatcherBenchmark {
    companion object {
        private val FULL = System.getenv("HIDDEN_WORDS_BENCH") == "full"

        val SIZES = listOf(0, 100, 1_000, 2_500, 5_000)
        const val PAGE = 50
        const val AUTHORS_PER_PAGE = 20
        const val DM_BATCH = 200
        const val SEARCH_CANDIDATES = 300

        /** The account's own words in every measured set; the rest come from subscribed lists. */
        const val OWN_WORDS = 100

        private val REPEATS = if (FULL) 21 else 3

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
    private fun words(
        count: Int,
        seed: Long,
    ): List<String> {
        val rnd = Random(seed)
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

    /** The terms for [size] words, merged as `HiddenUsersState` merges them: own words first, then list words. */
    private fun terms(size: Int): List<DualCase> {
        val all = words(size, seed = 20261128L)
        val own = all.take(minOf(OWN_WORDS, size)).toSet()
        val list = all.drop(own.size).toSet()
        return HiddenUsersState.matcherTerms(own, list)
    }

    private fun choices(terms: List<DualCase>) =
        LiveHiddenUsers(
            showSensitiveContent = null,
            hiddenWordsCase = terms,
            hiddenUsersHashCodes = emptySet(),
            spammersHashCodes = emptySet(),
        )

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

    private fun hex(
        rnd: Random,
        bytes: Int = 32,
    ) = rnd.nextBytes(bytes).toHexKey()

    /** A user as `LocalCache` holds one after its kind 0, the same way the hiding tests' `userWithAbout` builds it. */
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
     * A feed page of [PAGE] notes by [AUTHORS_PER_PAGE] authors. [hits] of them carry one of
     * [terms], picked at random so the hit sits anywhere in the term list, at a random place in
     * the content.
     */
    private fun page(
        length: NoteLength,
        profile: Profile,
        terms: List<DualCase>,
        hits: Int,
        seed: Long,
    ): List<Note> {
        val rnd = Random(seed)
        val authors = List(AUTHORS_PER_PAGE) { author(rnd, profile) }
        return List(PAGE) { i ->
            var content = prose(rnd, length.chars)
            if (i < hits) {
                val at = rnd.nextInt(content.length)
                content = content.substring(0, at) + " " + terms[rnd.nextInt(terms.size)].lowercase + " " + content.substring(at)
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

    /**
     * Nanoseconds per call of [work], over [REPEATS] samples after a warm-up. A sample runs [work]
     * often enough to last about a millisecond, so the fastest paths are not lost in the clock.
     */
    private fun measure(work: () -> Int): Stats {
        var inner = 1
        while (inner < (1 shl 20)) {
            val t0 = System.nanoTime()
            repeat(inner) { blackhole += work() }
            if (System.nanoTime() - t0 >= 1_000_000) break
            inner *= 2
        }
        val warmUntil = System.nanoTime() + if (FULL) 300_000_000L else 0L
        var warmed = 0
        while (warmed < (if (FULL) 5 else 1) || System.nanoTime() < warmUntil) {
            repeat(inner) { blackhole += work() }
            warmed++
        }
        val samples =
            DoubleArray(REPEATS) {
                val t0 = System.nanoTime()
                repeat(inner) { blackhole += work() }
                (System.nanoTime() - t0).toDouble() / inner
            }
        samples.sort()
        return Stats(samples[samples.size / 2], samples.first(), samples.last())
    }

    private fun us(ns: Double) = String.format("%9.2f", ns / 1_000.0)

    private fun ms(ns: Double) = String.format("%8.3f", ns / 1_000_000.0)

    /** One row: per item in µs and per batch in ms, each as median [min-max]. */
    private fun row(
        label: String,
        perBatch: Stats,
        items: Int,
        extra: String = "",
    ) = println(
        String.format("%-44s", label) +
            " per item ${us(perBatch.median / items)} µs [${us(perBatch.min / items).trim()}-${us(perBatch.max / items).trim()}]" +
            "   per $items ${ms(perBatch.median)} ms [${ms(perBatch.min).trim()}-${ms(perBatch.max).trim()}]" +
            extra,
    )

    private fun hiddenCount(
        notes: List<Note>,
        choices: LiveHiddenUsers,
    ): Int {
        var n = 0
        for (note in notes) if (note.isHiddenFor(choices)) n++
        return n
    }

    // --- Guards: a benchmark that hides the wrong notes measures nothing ---

    @Test
    fun corpusMatchesOnlyWhereItShould() {
        val largest = if (FULL) SIZES.last() else 100
        val terms = terms(largest)
        assertEquals(largest, terms.size, "the generated words must be distinct")
        val choices = choices(terms)
        Profile.entries.forEach { profile ->
            NoteLength.entries.forEach { length ->
                assertEquals(0, hiddenCount(page(length, profile, terms, hits = 0, seed = 1), choices), "clean $length/$profile notes must not be hidden")
                assertEquals(5, hiddenCount(page(length, profile, terms, hits = 5, seed = 2), choices), "each $length/$profile note with a word must be hidden")
            }
        }
        val rnd = Random(3)
        val dms = List(DM_BATCH) { prose(rnd, 120) }
        assertEquals(0, dms.count { it.containsAny(terms) }, "clean DMs must not match")
    }

    // --- Measurements ---

    @Test
    fun feedPages() {
        println("\n=== Hidden words: feed page of $PAGE notes through Note.isHiddenFor ($machine) ===")
        val sizes = if (FULL) SIZES else listOf(100)
        val lengths = if (FULL) NoteLength.entries else listOf(NoteLength.SHORT)
        val profiles = if (FULL) Profile.entries else listOf(Profile.TYPICAL)
        for (size in sizes) {
            val choices = choices(terms(size))
            for (length in lengths) {
                for (profile in profiles) {
                    val notes = page(length, profile, choices.hiddenWordsCase, hits = 0, seed = 10)
                    row("no match  terms=$size note=$length profile=$profile", measure { hiddenCount(notes, choices) }, PAGE)
                }
            }
        }
    }

    @Test
    fun feedPagesWithHits() {
        if (!FULL) return
        println("\n=== Hidden words: feed page with 5 of $PAGE notes hidden by a word in the content ===")
        for (size in SIZES.drop(1)) {
            val choices = choices(terms(size))
            for (length in NoteLength.entries) {
                val notes = page(length, Profile.TYPICAL, choices.hiddenWordsCase, hits = 5, seed = 20)
                row("10% hit  terms=$size note=$length profile=TYPICAL", measure { hiddenCount(notes, choices) }, PAGE, "   hidden=${hiddenCount(notes, choices)}")
            }
        }
    }

    @Test
    fun decryptedDms() {
        println("\n=== Hidden words: $DM_BATCH decrypted DMs (the scan Account.isDecryptedContentHidden runs) ===")
        val rnd = Random(30)
        // Most DMs are a line or two; some are long.
        val dms = List(DM_BATCH) { prose(rnd, if (it % 10 < 7) 100 else 500) }
        for (size in if (FULL) SIZES else listOf(100)) {
            val terms = terms(size)
            row(
                "no match  terms=$size",
                measure {
                    var n = 0
                    for (dm in dms) if (terms.isNotEmpty() && dm.containsAny(terms)) n++
                    n
                },
                DM_BATCH,
            )
        }
    }

    @Test
    fun userSearch() {
        println("\n=== Hidden words: user search, the hidden-word check on $SEARCH_CANDIDATES candidates (CacheSearch) ===")
        val rnd = Random(40)
        val candidates = List(SEARCH_CANDIDATES) { author(rnd, Profile.TYPICAL).metadataOrNull()!! }
        for (size in if (FULL) SIZES else listOf(100)) {
            val terms = terms(size)
            row(
                "no match  terms=$size",
                measure {
                    var n = 0
                    for (metadata in candidates) if (metadata.anyPropertyContains(terms)) n++
                    n
                },
                SEARCH_CANDIDATES,
            )
        }
    }

    @Test
    fun buildingTerms() {
        println("\n=== Hidden words: HiddenUsersState.matcherTerms, once per change of the words ===")
        for (size in if (FULL) SIZES.drop(1) else listOf(100)) {
            val all = words(size, seed = 20261128L)
            val own = all.take(OWN_WORDS).toSet()
            val list = all.drop(OWN_WORDS).toSet()
            row("build    terms=$size", measure { HiddenUsersState.matcherTerms(own, list).size }, 1)
        }
    }
}
