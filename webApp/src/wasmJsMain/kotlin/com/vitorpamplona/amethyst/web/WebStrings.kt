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
package com.vitorpamplona.amethyst.web

import androidx.compose.ui.text.intl.Locale
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.ui.CompiledStrings
import com.vitorpamplona.amethyst.commons.ui.stringsReadAhead
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.MissingResourceException

/**
 * Reads the browser's language into [stringsReadAhead]. A language changed while the page is open
 * applies on the next visit. The browser logs a 404 for a language or region without its own file.
 */
internal suspend fun readStringsAhead() =
    coroutineScope {
        val locale = Locale.current
        val folders = listOf("values", "values-${locale.language}", "values-${locale.language}-r${locale.region}")
        val files = folders.map { async { stringsIn(it) } }.awaitAll().filterNotNull()
        stringsReadAhead = CompiledStrings(files).takeUnless { it.isEmpty }
    }

@OptIn(ExperimentalResourceApi::class)
private suspend fun stringsIn(folder: String): ByteArray? =
    try {
        Res.readBytes("$folder/strings.commonMain.cvr")
    } catch (_: MissingResourceException) {
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("WebStrings", "Could not read $folder", e)
        null
    }
