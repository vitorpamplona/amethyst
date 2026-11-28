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

/**
 * The rules for the words of a mute set: the edit side, applied to a word this client adds to one
 * of the account's own sets, and the read side, applied to the words of a set the account
 * subscribes to.
 *
 * The edit side applies to what this client writes, never to tags already in a set: a set another
 * client wrote with capitals, short words or more than [MAX_WORDS_PER_SET] words is shown as it
 * is. The read side protects a subscriber from such a set ([wordsThatApply]). Both use
 * [MIN_WORD_LENGTH], so a word long enough to add is long enough to apply.
 */
object MuteSetWordRules {
    /** A word shorter than this would hide too much: "a", "is" and "to" match nearly every note. */
    const val MIN_WORD_LENGTH = 3

    /**
     * The most words this client lets a set grow to. Subscribers apply at most this many.
     *
     * Like [MAX_SUBSCRIBED_WORDS_TOTAL], this holds only with a matcher whose cost does not grow
     * with the number of words. The linear matcher cannot carry it: see there.
     */
    const val MAX_WORDS_PER_SET = 1000

    /**
     * The most subscribed words that apply at once, over every subscribed set, in subscription
     * list order. It bounds the matcher. The account's own hidden words do not count.
     *
     * This holds only with a multi-pattern matcher, whose cost does not grow with the number of
     * words. The linear matcher (`containsAny`, a scan per word) cannot carry it: on an M-series
     * laptop a page of 50 clean short notes by authors with typical profiles costs about 4 ms
     * through `Note.isHiddenFor` at 100 words, 42 ms at 1,000 and 211 ms at 5,000
     * (`HiddenWordsMatcherBenchmark`), and a phone is, by estimate, several times slower. If the
     * matcher stays linear, this drops to 500 and [MAX_WORDS_PER_SET] to 250.
     */
    const val MAX_SUBSCRIBED_WORDS_TOTAL = 5000

    /**
     * Trimmed, then lowercased. Matching is case-insensitive, so the case carries nothing. Inner
     * spaces stay: a phrase is matched as a substring, as the user's own hidden words are.
     */
    fun normalize(word: String) = word.trim().lowercase()

    /** Whether [candidate] may be added to a set holding [currentWords], and in what form. */
    fun check(
        currentWords: List<String>,
        candidate: String,
    ): MuteSetWordCheck {
        val word = normalize(candidate)
        return when {
            word.length < MIN_WORD_LENGTH -> MuteSetWordCheck.TooShort
            currentWords.any { it.trim().equals(word, ignoreCase = true) } -> MuteSetWordCheck.AlreadyThere
            currentWords.size >= MAX_WORDS_PER_SET -> MuteSetWordCheck.ListFull
            else -> MuteSetWordCheck.Accepted(word)
        }
    }

    /**
     * [words] as a new set's words: normalised, without the too-short ones and repeats, in their
     * first order, and at most [MAX_WORDS_PER_SET] of them.
     */
    fun sanitize(words: Iterable<String>): List<String> {
        val accepted = LinkedHashSet<String>()
        for (candidate in words) {
            if (accepted.size >= MAX_WORDS_PER_SET) break
            val word = normalize(candidate)
            if (word.length >= MIN_WORD_LENGTH) accepted.add(word)
        }
        return accepted.toList()
    }

    /**
     * The words of a subscribed set that apply, from the [rawWords] its `word` tags hold:
     * normalised, without the too-short ones and repeats (in any case), in their first order, and
     * at most [MAX_WORDS_PER_SET] of them. The same cleaning [sanitize] gives a new set's words.
     */
    fun wordsThatApply(rawWords: Iterable<String>): List<String> = sanitize(rawWords)
}

/** What [MuteSetWordRules.check] decided about a word. */
sealed interface MuteSetWordCheck {
    /** Allowed, as [word]: trimmed and lowercased. */
    data class Accepted(
        val word: String,
    ) : MuteSetWordCheck

    /** A refusal the editor tells the user about. */
    sealed interface Refused : MuteSetWordCheck

    /** Shorter than [MuteSetWordRules.MIN_WORD_LENGTH] once trimmed. */
    data object TooShort : Refused

    /** The set already has it, in any case. */
    data object AlreadyThere : Refused

    /** The set already has [MuteSetWordRules.MAX_WORDS_PER_SET] words or more. */
    data object ListFull : Refused
}
