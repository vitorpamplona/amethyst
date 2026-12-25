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
package com.vitorpamplona.amethyst.desktop.platform

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.devices.desktop.DesktopBackend
import com.vitorpamplona.amethyst.commons.devices.desktop.OffscreenDriver
import com.vitorpamplona.amethyst.commons.devices.desktop.OffscreenProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.awt.Component
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A Compose window drawn off screen, found and driven the way the device panel and agents do. */
class OffscreenHostTest {
    @Test
    fun aWindowDrawnOffScreenIsListedShownAndDriven() {
        val registry = Files.createTempDirectory("offscreen").toFile()
        var clicks by mutableStateOf(0)
        var text by mutableStateOf("")
        val focus = FocusRequester()
        val host =
            OffscreenHost("Test window", 400, 300, object : Component() {}, registry) {
                Column {
                    Button(onClick = { clicks++ }, modifier = Modifier.size(200.dp, 60.dp)) { Text("Press") }
                    // Deprecated: the TextFieldState overload holds text and selection differently: not a drop-in.
                    @Suppress("DEPRECATION")
                    BasicTextField(text, { text = it }, Modifier.size(300.dp, 40.dp).focusRequester(focus))
                }
            }
        host.start()
        try {
            runBlocking {
                // Listed by the panel's backend from the registration.
                val listed = DesktopBackend(findRuntime = { null }, offscreenDir = registry).refresh().devices
                assertEquals(listOf("Test window"), listed.map { it.name })
                val reg = OffscreenProtocol.json.decodeFromString(OffscreenProtocol.Registration.serializer(), registry.listFiles()!!.single().readText())
                val driver = OffscreenDriver(listed.single().serial, reg.port, reg.token)

                assertEquals(400, driver.screenSize().width)
                Thread.sleep(300)
                assertNotNull(ImageIO.read(driver.screenshotPng().inputStream()))

                driver.tap(100, 30)
                waitUntil("clicks=$clicks") { clicks == 1 }

                // Focus as a click would give it, then type as a keyboard would.
                withContext(Dispatchers.Main) { focus.requestFocus() }
                driver.type("hi there")
                waitUntil("text=[$text]") { text == "hi there" }
            }
        } finally {
            host.close()
        }
        assertTrue(registry.listFiles().isNullOrEmpty(), "the window unregisters when it closes")
    }

    @Test
    fun closingFromAnotherThreadWaitsForTheFrameBeingDrawn() {
        val registry = Files.createTempDirectory("offscreen").toFile()
        val drawing = CountDownLatch(1)
        val drawn = AtomicBoolean(false)
        val host =
            OffscreenHost("Slow window", 100, 100, object : Component() {}, registry) {
                Canvas(Modifier.size(100.dp)) {
                    drawing.countDown()
                    Thread.sleep(300)
                    drawRect(Color.Red)
                    drawn.set(true)
                }
            }
        host.start()
        assertTrue(drawing.await(10, TimeUnit.SECONDS), "the first frame is drawn")
        host.close()
        assertTrue(drawn.get(), "the scene closed under the frame being drawn")
    }

    private fun waitUntil(
        what: String,
        condition: () -> Boolean,
    ) {
        repeat(50) {
            if (condition()) return
            Thread.sleep(100)
        }
        assertTrue(condition(), "timed out: $what")
    }
}
