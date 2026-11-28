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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MuteSetWordRulesTest {
    @Test
    fun acceptsAndNormalises() {
        assertEquals(
            MuteSetWordCheck.Accepted("claim-airdrop.xyz"),
            MuteSetWordRules.check(emptyList(), "  Claim-Airdrop.XYZ "),
        )
    }

    @Test
    fun refusesTwoCharactersAndAcceptsThree() {
        assertEquals(MuteSetWordCheck.TooShort, MuteSetWordRules.check(emptyList(), "ab"))
        assertEquals(MuteSetWordCheck.TooShort, MuteSetWordRules.check(emptyList(), "  ab  "))
        assertEquals(MuteSetWordCheck.Accepted("abc"), MuteSetWordRules.check(emptyList(), "abc"))
    }

    @Test
    fun refusesADuplicateThatDiffersOnlyInCase() {
        assertEquals(MuteSetWordCheck.AlreadyThere, MuteSetWordRules.check(listOf("airdrop"), "AirDrop"))
        // A word another client wrote with capitals counts too.
        assertEquals(MuteSetWordCheck.AlreadyThere, MuteSetWordRules.check(listOf("AirDrop"), "airdrop"))
    }

    @Test
    fun refusesTheWordPastTheLimit() {
        val full = List(MuteSetWordRules.MAX_WORDS_PER_SET) { "word$it" }
        assertEquals(MuteSetWordCheck.Accepted("word999x"), MuteSetWordRules.check(full.dropLast(1), "word999x"))
        assertEquals(MuteSetWordCheck.ListFull, MuteSetWordRules.check(full, "one-more"))
    }

    @Test
    fun aDuplicateInAFullSetIsAlreadyThereNotListFull() {
        val full = List(MuteSetWordRules.MAX_WORDS_PER_SET) { "word$it" }
        assertEquals(MuteSetWordCheck.AlreadyThere, MuteSetWordRules.check(full, "WORD7"))
    }

    @Test
    fun sanitizeDropsShortOnesAndRepeatsAndStopsAtTheLimit() {
        val words = listOf("  Airdrop ", "ab", "AIRDROP", "giveaway", "") + List(1_200) { "spam$it" }
        val clean = MuteSetWordRules.sanitize(words)
        assertEquals(MuteSetWordRules.MAX_WORDS_PER_SET, clean.size)
        assertEquals(listOf("airdrop", "giveaway", "spam0"), clean.take(3))
        assertEquals("spam997", clean.last())
    }

    @Test
    fun theWordsThatApplyAreNormalisedLongEnoughUniqueAndTheFirstThousand() {
        // A curator's set as another client may have written it: capitals, padding, short words, repeats.
        val raw = listOf("  Airdrop ", "ab", "  a  ", "AIRDROP", "Giveaway", "giveaway ", "crypto scam") + List(1_200) { "Spam$it" }

        val words = MuteSetWordRules.wordsThatApply(raw)

        assertEquals(MuteSetWordRules.MAX_WORDS_PER_SET, words.size)
        assertEquals(listOf("airdrop", "giveaway", "crypto scam", "spam0"), words.take(4))
        assertEquals("spam996", words.last())
        assertTrue(words.all { it.length >= MuteSetWordRules.MIN_WORD_LENGTH })
    }
}
