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

/**
 * Where this desktop OS keeps per-user application data, or the folder `-Damethyst.dataDir=...`
 * names when a run sets one.
 *
 * One definition, so the key file, the preference stores and anything else
 * persistent land together rather than each picking their own convention. A run with its own data
 * folder (a second profile, `tools/desktop-run`) keeps all of it there: otherwise it would share
 * the user's preference key, their assistant's conversation and their coding-agent checkouts.
 */
val appDataDir: File
    get() = runDataDir ?: osAppDataDir

/** The folder `-Damethyst.dataDir=...` names, or null when the run keeps the user's. */
val runDataDir: File?
    get() = System.getProperty(DATA_DIR_PROPERTY)?.takeIf { it.isNotBlank() }?.let { File(it) }

/** Where this desktop OS keeps the user's application data, whatever folder the run names. */
val osAppDataDir: File
    get() {
        val home = System.getProperty("user.home") ?: "."
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when {
            os.contains("mac") || os.contains("darwin") -> {
                File(home, "Library/Application Support/Amethyst")
            }

            os.contains("win") -> {
                File(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "Amethyst")
            }

            else -> {
                File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "amethyst")
            }
        }
    }

/** The system property a run sets to keep its files apart from the user's. */
const val DATA_DIR_PROPERTY = "amethyst.dataDir"
