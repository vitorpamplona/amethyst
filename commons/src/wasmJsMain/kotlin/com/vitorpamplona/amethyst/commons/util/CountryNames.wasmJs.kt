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

/** `Intl` can name a country but not list them, so every two-letter code is asked for. */
actual fun countryCodes(): List<String> = namedCountries().split(' ').filter { it.isNotEmpty() }

actual fun countryDisplayName(code: String): String = countryName(browserLocale(), code) ?: code

actual fun deviceCountry(): String? = browserLocale().substringAfterLast('-', "").takeIf { it.length == 2 }?.uppercase()

private fun countryName(
    locale: String,
    code: String,
): String? =
    js(
        """(() => {
            try {
                return new Intl.DisplayNames(locale, { type: 'region', fallback: 'none' }).of(code) || null
            } catch (e) {
                return null
            }
        })()""",
    )

/** Regions that aren't countries, and codes `Intl` rewrites to another one, are left out. */
private fun namedCountries(): String =
    js(
        """(() => {
            const names = new Intl.DisplayNames('en', { type: 'region', fallback: 'none' })
            const letters = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'
            const skip = ['EU', 'EZ', 'UN', 'QO', 'XA', 'XB', 'ZZ']
            const found = []
            for (const a of letters) for (const b of letters) {
                const code = a + b
                if (skip.includes(code) || !names.of(code)) continue
                if (Intl.getCanonicalLocales('und-' + code)[0] !== 'und-' + code) continue
                found.push(code)
            }
            return found.join(' ')
        })()""",
    )
