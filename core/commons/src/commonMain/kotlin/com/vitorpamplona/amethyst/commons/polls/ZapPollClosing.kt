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
package com.vitorpamplona.amethyst.commons.polls

/**
 * Whether a zap poll (NIP-69, kind 6969) no longer takes votes. Its `closed_at` is a unix
 * timestamp, as the composer writes it and the open/closed poll feeds read it; early polls wrote a
 * number of days after the poll's [createdAt] instead, so a value too small to be a date is read
 * that way, with two minutes a day of leeway for zaps to propagate.
 */
fun isZapPollClosed(
    closedAt: Long,
    createdAt: Long,
    now: Long,
): Boolean = if (closedAt > TIMESTAMP_FLOOR) closedAt < now else createdAt + closedAt * (DAY + ZAP_LEEWAY) < now

/** 2001-09-09: below it, `closed_at` is a number of days, not a date. */
private const val TIMESTAMP_FLOOR = 1_000_000_000L
private const val DAY = 86_400L
private const val ZAP_LEEWAY = 120L
