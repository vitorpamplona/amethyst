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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import com.vitorpamplona.amethyst.commons.util.matchingSkeleton
import com.vitorpamplona.amethyst.commons.util.needsMatchingSkeleton
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import com.vitorpamplona.quartz.utils.containsAny
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HiddenWordsMatcherTest {
    /**
     * What the old scan finds, `containsAny` over the same terms, and nothing when there are
     * none; then the same over the text's matching skeleton when it has chars that could
     * disguise a word.
     */
    private fun linear(
        ownWords: Set<String>,
        listWords: Set<String>,
        text: String,
    ): Boolean {
        val terms = HiddenWordsMatcher.matcherTerms(ownWords, listWords)
        if (terms.isEmpty()) return false
        return text.containsAny(terms) || (needsMatchingSkeleton(text) && matchingSkeleton(text).containsAny(terms))
    }

    private fun assertSameAsLinear(
        ownWords: Set<String>,
        listWords: Set<String>,
        vararg texts: String,
    ) {
        val matcher = HiddenWordsMatcher.of(ownWords, listWords)
        for (text in texts) {
            assertEquals(linear(ownWords, listWords, text), matcher.matches(text), "own=$ownWords list=$listWords text=\"$text\"")
        }
    }

    // --- Today's rule, case by case ---

    @Test
    fun mixedCaseAsciiMatchesInAnyCase() {
        val matcher = HiddenWordsMatcher.of(setOf("AirDrop"))
        assertTrue(matcher.matches("free airdrop"))
        assertTrue(matcher.matches("FREE AIRDROP"))
        assertTrue(matcher.matches("aIrDrOp"))
        assertFalse(matcher.matches("air drop"))
        assertSameAsLinear(setOf("AirDrop"), emptySet(), "free airdrop", "FREE AIRDROP", "aIrDrOp", "air drop")
    }

    @Test
    fun wordsInsideOneAnotherAndOverlappingMatches() {
        val words = setOf("spam", "spammer", "pam", "ammer")
        assertSameAsLinear(words, emptySet(), "spa", "xspamx", "spamme", "spammer", "SPAMMER", "pa", "pam", "ammeR", "sspampam", "pampam", "spaspam", "spamspa")
        val matcher = HiddenWordsMatcher.of(setOf("abcd", "bce"))
        // The automaton follows "abc" and must still find "bce", which starts inside it.
        assertTrue(matcher.matches("abce"))
        assertFalse(matcher.matches("abcxe"))
    }

    @Test
    fun aWordAtTheVeryStartOrEndOrLongerThanTheText() {
        assertSameAsLinear(setOf("scam"), emptySet(), "scam", "scam at the start", "at the end scam", "sca", "", "cam", "s")
        val matcher = HiddenWordsMatcher.of(setOf("scam"))
        assertTrue(matcher.matches("scam at the start"))
        assertTrue(matcher.matches("at the end scam"))
        assertFalse(matcher.matches("sca"))
        assertFalse(matcher.matches(""))
    }

    @Test
    fun phrasesAndUrls() {
        val words = setOf("dm me to double", "claim-airdrop.example", "https://bit.ly/x")
        assertSameAsLinear(
            words,
            emptySet(),
            "please DM ME TO DOUBLE your sats",
            "dm me  to double",
            "visit claim-airdrop.example/now",
            "visit claim-airdrop.examp",
            "see HTTPS://BIT.LY/X today",
            "see https://bit.ly/y",
        )
    }

    @Test
    fun aWordWhoseCasesDifferInLengthComparesTheirSharedPrefix() {
        // "straße".uppercase() is "STRASSE": today the first six positions are compared pairwise.
        val matcher = HiddenWordsMatcher.of(setOf("straße"))
        assertTrue(matcher.matches("STRASS"), "the old rule finds STRASS")
        assertTrue(matcher.matches("straße"))
        assertFalse(matcher.matches("strasse"), "nor does the old rule find strasse")
        assertSameAsLinear(setOf("straße"), emptySet(), "STRASS", "STRASSE", "straße", "strasse", "STRAßE", "Straße")
    }

    @Test
    fun dotlessAndDottedIStayApart() {
        assertTrue(HiddenWordsMatcher.of(setOf("ıx1")).matches("IX1"))
        assertFalse(HiddenWordsMatcher.of(setOf("ıx1")).matches("ix1"), "ı and i both accept I, not each other")
        assertFalse(HiddenWordsMatcher.of(setOf("ix1")).matches("ıx1"))
        assertSameAsLinear(setOf("ıx1"), emptySet(), "IX1", "ix1", "ıx1", "İx1")
        assertSameAsLinear(setOf("ix1"), emptySet(), "IX1", "ix1", "ıx1", "İx1", "i̇x1")
        // "İst".lowercase() is "i̇st", four chars against three.
        assertSameAsLinear(setOf("İst"), emptySet(), "İST", "ist", "i̇st", "i̇s", "iSt", "İs")
    }

    @Test
    fun charsThatNormalizeToALetterMatchIt() {
        // NFKC turns the long s into s and the Kelvin sign into K: a word spelled with them is the word.
        assertTrue(HiddenWordsMatcher.of(setOf("sun")).matches("ſun"), "the long s is s")
        assertTrue(HiddenWordsMatcher.of(setOf("kilo")).matches("Kilo"), "and the Kelvin sign is k")
        assertSameAsLinear(setOf("sun", "kilo"), emptySet(), "ſun", "SUN", "Kilo", "KILO", "ſK")
        assertSameAsLinear(setOf("ſun", "Kilo"), emptySet(), "ſun", "SUN", "sun", "Kilo", "KILO", "kilo")
    }

    @Test
    fun greekFinalSigmaAndCyrillic() {
        // "ΟΔΟΣ".lowercase() ends with the final sigma ς.
        assertSameAsLinear(setOf("ΟΔΟΣ"), emptySet(), "οδος", "οδοσ", "ΟΔΟΣ", "Οδος", "οδο")
        assertSameAsLinear(setOf("σπαμ"), emptySet(), "ΣΠΑΜ", "ςπαμ", "σπαμ")
        assertSameAsLinear(setOf("Розыгрыш"), emptySet(), "РОЗЫГРЫШ призов", "розыгрыш", "розыгры", "рОзЫгРыШ")
    }

    @Test
    fun cjkAndSurrogatePairs() {
        assertSameAsLinear(setOf("免费空投", "😀👍x"), emptySet(), "这是免费空投活动", "免费空", "😀👍X", "😀👍", "😀😀👍x")
        // Deseret: a case pair outside the BMP, whose two cases are different surrogate pairs.
        assertSameAsLinear(setOf("𐐀ab"), emptySet(), "𐐀AB", "𐐨ab", "\uD801ab")
    }

    @Test
    fun invisibleCharsCompatibilityFormsAndLookalikesDoNotSlipAWordPast() {
        val matcher = HiddenWordsMatcher.of(setOf("airdrop"))
        assertTrue(matcher.matches("free air\u200Bdrop"), "zero-width space")
        assertTrue(matcher.matches("free air\u00ADdrop"), "soft hyphen")
        assertTrue(matcher.matches("free a\u202Eirdrop"), "bidi override")
        assertTrue(matcher.matches("free ａｉｒｄｒｏｐ"), "fullwidth")
        assertTrue(matcher.matches("free \uD835\uDC1A\uD835\uDC22\uD835\uDC2B\uD835\uDC1D\uD835\uDC2B\uD835\uDC28\uD835\uDC29"), "mathematical bold")
        assertTrue(matcher.matches("free \u0430irdr\u043Ep"), "Cyrillic a and o")
        assertTrue(matcher.matches("FREE \u0410IRDR\u041EP"), "Cyrillic capitals")
        assertTrue(HiddenWordsMatcher.of(setOf("ａｉｒｄｒｏｐ")).matches("free airdrop"), "a fullwidth word finds the plain one")
        assertTrue(HiddenWordsMatcher.of(setOf("air\u200Bdrop")).matches("free airdrop"), "an invisible char in the word")
        assertFalse(matcher.matches("free air drop"), "a real space still separates")
        assertFalse(matcher.matches("free \u0430irpl\u0430ne"))
    }

    @Test
    fun wordsWrittenWhollyInAnotherScriptAreNotReadAsLatin() {
        // Lookalikes only disguise a word that mixes scripts: real Russian or Greek words stay
        // themselves, in the text and in the list.
        assertFalse(HiddenWordsMatcher.of(setOf("cop")).matches("\u044d\u0442\u043e \u0441\u043e\u0440"), "\u0441\u043e\u0440 is Russian for litter")
        assertFalse(HiddenWordsMatcher.of(setOf("tex")).matches("\u0434\u043b\u044f \u0442\u0435\u0445"))
        assertFalse(HiddenWordsMatcher.of(setOf("\u0441\u043e\u0440")).matches("a cop car"))
        assertTrue(HiddenWordsMatcher.of(setOf("\u0441\u043e\u0440")).matches("\u0443\u0431\u0440\u0430\u0442\u044c \u0441\u043e\u0440"))
    }

    // --- Words ---

    @Test
    fun noWordsMatchNothing() {
        assertSame(HiddenWordsMatcher.EMPTY, HiddenWordsMatcher.of(emptySet(), emptySet()))
        assertTrue(HiddenWordsMatcher.EMPTY.isEmpty)
        assertFalse(HiddenWordsMatcher.EMPTY.matches(""))
        assertFalse(HiddenWordsMatcher.EMPTY.matches("anything at all"))
        assertFalse(HiddenWordsMatcher.EMPTY.matches(UserMetadata().apply { about = "anything" }))
    }

    @Test
    fun theSameWordInTheOwnWordsAndAListInTwoCasesIsOneTerm() {
        val matcher = HiddenWordsMatcher.of(setOf("Airdrop"), setOf("airdrop", "AIRDROP"))
        assertEquals(listOf("airdrop"), matcher.terms.map { it.lowercase })
        assertEquals("AIRDROP", matcher.terms.single().uppercase)
        assertTrue(matcher.matches("an AirDrop"))
    }

    @Test
    fun theOwnWordsAloneAreBuiltOncePerMatcher() {
        val matcher = HiddenWordsMatcher.of(setOf("moon"), setOf("airdrop"))
        val own = matcher.ownWordsOnly
        assertSame(own, matcher.ownWordsOnly)
        assertTrue(own.matches("to the MOON"))
        assertFalse(own.matches("free airdrop"))
        assertSame(HiddenWordsMatcher.EMPTY, HiddenWordsMatcher.of(emptySet(), setOf("airdrop")).ownWordsOnly)
        val ownOnly = HiddenWordsMatcher.of(setOf("moon"))
        assertSame(ownOnly, ownOnly.ownWordsOnly, "no list words: already the own words alone")
    }

    @Test
    fun fiveThousandWordsBuildAndMatchTheFirstTheMiddleAndTheLast() {
        val words = List(5_000) { "spamword$it-x" }
        val matcher = HiddenWordsMatcher.of(words.take(100).toSet(), words.drop(100).toSet())
        assertEquals(5_000, matcher.terms.size)
        assertTrue(matcher.matches("a ${words.first()} here"))
        assertTrue(matcher.matches("a ${words[2_500].uppercase()} here"))
        assertTrue(matcher.matches("a ${words.last()}"))
        assertFalse(matcher.matches("spamword5000-x is not a word, spamword12 is a prefix of none"))
    }

    @Test
    fun theProfileFieldsAreTheOnesQuartzScans() {
        val matcher = HiddenWordsMatcher.of(setOf("airdrop"))
        assertFalse(matcher.matches(UserMetadata()), "an empty profile")
        val planted =
            listOf<UserMetadata.() -> Unit>(
                { name = "airdrop" },
                { displayName = "AIRDROP" },
                { picture = "https://x.example/airdrop.png" },
                { banner = "https://x.example/airdrop.jpg" },
                { about = "free airdrop" },
                { lud06 = "lnurlairdrop" },
                { lud16 = "airdrop@x.example" },
                { nip05 = "airdrop@x.example" },
                { website = "https://airdrop.example" },
            )
        for ((field, plant) in planted.withIndex()) {
            val profile = UserMetadata().apply(plant)
            assertTrue(matcher.matches(profile), "field $field")
            assertEquals(profile.anyPropertyContains(matcher.terms), matcher.matches(profile), "field $field agrees with quartz")
        }
    }

    // --- Against the old scan, on generated words and texts ---

    /** Chars that make the rule's corners likely: cases, folds that over-match, length changes, surrogates. */
    private val pool =
        (
            "abcsSkKiI. -/:" +
                "ſKıİ̇ßẞ" +
                "абвАБВ" +
                "σςΣπΠ" +
                "空投免" +
                "😀👍" +
                "𐐀𐐨"
        ).toList()

    private fun Random.string(
        min: Int,
        max: Int,
    ) = buildString { repeat(nextInt(min, max + 1)) { append(pool[nextInt(pool.size)]) } }

    /** [word] with each char swapped at random for its other case, so planted words hit in several spellings. */
    private fun Random.respelled(word: String) =
        buildString {
            for (c in word) {
                append(
                    when (nextInt(3)) {
                        0 -> c.uppercaseChar()
                        1 -> c.lowercaseChar()
                        else -> c
                    },
                )
            }
        }

    @Test
    fun agreesWithTheOldScanOnGeneratedWordsAndTexts() {
        val rnd = Random(20261128)
        var hits = 0
        var misses = 0
        repeat(3_000) {
            val own = List(rnd.nextInt(0, 4)) { rnd.string(1, 5) }.toSet()
            val list = List(rnd.nextInt(0, 12)) { rnd.string(1, 6) }.toSet()
            val words = (own + list).toList()
            val matcher = HiddenWordsMatcher.of(own, list)
            repeat(8) {
                var text = rnd.string(0, 30)
                if (words.isNotEmpty() && rnd.nextBoolean()) {
                    val at = rnd.nextInt(text.length + 1)
                    text = text.substring(0, at) + rnd.respelled(words[rnd.nextInt(words.size)]) + text.substring(at)
                }
                val expected = linear(own, list, text)
                assertEquals(expected, matcher.matches(text), "own=$own list=$list text=\"$text\"")
                if (expected) hits++ else misses++
            }
        }
        assertTrue(hits > 2_000 && misses > 2_000, "the generated cases hit and miss alike: $hits hits, $misses misses")
    }

    /**
     * A tiny alphabet, so words share prefixes and the failure and output links are taken, with
     * hits planted from each term's own two cases position by position (the chars the old rule
     * accepts, `S` for `ß` included) and near misses where one position is a char that folds
     * alike but is not accepted as written (`ſ` for `s`, `ı` for `i`; the matching skeleton then
     * takes `ſ` and the Kelvin sign back, and the old scan here does the same).
     */
    @Test
    fun agreesWithTheOldScanOnTermAwarePlantsOverATinyAlphabet() {
        val tiny = "aAbsSſßıIiK\u212Ak".toList()
        var hits = 0
        var misses = 0
        var nearMisses = 0
        for (seed in 1..5) {
            val rnd = Random(seed)
            repeat(600) {
                val own = List(rnd.nextInt(0, 3)) { word(rnd, tiny) }.toSet()
                val list = List(rnd.nextInt(1, 10)) { word(rnd, tiny) }.toSet()
                val terms = HiddenWordsMatcher.matcherTerms(own, list)
                val matcher = HiddenWordsMatcher.of(own, list)
                repeat(6) {
                    val term = terms[rnd.nextInt(terms.size)]
                    val length = minOf(term.lowercase.length, term.uppercase.length)
                    val planted = CharArray(length) { if (rnd.nextBoolean()) term.lowercase[it] else term.uppercase[it] }
                    if (length > 0 && rnd.nextBoolean()) {
                        val at = rnd.nextInt(length)
                        val folded = HiddenWordsMatcher.fold(planted[at])
                        tiny.filter { HiddenWordsMatcher.fold(it) == folded && it != term.lowercase[at] && it != term.uppercase[at] }.randomOrNull(rnd)?.let {
                            planted[at] = it
                            nearMisses++
                        }
                    }
                    val text =
                        word(rnd, tiny, 20, 60).let {
                            val at = rnd.nextInt(it.length + 1)
                            it.substring(0, at) + planted.concatToString() + it.substring(at)
                        }
                    val expected = linear(own, list, text)
                    assertEquals(expected, matcher.matches(text), "own=$own list=$list text=\"$text\"")
                    if (expected) hits++ else misses++
                }
            }
        }
        // The NFKC pass turns some near misses (`ſ`, the Kelvin sign) into hits, so fewer cases miss.
        assertTrue(hits > 3_000 && misses > 500 && nearMisses > 1_000, "$hits hits, $misses misses, $nearMisses near misses")
    }

    private fun word(
        rnd: Random,
        alphabet: List<Char>,
        min: Int = 1,
        max: Int = 8,
    ) = buildString { repeat(rnd.nextInt(min, max + 1)) { append(alphabet[rnd.nextInt(alphabet.size)]) } }
}
