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
package com.vitorpamplona.amethyst.commons.ui.settings

import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.account_settings
import com.vitorpamplona.amethyst.commons.resources.relays
import com.vitorpamplona.amethyst.commons.resources.translations
import com.vitorpamplona.amethyst.commons.resources.translations_search_keywords
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The settings search only sees row titles and their keywords, not the screens behind them. The
 * "Translations" row opens the Translations settings, which hold the download policy of the
 * translation models, so that option has to be findable through the row's keywords, with the real
 * English strings.
 */
class TranslationsSearchKeywordsTest {
    private val catalog =
        listOf(
            SettingsCategory(
                titleRes = Res.string.account_settings,
                entries =
                    listOf(
                        SettingsEntry(
                            titleRes = Res.string.translations,
                            icon = SettingsIcon.Painter(Res.drawable.relays, 0),
                            keywordsRes = Res.string.translations_search_keywords,
                            onClick = {},
                        ),
                    ),
            ),
        )

    private fun matchingRows(query: String): Int =
        runBlocking {
            val labels =
                listOf(Res.string.account_settings, Res.string.translations, Res.string.translations_search_keywords)
                    .associateWith { getString(it) }
            filterSettings(catalog, query) { labels.getValue(it) }.sumOf { it.entries.size }
        }

    @Test
    fun theModelDownloadPolicyIsFoundByTheNameOfItsRow() {
        assertEquals(1, matchingRows("Translation Models"))
    }

    @Test
    fun andByWhatItIsAbout() {
        listOf("download models", "offline translation", "wi-fi", "mobile data").forEach { query ->
            assertEquals("searching \"$query\"", 1, matchingRows(query))
        }
    }
}
