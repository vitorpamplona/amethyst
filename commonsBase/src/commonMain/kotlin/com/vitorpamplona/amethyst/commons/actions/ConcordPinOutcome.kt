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
package com.vitorpamplona.amethyst.commons.actions

/** Why a pin write did or did not publish. Everything but [PUBLISHED] publishes nothing. */
enum class ConcordPinOutcome {
    PUBLISHED,
    ALREADY_PINNED,
    NOT_PINNED,

    /** The head already says what the write would say (a duty already done by someone else). */
    NOTHING_TO_DO,
    NOT_WRITEABLE,

    /** Neither the owner nor a PIN_MESSAGES holder (a banned holder included). */
    NOT_AUTHORIZED,

    /** No Control Plane write key (`control_root`) at this epoch (CORD-02 §2). */
    NO_WRITE_KEY,

    /** The community or channel has not folded yet: there is no list to build on. */
    NOT_FOLDED,

    /** A Private Channel whose current key this account does not hold: the list cannot be sealed. */
    NO_CHANNEL_KEY,

    /** The current list is sealed under a key this client never held — MUST withhold the write. */
    LIST_UNAVAILABLE,

    /** The message's original wrap (and so its seal) is not held, so it cannot be proven. */
    MESSAGE_UNAVAILABLE,

    /** The entry would not verify (not a message or reply, or not openable at its epoch). */
    UNVERIFIABLE,
    TOO_MANY_PINS,
    TOO_LARGE,

    /** The edition was built but no relay acknowledged it, so it may not have landed. */
    NOT_CONFIRMED,
}
