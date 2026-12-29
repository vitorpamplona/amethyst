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
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreNotificationSettingsTest {
    @get:Rule val folder = TemporaryFolder()

    /** One launch over the shared file: [early] runs before the file has been read, [later] after. */
    private fun TestScope.session(
        early: DataStoreNotificationSettings.() -> Unit = {},
        later: DataStoreNotificationSettings.() -> Unit = {},
    ): DataStoreNotificationSettings {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("settings.preferences_pb") }
        val settings = DataStoreNotificationSettings(store, scope, KindToggles(dm = true))
        settings.early()
        advanceUntilIdle()
        settings.later()
        advanceUntilIdle()
        scope.cancel()
        advanceUntilIdle()
        return settings
    }

    @Test
    fun startsOffWithTheGivenKinds() =
        runTest {
            val settings = session()
            assertFalse(settings.enabled.value)
            assertFalse(settings.wasExplicitlyDisabled())
            assertEquals(KindToggles(dm = true), settings.kinds.value)
        }

    @Test
    fun everythingComesBackInTheNextLaunch() =
        runTest {
            session(later = {
                setEnabled(true)
                setPreviewInToast(true)
                setKindToggle(NotifKind.DM, false)
                setManualDndUntil(500)
            })
            val settings = session()
            assertTrue(settings.enabled.value)
            assertTrue(settings.previewInToast.value)
            assertEquals(KindToggles(dm = false), settings.kinds.value)
            assertEquals(500, settings.dnd.value.manualUntilEpochSec)

            session(later = {
                setEnabled(false)
                setManualDndUntil(null)
            })
            val off = session()
            assertTrue(off.wasExplicitlyDisabled())
            assertEquals(DndState(), off.dnd.value)
        }

    @Test
    fun aChangeMadeBeforeTheFileIsReadWins() =
        runTest {
            session(later = {
                setEnabled(true)
                setPreviewInToast(true)
            })
            val settings = session(early = { setEnabled(false) })
            assertFalse(settings.enabled.value)
            assertTrue(settings.previewInToast.value)
            assertFalse(session().enabled.value)
        }

    @Test
    fun whatWasReadBeforehandAppliesAtOnce() =
        runTest {
            session(later = {
                setEnabled(true)
                setPreviewInToast(true)
            })
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            val store = PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("settings.preferences_pb") }
            val settings = DataStoreNotificationSettings(store, scope, KindToggles(dm = true), DataStoreNotificationSettings.read(store))
            assertTrue(settings.enabled.value)
            assertTrue(settings.previewInToast.value)
            assertEquals(KindToggles(dm = true), settings.kinds.value)
            scope.cancel()
        }
}
