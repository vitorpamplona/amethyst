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

package com.vitorpamplona.amethyst.commons.util

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

// The browser's own formatting (ECMA-402 `Intl`), in the user's first browser language.

internal external interface IntlNumberFormat : JsAny

internal external interface IntlDateFormat : JsAny

/**
 * The BCP 47 tag of the browser's first language. `Intl`'s own default stands in when the browser
 * names none, or one `Intl` refuses (a headless Chrome on Linux says `en-US@posix`).
 */
internal fun browserLocale(): String =
    js(
        """(() => {
            try {
                const tag = Intl.getCanonicalLocales(globalThis.navigator.language)[0]
                if (tag) return tag
            } catch (e) {}
            return new Intl.DateTimeFormat().resolvedOptions().locale
        })()""",
    )

/** The country of [browserLocale] ("US"), or null when the browser names a language alone. */
internal fun browserRegion(locale: String): String? = js("new Intl.Locale(locale).region || null")

/** Rounds half-even, as `java.text` does, and always groups when [grouping]. */
internal fun intlNumberFormat(
    locale: String,
    minIntegerDigits: Int,
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
): IntlNumberFormat =
    js(
        """new Intl.NumberFormat(locale, {
            minimumIntegerDigits: minIntegerDigits,
            minimumFractionDigits: minFractionDigits,
            maximumFractionDigits: maxFractionDigits,
            useGrouping: grouping,
            roundingMode: 'halfEven'
        })""",
    )

internal fun intlFormat(
    format: IntlNumberFormat,
    value: Double,
): String = js("format.format(value)")

/** A Long crosses to JS as a BigInt, so no digit is lost above 2^53. */
internal fun intlFormat(
    format: IntlNumberFormat,
    value: Long,
): String = js("format.format(value)")

/** [value] without the lone zero before its decimal mark: ".25" for 0.25. */
internal fun intlFormatWithoutLeadingZero(
    format: IntlNumberFormat,
    value: Double,
): String =
    js(
        """(() => {
            const parts = format.formatToParts(value)
            const integer = parts.filter(p => p.type === 'integer').map(p => p.value).join('')
            const zero = format.formatToParts(0).find(p => p.type === 'integer').value
            const drop = integer === zero && parts.some(p => p.type === 'fraction')
            return parts.filter(p => !(drop && p.type === 'integer')).map(p => p.value).join('')
        })()""",
    )

internal fun intlDecimalSeparator(locale: String): String = js("(new Intl.NumberFormat(locale).formatToParts(1.5).find(p => p.type === 'decimal') || { value: '.' }).value")

/** [optionsJson]: the `Intl.DateTimeFormat` options, as JSON. */
internal fun intlDateFormat(
    locale: String,
    optionsJson: String,
): IntlDateFormat = js("new Intl.DateTimeFormat(locale, JSON.parse(optionsJson))")

/** [epochMillis] comes from [jsEpochMillis]: `Intl` throws on an instant outside its range. */
internal fun intlFormat(
    format: IntlDateFormat,
    epochMillis: Double,
): String = js("format.format(epochMillis)")

/** The largest instant a JS `Date` holds, either side of 1970. */
private const val MAX_JS_EPOCH_MILLIS = 8.64e15

/** [epochSeconds] as a JS time value, clamped to what a `Date` holds: events carry any number. */
internal fun jsEpochMillis(epochSeconds: Long): Double = (epochSeconds * 1000.0).coerceIn(-MAX_JS_EPOCH_MILLIS, MAX_JS_EPOCH_MILLIS)
