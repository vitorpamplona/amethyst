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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.ConnectionLimit
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.settings.RelaysByJob
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.RelayCheckupSamples
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the relay settings on a phone and on a wide window, light and dark, to
 * `commonsUI/build/relay-settings/`: with problems, all healthy, being checked, and for an account
 * with no list of its own.
 */
class RelaySettingsRenderTest {
    private val out = File("build/relay-settings").apply { mkdirs() }

    /** The lists a finished sample report checked. */
    private fun listsOf(checkup: RelayCheckupState): RelaysByJob =
        RelayJob.entries.associateWith { job ->
            job.role
                ?.let { role: RelayRole ->
                    checkup.relays.values
                        .filter { role in it.roles }
                        .map { it.relay }
                }.orEmpty()
        }

    private fun render(
        name: String,
        widthDp: Int,
        heightDp: Int,
        state: RelaySettingsUiState,
        fontScale: Float = 1f,
        connectionLimit: ConnectionLimit? = null,
    ) {
        listOf(false, true).forEach { dark ->
            val density = 1.5f
            val scene =
                ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density, fontScale)) {
                    AmethystPreviewTheme(dark = dark) {
                        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                            RelaySettingsContent(state, connected = 7, wanted = 12, actions = RelaySettingsActions(), connectionLimit = connectionLimit) { _, _ -> }
                        }
                    }
                }
            try {
                var image = scene.render(0)
                repeat(5) { image = scene.render(it * 16_000_000L) }
                val file = File(out, name + (if (dark) "-dark" else "-light") + ".png")
                file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
                assertTrue(file.length() > 10_000, "nothing rendered to $file")
            } finally {
                scene.close()
            }
        }
    }

    private fun renderBoth(
        name: String,
        state: RelaySettingsUiState,
        connectionLimit: ConnectionLimit? = null,
    ) {
        render("$name-phone", 412, 1500, state, connectionLimit = connectionLimit)
        render("$name-wide", 1240, 860, state, connectionLimit = connectionLimit)
    }

    @Test
    fun withProblems() {
        val checkup = RelayCheckupSamples.doneWithProblems()
        renderBoth("problems", RelaySettingsUiState(listsOf(checkup), emptyMap(), checkup))
    }

    @Test
    fun narrowPhoneWithLargeText() {
        val checkup = RelayCheckupSamples.doneWithProblems()
        render("problems-narrow-large-text", 360, 1700, RelaySettingsUiState(listsOf(checkup), emptyMap(), checkup), fontScale = 1.3f)
    }

    @Test
    fun allHealthy() {
        val checkup = RelayCheckupSamples.doneAllGood()
        renderBoth("healthy", RelaySettingsUiState(listsOf(checkup), emptyMap(), checkup))
    }

    @Test
    fun limitedByTheBrowser() {
        val checkup = RelayCheckupSamples.doneAllGood()
        renderBoth("limited", RelaySettingsUiState(listsOf(checkup), emptyMap(), checkup), ConnectionLimit(30, 12, ConnectionLimit.Cause.BRAVE_SHIELDS))
    }

    @Test
    fun beingChecked() {
        val checkup = RelayCheckupSamples.running()
        renderBoth("running", RelaySettingsUiState(listsOf(checkup), emptyMap(), checkup))
    }

    @Test
    fun noListsYet() {
        val defaults = RelayJob.entries.filter { it.defaults.isNotEmpty() }.associateWith { it.defaults.toSet() }
        renderBoth("new-account", RelaySettingsUiState(RelayJob.entries.associateWith { emptyList() }, defaults, RelayCheckupState()))
    }
}
