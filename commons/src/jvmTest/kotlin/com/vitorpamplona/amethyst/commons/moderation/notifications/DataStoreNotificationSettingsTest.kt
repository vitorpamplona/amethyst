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
package com.vitorpamplona.amethyst.commons.moderation.notifications

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The switches survive a restart: one launch sets them, the next reads them back. */
@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreNotificationSettingsTest {
    @get:Rule val folder = TemporaryFolder()

    private suspend fun TestScope.launchApp(use: (DataStoreNotificationSettings) -> Unit) {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("shared_settings.preferences_pb") }
        use(DataStoreNotificationSettings(DataStoreNotificationSettings.load(store), store, scope, KindToggles(dm = true)))
        advanceUntilIdle()
        scope.cancel()
        advanceUntilIdle()
    }

    @Test
    fun notificationsStartOffAndKeepWhatTheUserChose() =
        runTest(StandardTestDispatcher()) {
            launchApp {
                assertFalse(it.enabled.value)
                assertFalse(it.previewInToast.value)
                assertFalse("never touched is not a refusal", it.wasExplicitlyDisabled())
                assertTrue(it.kinds.value.dm)
                it.setEnabled(true)
                it.setPreviewInToast(true)
            }
            launchApp {
                assertTrue(it.enabled.value)
                assertTrue(it.previewInToast.value)
                it.setEnabled(false)
            }
            launchApp {
                assertFalse(it.enabled.value)
                assertTrue(it.wasExplicitlyDisabled())
                assertEquals(DndState(), it.dnd.value)
            }
        }
}
