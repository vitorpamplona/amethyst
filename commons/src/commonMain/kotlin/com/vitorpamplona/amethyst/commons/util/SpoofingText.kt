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
package com.vitorpamplona.amethyst.commons.util

import com.vitorpamplona.quartz.utils.UnicodeNormalizer

/*
 * Text other people write that this app shows or matches: names, NIP-05 addresses, hidden words.
 * Invisible and direction-changing characters let two strings that look the same differ (a name
 * that reads like a follow's, a muted word with a zero-width space inside), so they are dropped
 * before a name is shown and before words are matched.
 */

/**
 * Chars that render as nothing but change what a string is: zero-width spaces and joiners, the
 * bidi embeddings, overrides, isolates and marks, word joiners, the soft hyphen, the BOM, and the
 * fillers some fonts draw blank.
 */
fun isInvisibleFormatChar(c: Char): Boolean =
    when (c.code) {
        0x00AD, 0x034F, 0x061C, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x180E, 0x3164, 0xFEFF, 0xFFA0 -> true
        in 0x200B..0x200F -> true
        in 0x202A..0x202E -> true
        in 0x2060..0x206F -> true
        else -> false
    }

private const val ZWJ = '\u200D'

private fun isControl(c: Char): Boolean = c.code < 0x20 || c.code in 0x7F..0x9F

/** True when [prev] can end the part of an emoji a ZWJ joins: a symbol, a supplementary char, or a variation selector. */
private fun endsEmoji(prev: Char): Boolean = prev.isLowSurrogate() || prev == '\uFE0F' || prev.code in 0x2190..0x2BFF

/** True when [next] can start the part of an emoji a ZWJ joins. */
private fun startsEmoji(next: Char): Boolean = next.isHighSurrogate() || next.code in 0x2190..0x2BFF

/**
 * [name] as it may be shown: invisible and bidi controls dropped, control chars (line breaks,
 * tabs) turned into spaces. A zero-width joiner stays only between two parts of an emoji, where
 * it builds one picture out of two (a family, a flag with a sign). The same instance comes back
 * when nothing changes.
 */
fun displaySafeName(name: String): String {
    var clean = true
    for (c in name) {
        if (isControl(c) || isInvisibleFormatChar(c)) {
            clean = false
            break
        }
    }
    if (clean) return name

    val out = StringBuilder(name.length)
    for (i in name.indices) {
        val c = name[i]
        when {
            isControl(c) -> out.append(' ')
            c == ZWJ -> if (i > 0 && i + 1 < name.length && endsEmoji(name[i - 1]) && startsEmoji(name[i + 1])) out.append(c)
            isInvisibleFormatChar(c) -> Unit
            else -> out.append(c)
        }
    }
    return out.toString()
}

/**
 * A Latin letter some other script draws the same, in lowercase: Cyrillic and Greek letters that
 * pass for Latin ones. Only exact lookalikes, so the mapping finds disguised words without
 * merging letters that look different.
 */
private fun latinLookalike(c: Char): Char? =
    when (c) {
        'а' -> 'a'
        'в' -> 'b'
        'е' -> 'e'
        'к' -> 'k'
        'м' -> 'm'
        'н' -> 'h'
        'о' -> 'o'
        'р' -> 'p'
        'с' -> 'c'
        'т' -> 't'
        'у' -> 'y'
        'х' -> 'x'
        'ѕ' -> 's'
        'і' -> 'i'
        'ј' -> 'j'
        'һ' -> 'h'
        'ӏ' -> 'l'
        'ԁ' -> 'd'
        'ԛ' -> 'q'
        'ԝ' -> 'w'
        'α' -> 'a'
        'ε' -> 'e'
        'ι' -> 'i'
        'κ' -> 'k'
        'ν' -> 'v'
        'ο' -> 'o'
        'ρ' -> 'p'
        'τ' -> 't'
        'υ' -> 'u'
        'χ' -> 'x'
        'ϲ' -> 'c'
        else -> null
    }

/** A letter of the Latin script, in either case: ASCII, Latin-1 and Latin Extended. */
private fun isLatinLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || (c.code in 0x00C0..0x024F && c.code != 0x00D7 && c.code != 0x00F7)

