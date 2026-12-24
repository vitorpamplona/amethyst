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
package com.vitorpamplona.amethyst.commons.util

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** A run with its own data folder keeps its app data there, not in the user's. */
class AppDataDirTest {
    private fun <T> withDataDir(
        value: String?,
        block: () -> T,
    ): T {
        val before = System.getProperty(DATA_DIR_PROPERTY)
        if (value == null) System.clearProperty(DATA_DIR_PROPERTY) else System.setProperty(DATA_DIR_PROPERTY, value)
        try {
            return block()
        } finally {
            if (before == null) System.clearProperty(DATA_DIR_PROPERTY) else System.setProperty(DATA_DIR_PROPERTY, before)
        }
    }

    @Test
    fun followsTheRunsDataFolder() {
        val profile = File(System.getProperty("java.io.tmpdir"), "amethyst-profile-test")
        assertEquals(profile, withDataDir(profile.path) { appDataDir })
    }

    @Test
    fun theUsersFolderWithoutOne() {
        val default = withDataDir(null) { appDataDir }
        assertNotEquals(File(""), default)
        assertEquals(default, withDataDir("  ") { appDataDir })
    }
}
