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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.ConnectionLimit
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertTrue

/** Renders the notices about a browser's connection limit, light and dark, to `commonsUI/build/connection-limit/`. */
class ConnectionLimitNoticeRenderTest {
    private val out = File("build/connection-limit").apply { mkdirs() }

    private fun render(
        name: String,
        widthDp: Int,
        heightDp: Int = 1700,
        fontScale: Float = 1f,
    ) {
        listOf(false, true).forEach { dark ->
            val density = 1.5f
            val scene =
                ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density, fontScale)) {
                    AmethystPreviewTheme(dark = dark) {
                        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ConnectionLimit.Cause.entries.forEach { ConnectionLimitBanner(ConnectionLimit(30, 0, it), onDismiss = {}) }
                                ConnectionLimit.Cause.entries
                                    .dropLast(1)
                                    .forEach { ConnectionLimitBanner(ConnectionLimit(30, 0, it), onDismiss = {}, startsOpen = true) }
                                ConnectionLimit.Cause.entries.forEach { ConnectionLimitCard(ConnectionLimit(30, 28, it)) }
                            }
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

    @Test
    fun phone() = render("phone", 412)

    @Test
    fun wide() = render("wide", 700)

    @Test
    fun narrowWithLargeText() = render("narrow-large-text", 340, heightDp = 2600, fontScale = 1.5f)

    @Test
    fun inGerman() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            render("german", 412)
        } finally {
            Locale.setDefault(before)
        }
    }
}