private fun isLookalike(c: Char): Boolean = latinLookalike(c) != null || latinLookalike(c.lowercaseChar()) != null

/** Letters, and the invisible chars that may hide inside a word, make up a word. */
private fun isWordChar(c: Char): Boolean = c.isLetter() || isInvisibleFormatChar(c)

/**
 * Whether [c] is a char [matchingSkeleton] may change beyond its case, other than a lookalike: an
 * invisible one, or one that NFKC rewrites (fullwidth and mathematical letters, ligatures, circled
 * and super/subscript forms, odd spaces, the long s and the Kelvin sign). A superset is fine; a
 * char missing here only means its text is matched as written.
 */
private fun mayChange(
    c: Char,
    next: Char,
): Boolean {
    val code = c.code
    if (code < 0xA0) return false
    return isInvisibleFormatChar(c) ||
        code == 0x00A0 || code == 0x00AA || code in 0x00B2..0x00B5 || code in 0x00B9..0x00BE ||
        code in 0x0132..0x0133 || code in 0x013F..0x0140 || code == 0x0149 || code == 0x017F ||
        code in 0x01C4..0x01CC || code in 0x01F1..0x01F3 || code in 0x02B0..0x02B8 ||
        code in 0x1D2C..0x1DBF || code in 0x2000..0x200A || code in 0x2024..0x2026 ||
        code in 0x2070..0x209F || code in 0x2100..0x218F || code in 0x2460..0x24FF ||
        code == 0x3000 || code in 0xFB00..0xFB4F || code in 0xFE30..0xFE6F || code in 0xFF00..0xFFEF ||
        // Mathematical alphanumerics (U+1D400..U+1D7FF) and enclosed alphanumerics (U+1F100..U+1F1FF).
        code == 0xD835 || (code == 0xD83C && next.code in 0xDD00..0xDDFF)
}

/**
 * Whether [text] has any char [matchingSkeleton] may change beyond case: a [mayChange] one, or a
 * Cyrillic or Greek lookalike inside a word that also has Latin letters. A word written wholly in
 * Cyrillic or Greek is real text in that script, not a disguise, so plain Russian or Greek takes
 * the fast path. Allocates nothing.
 */
fun needsMatchingSkeleton(text: String): Boolean {
    var latin = false
    var lookalike = false
    for (i in text.indices) {
        val c = text[i]
        if (mayChange(c, if (i + 1 < text.length) text[i + 1] else ' ')) return true
        if (isWordChar(c)) {
            if (isLatinLetter(c)) {
                latin = true
            } else if (isLookalike(c)) {
                lookalike = true
            }
            if (latin && lookalike) return true
        } else {
            latin = false
            lookalike = false
        }
    }
    return false
}

/**
 * [text] reduced to what it reads as, for matching: invisible chars dropped, NFKC applied (so
 * fullwidth, mathematical and circled letters become plain ones), lowercased, and, inside words
 * that mix Latin letters with Cyrillic or Greek lookalikes, those lookalikes replaced by the Latin
 * letters they imitate. A word wholly in Cyrillic or Greek is left as it is: "сор" is a Russian
 * word, not a disguised "cop".
 */
fun matchingSkeleton(text: String): String {
    val visible = StringBuilder(text.length)
    for (c in text) if (!isInvisibleFormatChar(c)) visible.append(c)
    val normalized = UnicodeNormalizer().normalizeNFKC(visible.toString()).lowercase()
    val out = StringBuilder(normalized.length)
    var i = 0
    while (i < normalized.length) {
        val c = normalized[i]
        if (!isWordChar(c)) {
            out.append(c)
            i++
            continue
        }
        var end = i
        var latin = false
        var lookalike = false
        while (end < normalized.length && isWordChar(normalized[end])) {
            val w = normalized[end]
            if (isLatinLetter(w)) {
                latin = true
            } else if (latinLookalike(w) != null) {
                lookalike = true
            }
            end++
        }
        val fold = latin && lookalike
        for (k in i until end) {
            val w = normalized[k]
            // NFKC can produce new invisible chars (it maps some spaces and fillers), so drop them here too.
            if (isInvisibleFormatChar(w)) continue
            out.append(if (fold) latinLookalike(w) ?: w else w)
        }
        i = end
    }
    return out.toString()
}
