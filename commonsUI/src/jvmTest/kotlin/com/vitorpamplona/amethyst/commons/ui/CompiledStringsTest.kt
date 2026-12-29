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
package com.vitorpamplona.amethyst.commons.ui

import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.allStringResources
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.getString
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reads the real compiled files, so a new format in the library fails here first. */
@OptIn(ExperimentalResourceApi::class)
class CompiledStringsTest {
    private val before: Locale = Locale.getDefault()

    @BeforeTest
    fun spainSpanish() = Locale.setDefault(Locale.forLanguageTag("es-ES"))

    @AfterTest
    fun restore() = Locale.setDefault(before)

    private suspend fun read(folder: String) = Res.readBytes("$folder/strings.commonMain.cvr")

    @Test
    fun givesWhatTheLibraryGives() =
        runTest {
            val strings = CompiledStrings(listOf(read("values"), read("values-es"), read("values-es-rES")))
            val all = Res.allStringResources
            assertTrue(all.size > 1_000)
            for ((key, resource) in all) assertEquals(getString(resource), strings[key], key)
        }

    @Test
    fun ignoresWhatIsNotACompiledFile() {
        val strings = CompiledStrings(listOf("<html>string|a|YQ==".encodeToByteArray()))
        assertTrue(strings.isEmpty)
        assertNull(strings["a"])
    }
}
