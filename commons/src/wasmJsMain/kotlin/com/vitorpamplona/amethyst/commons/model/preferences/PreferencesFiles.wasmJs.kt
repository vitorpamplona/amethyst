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
package com.vitorpamplona.amethyst.commons.model.preferences

import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.WebLocalStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import okio.Path
import kotlin.js.ExperimentalWasmJsInterop

/**
 * DataStore's own web factory (`createWithPath`) keeps the values in `sessionStorage`, which is gone
 * when the tab closes, under the file's bare name. These are kept in `localStorage`, under the path.
 */
internal actual object PreferencesFiles {
    actual fun open(
        scope: CoroutineScope,
        migrations: List<DataMigration<Preferences>>,
        produceFile: () -> Path,
    ): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            storage = WebLocalStorage(PreferencesSerializer, produceFile().toString()),
            migrations = migrations,
            scope = scope,
        )

    actual fun exists(file: Path): Boolean = localStorageGet(file.toString()) != null

    actual fun delete(file: Path) = localStorageRemove(file.toString())

    actual fun names(dir: Path): List<String> {
        val prefix = "$dir/"
        return (0 until localStorageLength())
            .mapNotNull { localStorageKey(it) }
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }
            .filter { '/' !in it }
    }
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun localStorageGet(key: String): String? = js("window.localStorage.getItem(key)")

@OptIn(ExperimentalWasmJsInterop::class)
private fun localStorageRemove(key: String): Unit = js("window.localStorage.removeItem(key)")

@OptIn(ExperimentalWasmJsInterop::class)
private fun localStorageLength(): Int = js("window.localStorage.length")

@OptIn(ExperimentalWasmJsInterop::class)
private fun localStorageKey(index: Int): String? = js("window.localStorage.key(index)")
