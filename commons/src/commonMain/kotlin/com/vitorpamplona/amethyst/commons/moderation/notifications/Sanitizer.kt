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
package com.vitorpamplona.amethyst.commons.moderation.notifications

private val CONTROL_CHARS = Regex("\\p{Cntrl}")
private val RTL_OVERRIDES = Regex("[\u202A-\u202E\u2066-\u2069]")
private val ZERO_WIDTH = Regex("[\u200B-\u200D\uFEFF]")
private val WHITESPACE = Regex("\\s+")
private val URL_PATTERN = Regex("https?://\\S+")

fun sanitizeForToast(
    raw: String,
    maxLen: Int = 120,
): String =
    raw
        .replace(CONTROL_CHARS, " ")
        .replace(RTL_OVERRIDES, "")
        .replace(ZERO_WIDTH, "")
        .replace(WHITESPACE, " ")
        .trim()
        .take(maxLen)

fun sanitizeTitleForToast(
    displayName: String,
    maxLen: Int = 60,
): String =
    sanitizeForToast(displayName, maxLen)
        .replace(URL_PATTERN, "")
        .trim()

// Bidi embeddings/overrides/isolates and the invisible direction marks (LRM, RLM, ALM).
private val BIDI_CONTROLS = Regex("[\u202A-\u202E\u2066-\u2069\u200E\u200F\u061C]")

// Zero-width characters other than the joiner: U+200D glues emoji sequences (a family, a flag
// with a modifier) and is kept so a reaction emoji still renders as one glyph.
private val INVISIBLE_NON_JOINER = Regex("[\u200B\u200C\u2060\uFEFF]")

// Every control character except the line feed, which bodies keep as a line break.
private val CONTROL_EXCEPT_NEWLINE = Regex("[\u0000-\u0009\u000B-\u001F\u007F-\u009F]")
private val HORIZONTAL_SPACE = Regex("[\\t\\x0B\\f\\r \u00A0\u2028\u2029]+")
private val NEWLINE_RUNS = Regex("\\s*\\n\\s*")

/** Longest title an OS notification gets from attacker-written text (a display name, a reaction). */
const val NOTIFICATION_TITLE_MAX_LEN = 80

/** Longest body an OS notification gets; the full text is one tap away. */
const val NOTIFICATION_BODY_MAX_LEN = 1000

/**
 * Cuts [text] to at most [maxLen] chars without leaving half of a surrogate pair at the end,
 * which some notification renderers draw as a replacement box.
 */
private fun takeWithoutSplittingSurrogates(
    text: String,
    maxLen: Int,
): String {
    if (text.length <= maxLen) return text
    val end = if (maxLen > 0 && text[maxLen - 1].isHighSurrogate()) maxLen - 1 else maxLen
    return text.substring(0, end).trimEnd() + "…"
}

/**
 * An OS notification title built from text others wrote (names, reaction content): one line, no
 * control or direction-override characters that could disguise what it says, at most [maxLen].
 */
fun sanitizeNotificationTitle(
    raw: String,
    maxLen: Int = NOTIFICATION_TITLE_MAX_LEN,
): String =
    takeWithoutSplittingSurrogates(
        raw
            .replace(BIDI_CONTROLS, "")
            .replace(INVISIBLE_NON_JOINER, "")
            .replace(CONTROL_CHARS, " ")
            .replace(WHITESPACE, " ")
            .trim(),
        maxLen,
    )

/**
 * An OS notification body built from text others wrote: direction overrides and control
 * characters removed, every run of blank lines collapsed into one line break, at most [maxLen].
 */
fun sanitizeNotificationBody(
    raw: String,
    maxLen: Int = NOTIFICATION_BODY_MAX_LEN,
): String =
    takeWithoutSplittingSurrogates(
        raw
            .replace(BIDI_CONTROLS, "")
            .replace(INVISIBLE_NON_JOINER, "")
            .replace(CONTROL_EXCEPT_NEWLINE, " ")
            .replace(HORIZONTAL_SPACE, " ")
            .replace(NEWLINE_RUNS, "\n")
            .trim(),
        maxLen,
    )

/** Longest text a reaction may show as its symbol; anything longer is not an emoji. */
private const val REACTION_SYMBOL_MAX_LEN = 16

/**
 * What a kind-7 reaction's [content] may show in a notification: the emoji itself when it is one
 * short run of symbols, else null (the caller shows its plain like glyph). Letters and digits are
 * never shown, so a reaction cannot write a sentence into the title.
 */
fun reactionSymbolForNotification(content: String): String? {
    val cleaned = sanitizeNotificationTitle(content, Int.MAX_VALUE)
    if (cleaned.isEmpty() || cleaned.length > REACTION_SYMBOL_MAX_LEN) return null
    if (cleaned.any { it.isLetterOrDigit() || it.isWhitespace() }) return null
    return cleaned
}
