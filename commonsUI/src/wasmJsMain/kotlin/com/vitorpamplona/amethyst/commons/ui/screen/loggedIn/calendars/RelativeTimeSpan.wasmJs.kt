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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars

import com.vitorpamplona.amethyst.commons.ui.platform.browserLocaleTag
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.math.abs

private const val MINUTE = 60L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR
private const val WEEK = 7 * DAY
private const val MONTH = 30 * DAY
private const val YEAR = 365 * DAY

actual suspend fun relativeTimeSpan(
    targetSeconds: Long,
    nowSeconds: Long,
    dayResolution: Boolean,
): String {
    val span =
        if (dayResolution) {
            (targetSeconds.floorDiv(DAY) - nowSeconds.floorDiv(DAY)) * DAY
        } else {
            targetSeconds - nowSeconds
        }
    val length = abs(span)
    val (unit, seconds) =
        when {
            length >= YEAR -> "year" to YEAR
            length >= MONTH -> "month" to MONTH
            length >= WEEK -> "week" to WEEK
            length >= DAY || dayResolution -> "day" to DAY
            length >= HOUR -> "hour" to HOUR
            length >= MINUTE -> "minute" to MINUTE
            else -> "second" to 1L
        }
    return relativeTime(browserLocaleTag(), (span / seconds).toDouble(), unit)
}

private fun relativeTime(
    locale: String,
    value: Double,
    unit: String,
): String = js("new Intl.RelativeTimeFormat(locale, { numeric: 'auto', style: 'short' }).format(value, unit)")
