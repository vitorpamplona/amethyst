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
import kotlin.js.JsAny

/** An `Intl.DateTimeFormat`: costly to build, cheap to use. */
internal external interface IntlDateTimeFormat : JsAny

/** The farthest instant a JavaScript `Date` holds; `Intl` throws past it, and events carry any number. */
private const val MAX_JS_EPOCH_MILLIS = 8.64e15

internal fun Long.toJsEpochMillis(): Double = toDouble().coerceIn(-MAX_JS_EPOCH_MILLIS, MAX_JS_EPOCH_MILLIS)

/** Formats in the browser's language and time zone, and starts over when either changes. */
internal class BrowserDateFormat(
    private val optionsJson: String,
) {
    private var key: String? = null
    private var formatter: IntlDateTimeFormat? = null

    fun format(epochMillis: Long): String {
        val current = localeAndOffset()
        val ready =
            formatter?.takeIf { key == current }
                ?: dateTimeFormat(browserLocaleTag(), optionsJson).also {
                    formatter = it
                    key = current
                }
        return formatWith(ready, epochMillis.toJsEpochMillis())
    }
}

/**
 * The `Intl.DateTimeFormat` options, as JSON, for a Unicode date skeleton: each run of a letter is a
 * field, its length the field's width. "j" is the language's own clock; "a" comes with a 12-hour one.
 */
internal fun intlOptionsOf(skeleton: String): String {
    val options = LinkedHashMap<String, String>()
    var i = 0
    while (i < skeleton.length) {
        val letter = skeleton[i]
        var width = 1
        while (i + width < skeleton.length && skeleton[i + width] == letter) width++
        i += width
        val number = if (width == 2) "2-digit" else "numeric"
        when (letter) {
            'y' -> {
                options["year"] = number
            }

            'M', 'L' -> {
                options["month"] =
                    when (width) {
                        1, 2 -> number
                        3 -> "short"
                        4 -> "long"
                        else -> "narrow"
                    }
            }

            'd' -> {
                options["day"] = number
            }

            'E' -> {
                options["weekday"] = if (width == 4) "long" else "short"
            }

            'j' -> {
                options["hour"] = number
            }

            'H' -> {
                options["hour"] = number
                options["hourCycle"] = "h23"
            }

            'h' -> {
                options["hour"] = number
                options["hourCycle"] = "h12"
            }

            'm' -> {
                options["minute"] = "2-digit"
            }

            's' -> {
                options["second"] = "2-digit"
            }
        }
    }
    return options.entries.joinToString(",", "{", "}") { (name, value) -> "\"$name\":\"$value\"" }
}

// The offset stands for the time zone: far cheaper to ask, and the only part that shows.
private fun localeAndOffset(): String = js("globalThis.navigator.language + ' ' + new Date().getTimezoneOffset()")

internal fun dateTimeFormat(
    locale: String,
    optionsJson: String,
): IntlDateTimeFormat = js("new Intl.DateTimeFormat(locale, JSON.parse(optionsJson))")

internal fun formatWith(
    formatter: IntlDateTimeFormat,
    epochMillis: Double,
): String = js("formatter.format(epochMillis)")
