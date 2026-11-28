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

import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import com.vitorpamplona.quartz.utils.DualCase
import com.vitorpamplona.quartz.utils.containsIgnoreCase
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch

/**
 * The account's hidden words, built once each time they change, found in a text with one pass
 * over it however many words there are.
 *
 * It finds exactly what `containsAny` over [terms] finds, so it hides exactly what the old scan
 * hid. That rule compares the text with each term two cases at a time: with
 * `n = min(lowercase.length, uppercase.length)`, a term is found at an offset when each of the
 * next `n` UTF-16 chars of the text is the term's lowercase char at that position or its
 * uppercase one. Nothing is normalised and the text is never re-cased. A plain automaton over
 * lowercased text would match more (`ſ` and the Kelvin sign fold to `s` and `k`, `ı` and `i` both
 * accept `I`) or less (`straße` is found in `STRASS`), so:
 *
 * - Every term whose two chars fold alike at every position becomes a pattern of an Aho-Corasick
 *   automaton over the folded text. The fold ([fold]) only merges chars, so the automaton finds
 *   every place the term matches, and some it does not; each such candidate is confirmed with
 *   the exact two-case comparison, and the scan goes on when it fails. Hits are rare, so the
 *   confirmation costs nothing measurable.
 * - The few terms the fold cannot carry (their two chars fold apart somewhere, as `ß` / `S`
 *   does) are scanned the old way, one by one.
 *
 * The tables are flat arrays and [matches] allocates nothing.
 */
