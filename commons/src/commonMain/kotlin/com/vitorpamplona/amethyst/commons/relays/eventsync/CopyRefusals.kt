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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import androidx.compose.runtime.Immutable

/** The events one destination would not take, and what it said about them. */
@Immutable
data class CopyRefusals(
    /** Refused for good. */
    val count: Int = 0,
    /** Its own words, each with how many events it said them about. The first [MAX_REASONS] it used. */
    val reasons: Map<String, Int> = emptyMap(),
    /** What it says when it asks the app to slow down, if it did: those events are sent again. */
    val rateLimit: String? = null,
) {
    /** What it said most often. */
    val mainReason: String? get() = reasons.maxByOrNull { it.value }?.key

    fun plus(
        message: String,
        forNow: Boolean,
    ): CopyRefusals {
        val words = tidy(message)
        if (forNow) return if (words.isEmpty() || rateLimit == words) this else copy(rateLimit = words)
        val known = reasons[words]
        val isKept = words.isNotEmpty() && (known != null || reasons.size < MAX_REASONS)
        return copy(count = count + 1, reasons = if (isKept) reasons + (words to (known ?: 0) + 1) else reasons)
    }

    companion object {
        /** A relay can word every refusal differently, and a sync can have hundreds of thousands. */
        const val MAX_REASONS = 5
        private const val MAX_LENGTH = 160

        // An event id or a key in the message would make every one of them a reason of its own.
        private val ID = Regex("[0-9a-fA-F]{64}|(?:note|npub|nevent|nprofile)1[02-9ac-hj-np-z]{20,}")
        private val BLANKS = Regex("[\\s\\p{Cc}\\p{Zl}\\p{Zp}]+")

        // Invisible, and some of them turn the text around them the other way.
        private val FORMAT = Regex("\\p{Cf}+")

        /** [message] on one line, short, and without what differs from event to event. */
        fun tidy(message: String): String =
            message
                .take(MAX_LENGTH * 4)
                .replace(FORMAT, "")
                .replace(ID, "…")
                .replace(BLANKS, " ")
                .trim()
                .let { if (it.length > MAX_LENGTH) it.take(MAX_LENGTH) + "…" else it }
    }
}
