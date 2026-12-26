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
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import kotlinx.coroutines.CoroutineScope
import okio.Path

internal actual object PreferencesFiles {
    actual fun open(
        scope: CoroutineScope,
        migrations: List<DataMigration<Preferences>>,
        produceFile: () -> Path,
    ): DataStore<Preferences> =
        PreferenceDataStoreFactory.createWithPath(
            scope = scope,
            migrations = migrations,
            produceFile = produceFile,
        )

    actual fun exists(file: Path): Boolean = platformFileSystem.exists(file)

    actual fun delete(file: Path) = platformFileSystem.delete(file)

    actual fun names(dir: Path): List<String> {
        if (!platformFileSystem.exists(dir)) return emptyList()
        return platformFileSystem.list(dir).map { it.name }
    }
}
