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

/** `Intl` can name a language but not list them, so every two- and three-letter code is asked for. */
actual fun availableLanguages(): List<LanguageOption> =
    namedLanguages(browserLocale())
        .split('\n')
        .filter { it.isNotEmpty() }
        .map { LanguageOption(it.substringBefore('\t'), it.substringAfter('\t')) }

actual fun languageDisplayName(tag: String): String = languageName(browserLocale(), tag.replace('_', '-')) ?: tag

actual fun languageNameOnly(tag: String): String = languageName(browserLocale(), tag.substringBefore('-').substringBefore('_')) ?: ""

/** Null for a malformed tag, or a language the browser has no name for. */
private fun languageName(
    locale: String,
    tag: String,
): String? =
    js(
        """(() => {
            try {
                return new Intl.DisplayNames(locale, { type: 'language', languageDisplay: 'standard', fallback: 'none' }).of(tag) || null
            } catch (e) {
                return null
            }
        })()""",
    )

/**
 * One `code<tab>name` line per language the browser has its own locale data for. Codes `Intl` rewrites
 * to another (`iw`, now `he`) are left out, so no language comes twice.
 */
private fun namedLanguages(locale: String): String =
    js(
        """(() => {
            const names = new Intl.DisplayNames(locale, { type: 'language', languageDisplay: 'standard', fallback: 'none' })
            const letters = 'abcdefghijklmnopqrstuvwxyz'
            const codes = []
            for (const a of letters) for (const b of letters) {
                codes.push(a + b)
                for (const c of letters) codes.push(a + b + c)
            }
            return Intl.DateTimeFormat.supportedLocalesOf(codes)
                .filter((code, index, all) => /^[a-z]{2,3}$/.test(code) && all.indexOf(code) === index)
                .map(code => [code, names.of(code)])
                .filter(entry => entry[1])
                .map(entry => entry.join('\t'))
                .join('\n')
        })()""",
    )
