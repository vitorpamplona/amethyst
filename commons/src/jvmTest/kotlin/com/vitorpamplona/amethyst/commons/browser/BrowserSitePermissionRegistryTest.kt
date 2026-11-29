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
package com.vitorpamplona.amethyst.commons.browser

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermission.Decision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BrowserSitePermissionRegistryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private fun store(): DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(scope = scope, produceFile = { File(folder.root, "perms.preferences_pb").toOkioPath() })

    @Test
    fun answersSurviveARestartAndAskRemovesThem() =
        runBlocking {
            val dataStore = store()
            val first = BrowserSitePermissionRegistry(scope).also { it.attach(dataStore) }
            // b's answer and its reset go first, so the state waited for below (a's two answers and
            // nothing else) only exists once every write has landed.
            first.set("https://b.example", BrowserSitePermission.LOCATION, Decision.ALLOW)
            first.set("https://b.example", BrowserSitePermission.LOCATION, Decision.ASK)
            first.set("https://a.example", BrowserSitePermission.CAMERA, Decision.ALLOW)
            first.set("https://a.example", BrowserSitePermission.MICROPHONE, Decision.BLOCK)
            assertEquals(Decision.ALLOW, first.decision("https://a.example", BrowserSitePermission.CAMERA))
            assertEquals(Decision.ASK, first.decision("https://b.example", BrowserSitePermission.LOCATION))
            // Written through: wait until the store holds exactly a's two answers and none of b's. The
            // writes land in order ({b}, {}, {a.camera}, {a.camera, a.microphone}), so that state is
            // the last one. Any wait that an earlier state also satisfies (a count, or this check
            // with a's writes first) lets the restart read a store with writes still to come.
            withTimeout(5_000) {
                while (true) {
                    val keys =
                        dataStore.data
                            .first()
                            .asMap()
                            .keys
                            .map { it.name }
                    if (keys.size == 2 && keys.none { it.startsWith("https://b.example") }) break
                    delay(20)
                }
            }

            val second = BrowserSitePermissionRegistry(scope).also { it.attach(dataStore) }
            withTimeout(5_000) { while (second.decisions.value.isEmpty()) delay(20) }
            assertEquals(
                mapOf("https://a.example" to mapOf(BrowserSitePermission.CAMERA to Decision.ALLOW, BrowserSitePermission.MICROPHONE to Decision.BLOCK)),
                second.decisions.value,
            )
            scope.cancel()
        }

    @Test
    fun withoutAStoreAnswersHoldForTheSession() {
        val registry = BrowserSitePermissionRegistry(scope)
        registry.set("https://a.example", BrowserSitePermission.CAMERA, Decision.BLOCK)
        assertEquals(Decision.BLOCK, registry.decision("https://a.example", BrowserSitePermission.CAMERA))
        scope.cancel()
    }
}
