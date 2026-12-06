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
package com.vitorpamplona.amethyst.commons.devices.desktop

import com.vitorpamplona.amethyst.commons.claudecode.containers.AgentImage
import com.vitorpamplona.amethyst.commons.claudecode.containers.ContainerRuntime
import com.vitorpamplona.amethyst.commons.claudecode.containers.ContainerSpec
import com.vitorpamplona.devicecore.screen.PixelFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ContainerDisplayTest {
    @Test
    fun jpegFramesAreSplitAtTheirEnds() {
        val a = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 0xFF.toByte(), 0x00, 2, 0xFF.toByte(), 0xD9.toByte())
        val b = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 3, 0xFF.toByte(), 0xD9.toByte())
        val stream = JpegStream(ByteArrayInputStream(byteArrayOf(9, 9) + a + b))
        assertTrue(a.contentEquals(stream.next()))
        assertTrue(b.contentEquals(stream.next()))
        assertEquals(null, stream.next())
    }

    /** A real Xvfb in the agent image, shown and driven as the panel does: `AGENT_CONTAINER_LIVE=1`. */
    @Test
    fun aContainersDisplayStreamsAndTakesInput() {
        if (System.getenv("AGENT_CONTAINER_LIVE") != "1") return
        val runtime = ContainerRuntime.find() ?: error("no docker")
        val info = runtime.info() ?: error("docker is not running")
        val image = AgentImage.ensure(runtime, AgentImage.Arch.native(info.architecture))
        val name = "amethyst-display-test-${System.nanoTime()}"
        assertTrue(runtime.create(ContainerSpec(name = name, image = image)).ok)
        val driver = ContainerDisplayDriver("display:$name:107", runtime, name, 107)
        try {
            val xvfb = runtime.exec(name, listOf("sh", "-c", "(Xvfb :107 -screen 0 640x400x24 >/dev/null 2>&1 &) ; sleep 2; (DISPLAY=:107 xmessage -geometry 640x400+0+0 -bg white hello >/dev/null 2>&1 &) ; sleep 2"))
            assertTrue(xvfb.ok, xvfb.output)
            runBlocking {
                assertEquals(640, driver.screenSize().width)
                val frame = withTimeout(60_000) { driver.screen().frames(320, 200).first() }
                assertEquals(PixelFormat.RGBA8888, frame.format)
                assertEquals(320, frame.width)
                // A real window (xmessage, white) fills the display.
                val i = (frame.height * 3 / 4 * frame.width + frame.width / 2) * 4
                assertTrue((0..2).all { (frame.pixels[i + it].toInt() and 0xFF) > 200 }, "not white")

                driver.tap(123, 45)
                var where = ""
                repeat(20) {
                    where = runtime.exec(name, listOf("env", "DISPLAY=:107", "xdotool", "getmouselocation")).output
                    if ("x:123 y:45" in where) return@repeat
                    Thread.sleep(100)
                }
                assertTrue("x:123 y:45" in where, where)

                val png = driver.screenshotPng()
                assertNotNull(ImageIO.read(png.inputStream()))
            }
        } finally {
            driver.close()
            runtime.remove(name)
        }
    }
}
