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

private var listed: Pair<String, List<LanguageOption>>? = null

/**
 * `Intl` can name a language but not list them, so codes are asked for: every two-letter one, and the
 * three-letter ones browsers have locale data for ([THREE_LETTER_CODES]; all 17,576 would take half a
 * second of the page's thread).
 */
actual fun availableLanguages(): List<LanguageOption> {
    val locale = browserLocale()
    listed?.let { (listedFor, languages) -> if (listedFor == locale) return languages }
    return namedLanguages(locale, THREE_LETTER_CODES)
        .split('\n')
        .filter { it.isNotEmpty() }
        .map { LanguageOption(it.substringBefore('\t'), it.substringAfter('\t')) }
        .also { listed = locale to it }
}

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
private fun namedLanguages(
    locale: String,
    threeLetterCodes: String,
): String =
    js(
        """(() => {
            const names = new Intl.DisplayNames(locale, { type: 'language', languageDisplay: 'standard', fallback: 'none' })
            const letters = 'abcdefghijklmnopqrstuvwxyz'
            const codes = threeLetterCodes.split(' ')
            for (const a of letters) for (const b of letters) codes.push(a + b)
            return Intl.DateTimeFormat.supportedLocalesOf(codes)
                .filter((code, index, all) => /^[a-z]{2,3}$/.test(code) && all.indexOf(code) === index)
                .map(code => [code, names.of(code)])
                .filter(entry => entry[1])
                .map(entry => entry.join('\t'))
                .join('\n')
        })()""",
    )

private const val THREE_LETTER_CODES =
    "agq ars asa ast bas bem bez bgc bho blo brx bua luy ccp ceb cgg chr ckb syr csw " +
        "dav doi dje dsb dua dyo ebu ewo fil fur gaa kok gsw guz haw hsb jgo jmc kab kam " +
        "kde kea kgp khq kkj kln ksb ksf ksh kxv lag lij lkt lmo lrc luo mai mas mer mfe " +
        "mgh mgo mni mua raj mzn naq nds nmg nnh nqo nso nus nyn pcm pms prg rof rwk sah " +
        "saq sat sbp scn seh ses shi shn smn szl teo tok twq tyv tzm vai vec vmw vun wae " +
        "xnr xog yav yrl yue zgh"