@OptIn(ExperimentalAtomicApi::class)
class HiddenWordsMatcher private constructor(
    /** One per lowercased word, the account's own words first: [HiddenUsersState.matcherTerms]. */
    val terms: List<DualCase>,
) {
    /**
     * Tells two matchers apart without holding either: a profile's remembered result keys on it,
     * so a matcher the words replaced is not kept alive by every profile it once scanned.
     */
    val id: Long = nextId.incrementAndFetch()

    /** True when there are no words: nothing matches. */
    val isEmpty: Boolean get() = terms.isEmpty()

    // The automaton's patterns, by term: the exact cases to confirm a candidate with, and its length.
    private val termLower: Array<String>
    private val termUpper: Array<String>
    private val termLength: IntArray

    /** The next term that ends at the same node, or -1. */
    private val nextTermAtNode: IntArray

    /** The first term that ends at a node, or -1. */
    private val nodeTerm: IntArray

    /** The nearest node on the failure chain where a term ends, or 0 (the root ends none). */
    private val outputLink: IntArray
    private val failure: IntArray

    /** A node's children are `edgeChar` / `edgeTarget` from `childStart[node]` to `childStart[node + 1]`, sorted by char. */
    private val childStart: IntArray
    private val edgeChar: CharArray
    private val edgeTarget: IntArray

    /** The root's child for an ASCII char, or -1: most of a text's chars are looked up at the root. */
    private val rootAscii: IntArray

    /** The terms the fold cannot carry, scanned one by one. */
    private val unfoldable: Array<DualCase>

    /** Nodes in the automaton, the root included; 1 when every term is [unfoldable] or there are none. */
    val nodeCount: Int

    init {
        val patterns = ArrayList<String>(terms.size)
        val patternTerms = ArrayList<DualCase>(terms.size)
        val others = ArrayList<DualCase>()
        for (term in terms) {
            val pattern = foldedPattern(term)
            when {
                pattern == null -> others.add(term)
                // An empty term never matches here; the old scan threw on one. Words are never empty.
                pattern.isEmpty() -> Unit
                else -> {
                    patterns.add(pattern)
                    patternTerms.add(term)
                }
            }
        }
        unfoldable = others.toTypedArray()

        // Sorted, so the trie is built in one pass: each pattern shares its prefix with the one
        // before it, and every node's children are created in char order.
        val order = patterns.indices.sortedWith { a, b -> patterns[a].compareTo(patterns[b]) }
        termLower = Array(order.size) { patternTerms[order[it]].lowercase }
        termUpper = Array(order.size) { patternTerms[order[it]].uppercase }
        termLength = IntArray(order.size) { patterns[order[it]].length }
        nextTermAtNode = IntArray(order.size) { -1 }

        val maxNodes = 1 + patterns.sumOf { it.length }
        val parent = IntArray(maxNodes)
        val charOf = CharArray(maxNodes)
        val firstTerm = IntArray(maxNodes) { -1 }
        val path = IntArray(1 + (patterns.maxOfOrNull { it.length } ?: 0))
        var nodes = 1
        var previous = ""
        order.forEachIndexed { term, index ->
            val pattern = patterns[index]
            var shared = 0
            val most = minOf(pattern.length, previous.length)
            while (shared < most && pattern[shared] == previous[shared]) shared++
            var node = path[shared]
            for (depth in shared until pattern.length) {
                parent[nodes] = node
                charOf[nodes] = pattern[depth]
                node = nodes++
                path[depth + 1] = node
            }
            nextTermAtNode[term] = firstTerm[node]
            firstTerm[node] = term
            previous = pattern
        }
        nodeCount = nodes
        nodeTerm = firstTerm.copyOf(nodes)

        // Children grouped by parent. Nodes were numbered depth first with siblings in char order,
        // so placing them by number keeps each group sorted.
        childStart = IntArray(nodes + 1)
        for (node in 1 until nodes) childStart[parent[node] + 1]++
        for (node in 0 until nodes) childStart[node + 1] += childStart[node]
        edgeChar = CharArray(nodes - 1)
        edgeTarget = IntArray(nodes - 1)
        val fill = childStart.copyOf(nodes)
        for (node in 1 until nodes) {
            val at = fill[parent[node]]++
            edgeChar[at] = charOf[node]
            edgeTarget[at] = node
        }
        rootAscii = IntArray(ASCII) { -1 }
        for (at in childStart[0] until childStart[1]) {
            if (edgeChar[at].code < ASCII) rootAscii[edgeChar[at].code] = edgeTarget[at]
        }

        // Failure and output links, breadth first so a node's failure is always done before it.
        // The root's children fail to the root, which the zeroed arrays already say.
        failure = IntArray(nodes)
        outputLink = IntArray(nodes)
        val queue = IntArray(nodes)
        var head = 0
        var tail = 0
        for (at in childStart[0] until childStart[1]) queue[tail++] = edgeTarget[at]
        while (head < tail) {
            val node = queue[head++]
            for (at in childStart[node] until childStart[node + 1]) {
                val child = edgeTarget[at]
                val c = edgeChar[at]
                // The longest proper suffix of the child's path that is also a path from the root:
                // shallower than the child, so never the child itself.
                var fallback = failure[node]
                var next = child(fallback, c)
                while (next < 0 && fallback != 0) {
                    fallback = failure[fallback]
                    next = child(fallback, c)
                }
                val fail = if (next < 0) 0 else next
                failure[child] = fail
                outputLink[child] = if (nodeTerm[fail] >= 0) fail else outputLink[fail]
                queue[tail++] = child
            }
        }
    }

    /** Whether any of the words is in [text]. */
    fun matches(text: String): Boolean {
        if (nodeCount > 1 && scan(text)) return true
        for (term in unfoldable) {
            if (text.containsIgnoreCase(term.lowercase, term.uppercase)) return true
        }
        return false
    }

    /** Whether any of the words is in a field of [profile]: the nine `UserMetadata.anyPropertyContains` scans. */
    fun matches(profile: UserMetadata): Boolean =
        inField(profile.name) ||
            inField(profile.displayName) ||
            inField(profile.picture) ||
            inField(profile.banner) ||
            inField(profile.about) ||
            inField(profile.lud06) ||
            inField(profile.lud16) ||
            inField(profile.nip05) ||
            inField(profile.website)

    private fun inField(field: String?) = field != null && matches(field)

    private fun scan(text: String): Boolean {
        var state = 0
        for (pos in text.indices) {
            val c = fold(text[pos])
            var next = child(state, c)
            while (next < 0 && state != 0) {
                state = failure[state]
                next = child(state, c)
            }
            state = if (next < 0) 0 else next
            var out = if (nodeTerm[state] >= 0) state else outputLink[state]
            while (out != 0) {
                var term = nodeTerm[out]
                while (term >= 0) {
                    if (confirmed(text, pos, term)) return true
                    term = nextTermAtNode[term]
                }
                out = outputLink[out]
            }
        }
        return false
    }

    /** The exact two-case comparison of `containsIgnoreCase`, for [term] ending at [end]. */
    private fun confirmed(
        text: String,
        end: Int,
        term: Int,
    ): Boolean {
        val lower = termLower[term]
        val upper = termUpper[term]
        val start = end - termLength[term] + 1
        for (i in 0 until termLength[term]) {
            val c = text[start + i]
            if (c != lower[i] && c != upper[i]) return false
        }
        return true
    }

    private fun child(
        node: Int,
        c: Char,
    ): Int {
        if (node == 0 && c.code < ASCII) return rootAscii[c.code]
        var low = childStart[node]
        var high = childStart[node + 1] - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val found = edgeChar[mid]
            when {
                found < c -> low = mid + 1
                found > c -> high = mid - 1
                else -> return edgeTarget[mid]
            }
        }
        return -1
    }

    companion object {
        private const val ASCII = 128

        private val nextId = AtomicLong(0L)

        /** No words: matches nothing. */
        val EMPTY = HiddenWordsMatcher(emptyList())

        /** The matcher for an account's [ownWords] and the [listWords] of its subscribed sets. */
        fun of(
            ownWords: Set<String>,
            listWords: Set<String> = emptySet(),
        ): HiddenWordsMatcher = if (ownWords.isEmpty() && listWords.isEmpty()) EMPTY else HiddenWordsMatcher(HiddenUsersState.matcherTerms(ownWords, listWords))

        /**
         * One char for every char a term's position accepts: `ſ`, `s` and `S` all fold to `s`, the
         * Kelvin sign and `K` to `k`, `ı`, `i` and `I` to `i`, `ς`, `σ` and `Σ` to `σ`. It may merge
         * chars a term tells apart, never split two it accepts alike; [confirmed] puts back the
         * difference.
         */
        internal fun fold(c: Char): Char =
            if (c.code < ASCII) {
                if (c in 'A'..'Z') c + ('a' - 'A') else c
            } else {
                c.uppercaseChar().lowercaseChar()
            }

        /** [term]'s first `min(lowercase, uppercase)` chars folded, or null when its two cases fold apart somewhere. */
        private fun foldedPattern(term: DualCase): String? {
            val length = minOf(term.lowercase.length, term.uppercase.length)
            val chars = CharArray(length)
            for (i in 0 until length) {
                val folded = fold(term.lowercase[i])
                if (folded != fold(term.uppercase[i])) return null
                chars[i] = folded
            }
            return chars.concatToString()
        }
    }
}
