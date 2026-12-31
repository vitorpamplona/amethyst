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
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import kotlinx.coroutines.CoroutineScope
import okio.Path

/**
 * Not one of DataStore's own web storages. `createWithPath` keeps the values in `sessionStorage`, gone
 * when the tab closes. `WebLocalStorage` stores an **empty** value for anything of 4 KB or more (seen
 * with DataStore 1.3.0 on okio 3.19.0: it calls the old `ByteString.base64()`, which okio's segmented
 * strings no longer override), so one cached contact list wipes the account's settings.
 */
internal actual fun createPreferencesDataStore(
    scope: CoroutineScope,
    migrations: List<DataMigration<Preferences>>,
    corruptionHandler: ReplaceFileCorruptionHandler<Preferences>?,
    produceFile: () -> Path,
): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        storage = OkioStorage(platformFileSystem, PreferencesSerializer, producePath = produceFile),
        corruptionHandler = corruptionHandler,
        migrations = migrations,
        scope = scope,
    )
