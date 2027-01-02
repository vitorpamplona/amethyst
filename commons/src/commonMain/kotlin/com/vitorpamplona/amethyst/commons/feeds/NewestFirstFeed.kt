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
package com.vitorpamplona.amethyst.commons.feeds

import com.vitorpamplona.amethyst.commons.model.Note

/**
 * A feed that can hand its notes over newest first, checking each one only when it is asked for.
 * Whoever fills a screen from it stops when the screen is full, so an account with years of
 * notifications pays for the newest few hundred, not for a check of every one.
 */
interface NewestFirstFeed {
    /** The same notes [FeedFilter.feed] returns, or null when they can't be walked in date order yet. */
    fun newestFirst(): NewestFirstNotes?
}

/**
 * @property standing notes that belong on the feed whatever their date (an unanswered invite).
 * @property dated the others, newest first. A note may come twice, or also be in [standing].
 */
class NewestFirstNotes(
    val standing: List<Note>,
    val dated: Sequence<DatedNote>,
)
