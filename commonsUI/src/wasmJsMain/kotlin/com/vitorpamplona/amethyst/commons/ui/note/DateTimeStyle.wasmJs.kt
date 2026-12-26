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

package com.vitorpamplona.amethyst.commons.ui.note

import com.vitorpamplona.amethyst.commons.ui.platform.browserLocaleTag
import kotlin.js.ExperimentalWasmJsInterop

private fun DateTimeStyle.intlName(): String? =
    when (this) {
        DateTimeStyle.NONE -> null
        DateTimeStyle.SHORT -> "short"
        DateTimeStyle.MEDIUM -> "medium"
        DateTimeStyle.LONG -> "long"
    }

private fun optionsOf(
    date: DateTimeStyle,
    time: DateTimeStyle,
): String =
    listOfNotNull(
        date.intlName()?.let { "\"dateStyle\":\"$it\"" },
        time.intlName()?.let { "\"timeStyle\":\"$it\"" },
    ).joinToString(",", "{", "}")

private val formats = HashMap<Pair<DateTimeStyle, DateTimeStyle>, BrowserDateFormat>()

actual fun formatDateTime(
    epochMillis: Long,
    date: DateTimeStyle,
    time: DateTimeStyle,
): String {
    if (date == DateTimeStyle.NONE && time == DateTimeStyle.NONE) return ""
    return formats.getOrPut(date to time) { BrowserDateFormat(optionsOf(date, time)) }.format(epochMillis)
}

actual fun formatDateTimeInZone(
    epochMillis: Long,
    date: DateTimeStyle,
    time: DateTimeStyle,
    zoneId: String,
): String? {
    if (zoneId.isEmpty()) return null
    val formatter = dateTimeFormatInZone(browserLocaleTag(), optionsOf(date, time), zoneId) ?: return null
    if (date == DateTimeStyle.NONE && time == DateTimeStyle.NONE) return ""
    return formatWith(formatter, epochMillis.toJsEpochMillis())
}

/** Null for a zone the browser doesn't know. */
private fun dateTimeFormatInZone(
    locale: String,
    optionsJson: String,
    zoneId: String,
): IntlDateTimeFormat? =
    js(
        """(() => {
            try {
                return new Intl.DateTimeFormat(locale, Object.assign(JSON.parse(optionsJson), { timeZone: zoneId }))
            } catch (e) {
                return null
            }
        })()""",
    )
