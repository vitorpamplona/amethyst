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

import com.vitorpamplona.agents.ContainerExec
import com.vitorpamplona.agents.start
import com.vitorpamplona.amethyst.commons.claudecode.containers.ContainerRuntime
import com.vitorpamplona.amethyst.commons.devices.AgentImages
import com.vitorpamplona.amethyst.commons.devices.AgentShot
import com.vitorpamplona.amethyst.commons.devices.DeviceDriver
import com.vitorpamplona.amethyst.commons.devices.DeviceLog
import com.vitorpamplona.amethyst.commons.devices.DevicePlatform
import com.vitorpamplona.devicecore.crash.DeviceCrash
import com.vitorpamplona.devicecore.input.DeviceKey
import com.vitorpamplona.devicecore.screen.DeviceScreen
import com.vitorpamplona.devicecore.screen.PixelFormat
import com.vitorpamplona.devicecore.screen.PointerAction
import com.vitorpamplona.devicecore.screen.ScreenFrame
import com.vitorpamplona.devicecore.screen.ScreenSize
import com.vitorpamplona.devicecore.ui.UiTree
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/** What every desktop screen does alike: no apps to install or logs to read, no rotation or crashes. */
abstract class DesktopDriver(
    override val serial: String,
) : DeviceDriver {
    override val platform = DevicePlatform.DESKTOP

    @Volatile
    override var lastShownSize: ScreenSize? = null

    override suspend fun scale(): Double = AgentImages.agentScale(screenSize())

    override suspend fun rotation(): Int = 0

    override suspend fun rotate(quarterTurns: Int) = Unit

    override suspend fun agentShot(): AgentShot {
        val png = screenshotPng()
        return AgentImages.scaledPng(png, scale())
    }

    override suspend fun uiTree(): UiTree = UiTree(emptyList())

    override suspend fun openUrl(
        url: String,
        app: String?,
    ): String = throw IOException(NOT_HERE)

    override suspend fun install(file: File): String = throw IOException(NOT_HERE)

    override suspend fun launch(app: String) = throw IOException(NOT_HERE)

    override suspend fun stopApp(app: String) = throw IOException(NOT_HERE)

    override suspend fun clearData(app: String): String = throw IOException(NOT_HERE)

    override suspend fun isRunning(app: String): Boolean? = null

    override suspend fun log(
        lines: Int,
        app: String?,
        level: Char,
        crashesOnly: Boolean,
    ): DeviceLog = DeviceLog("", "A desktop screen has no device log: read the app's own output (tools/desktop-run/run-headless.sh logs).")

    override suspend fun crashes(): List<DeviceCrash> = emptyList()

    companion object {
        const val NOT_HERE = "A desktop screen runs whatever app opened it: start, stop and install apps from the shell instead (tools/desktop-run)"

        /** [image] as raw RGBA rows, as [ScreenFrame] carries them. */
        fun rgba(image: BufferedImage): ScreenFrame {
            val w = image.width
            val h = image.height
            val argb = image.getRGB(0, 0, w, h, null, 0, w)
            val bytes = ByteArray(w * h * 4)
            for (i in argb.indices) {
                val p = argb[i]
                bytes[i * 4] = (p shr 16).toByte()
                bytes[i * 4 + 1] = (p shr 8).toByte()
                bytes[i * 4 + 2] = p.toByte()
                bytes[i * 4 + 3] = (p ushr 24).toByte()
            }
            return ScreenFrame(w, h, PixelFormat.RGBA8888, bytes, 0)
        }

        /** [image] shrunk to fit [maxWidth] × [maxHeight] (never grown). */
        fun fit(
            image: BufferedImage,
            maxWidth: Int,
            maxHeight: Int,
        ): BufferedImage {
            val s = minOf(1.0, maxWidth.toDouble() / image.width, maxHeight.toDouble() / image.height)
            if (s >= 1.0 || maxWidth <= 0 || maxHeight <= 0) return image
            val w = maxOf(1, (image.width * s).roundToInt())
            val h = maxOf(1, (image.height * s).roundToInt())
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = out.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g.drawImage(image, 0, 0, w, h, null)
            } finally {
                g.dispose()
            }
            return out
        }
    }
}

/**
 * A container workstream's X display (Xvfb, `:n`): frames streamed by `ffmpeg` (x11grab, MJPEG on
 * one `docker exec` pipe), input through `xdotool` in a shell kept open in the container, so a
 * click doesn't wait for a new `docker exec`.
 */
class ContainerDisplayDriver(
    serial: String,
    private val runtime: ContainerRuntime,
    private val container: String,
    private val display: Int,
) : DesktopDriver(serial),
    AutoCloseable {
    override val liveScreen = true

    private val exec: ContainerExec get() = runtime.execTarget(container)
    private val env get() = mapOf("DISPLAY" to ":$display")

    private var shell: Process? = null
    private var shellIn: BufferedWriter? = null

    /** Sends one `xdotool` command line (numbers and key names only) to the kept-open shell. */
    @Synchronized
    private fun xdotool(args: String) {
        val writer =
            shellIn?.takeIf { shell?.isAlive == true }
                ?: exec
                    .start("/", env, listOf("sh", "-c", "while read -r line; do xdotool \$line; done"))
                    .also {
                        shell = it
                        it.inputStream.close()
                    }.outputStream
                    .bufferedWriter()
                    .also { shellIn = it }
        writer.write(args)
        writer.newLine()
        writer.flush()
    }

    override suspend fun screenSize(): ScreenSize =
        withContext(Dispatchers.IO) {
            val out = runtime.exec(container, listOf("env", "DISPLAY=:$display", "xdotool", "getdisplaygeometry"), timeoutSeconds = 10)
            val parts =
                out.output
                    .trim()
                    .split(Regex("\\s+"))
                    .mapNotNull { it.toIntOrNull() }
            if (!out.ok || parts.size < 2) throw IOException("Display :$display isn't answering: ${out.output.trim()}")
            ScreenSize(parts[0], parts[1]).also { lastShownSize = it }
        }

    override suspend fun screen(): DeviceScreen = Screen()

    private inner class Screen : DeviceScreen {
        override val streams = true

        override fun frames(
            maxWidth: Int,
            maxHeight: Int,
        ): Flow<ScreenFrame> =
            flow {
                val size = screenSize()
                val process =
                    exec.start(
                        "/",
                        env,
                        listOf("ffmpeg", "-loglevel", "error", "-f", "x11grab", "-framerate", "$FPS", "-video_size", "${size.width}x${size.height}", "-i", ":$display", "-f", "image2pipe", "-c:v", "mjpeg", "-q:v", "6", "-"),
                    )
                process.outputStream.close()
                try {
                    val jpegs = JpegStream(process.inputStream)
                    while (true) {
                        val jpeg = jpegs.next() ?: break
                        val image = ImageIO.read(jpeg.inputStream()) ?: continue
                        emit(rgba(fit(image, maxWidth, maxHeight)))
                    }
                } finally {
                    process.destroy()
                }
            }.flowOn(Dispatchers.IO)

        override suspend fun pointer(
            action: PointerAction,
            fx: Float,
            fy: Float,
            frame: ScreenFrame,
        ) {
            val size = lastShownSize ?: screenSize()
            val x = (fx * size.width).roundToInt()
            val y = (fy * size.height).roundToInt()
            withContext(Dispatchers.IO) {
                when (action) {
                    PointerAction.DOWN -> xdotool("mousemove $x $y mousedown 1")
                    PointerAction.MOVE -> xdotool("mousemove $x $y")
                    PointerAction.UP -> xdotool("mousemove $x $y mouseup 1")
                }
            }
        }

        override suspend fun key(key: DeviceKey) = press(key)

        override suspend fun type(text: String) = this@ContainerDisplayDriver.type(text)
    }

    override suspend fun tap(
        x: Int,
        y: Int,
    ) = withContext(Dispatchers.IO) { xdotool("mousemove $x $y click 1") }

    override suspend fun longPress(
        x: Int,
        y: Int,
        holdMs: Int,
    ) {
        withContext(Dispatchers.IO) { xdotool("mousemove $x $y mousedown 1") }
        delay(holdMs.toLong())
        withContext(Dispatchers.IO) { xdotool("mouseup 1") }
    }

    override suspend fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ) {
        val steps = (durationMs / 16).coerceIn(4, 40)
        withContext(Dispatchers.IO) { xdotool("mousemove $x1 $y1 mousedown 1") }
        for (i in 1..steps) {
            val x = x1 + (x2 - x1) * i / steps
            val y = y1 + (y2 - y1) * i / steps
            withContext(Dispatchers.IO) { xdotool("mousemove $x $y") }
            delay((durationMs / steps).toLong())
        }
        withContext(Dispatchers.IO) { xdotool("mouseup 1") }
    }

    override suspend fun press(
        key: DeviceKey,
        longPress: Boolean,
    ) {
        val name = X_KEYS[key] ?: throw IOException("A desktop has no ${key.name.lowercase()} key")
        withContext(Dispatchers.IO) { xdotool("key $name") }
    }

    override suspend fun type(text: String) {
        withContext(Dispatchers.IO) {
            // Its own exec: the text goes as one argument, never through the shell.
            val r = runtime.exec(container, listOf("env", "DISPLAY=:$display", "xdotool", "type", "--delay", "8", "--", text), timeoutSeconds = 60)
            if (!r.ok) throw IOException(r.output.trim())
        }
    }

    override suspend fun screenshotPng(): ByteArray =
        withContext(Dispatchers.IO) {
            val p = exec.start("/", env, listOf("ffmpeg", "-loglevel", "error", "-f", "x11grab", "-i", ":$display", "-frames:v", "1", "-f", "image2pipe", "-c:v", "png", "-"))
            p.outputStream.close()
            val bytes = p.inputStream.readAllBytes()
            if (p.waitFor() != 0 || bytes.isEmpty()) throw IOException("Could not take a picture of display :$display")
            bytes
        }

    @Synchronized
    override fun close() {
        val _ = shellIn?.runCatching { close() }
        shell?.destroy()
        shell = null
        shellIn = null
    }

    companion object {
        private const val FPS = 6

        /** Each [DeviceKey] as X names it; the phone-only ones have none. */
        val X_KEYS =
            mapOf(
                DeviceKey.BACK to "Escape",
                DeviceKey.ENTER to "Return",
                DeviceKey.BACKSPACE to "BackSpace",
                DeviceKey.DELETE to "Delete",
                DeviceKey.TAB to "Tab",
                DeviceKey.ESCAPE to "Escape",
                DeviceKey.UP to "Up",
                DeviceKey.DOWN to "Down",
                DeviceKey.LEFT to "Left",
                DeviceKey.RIGHT to "Right",
                DeviceKey.MOVE_HOME to "Home",
                DeviceKey.MOVE_END to "End",
                DeviceKey.PAGE_UP to "Prior",
                DeviceKey.PAGE_DOWN to "Next",
                DeviceKey.COPY to "ctrl+c",
                DeviceKey.CUT to "ctrl+x",
                DeviceKey.PASTE to "ctrl+v",
            )
    }
}

/** JPEG frames one after another on a stream (ffmpeg's MJPEG image2pipe): each from its SOI to its EOI. */
class JpegStream(
    private val input: InputStream,
) {
    /** The next whole frame, or null at the end of the stream. */
    fun next(): ByteArray? {
        val out = ByteArrayOutputStream()
        var prev = -1
        var started = false
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (!started) {
                if (prev == 0xFF && b == 0xD8) {
                    started = true
                    out.write(0xFF)
                    out.write(0xD8)
                }
                prev = b
                continue
            }
            out.write(b)
            // Inside the data an 0xFF is followed by 0x00 or a restart marker: 0xFFD9 only ends a frame.
            if (prev == 0xFF && b == 0xD9) return out.toByteArray()
            prev = b
        }
    }
}

/** A Compose desktop window drawn off screen by its own app ([OffscreenProtocol]), over localhost. */
class OffscreenDriver(
    serial: String,
    private val port: Int,
    private val token: String,
) : DesktopDriver(serial) {
    override val liveScreen = false

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    private fun request(path: String) = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path")).header(OffscreenProtocol.TOKEN_HEADER, token).timeout(Duration.ofSeconds(20))

    private fun post(
        path: String,
        body: String = "",
    ) {
        val r = http.send(request(path).POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
        if (r.statusCode() != 200) throw IOException("The window answered ${r.statusCode()}: ${r.body()}")
    }

    override suspend fun screenSize(): ScreenSize =
        withContext(Dispatchers.IO) {
            val r = http.send(request("/size").GET().build(), HttpResponse.BodyHandlers.ofString())
            val parts =
                r
                    .body()
                    .trim()
                    .split(' ')
                    .mapNotNull { it.toIntOrNull() }
            if (r.statusCode() != 200 || parts.size < 2) throw IOException("The window isn't answering")
            ScreenSize(parts[0], parts[1]).also { lastShownSize = it }
        }

    override suspend fun screenshotPng(): ByteArray =
        withContext(Dispatchers.IO) {
            val r = http.send(request("/frame").GET().build(), HttpResponse.BodyHandlers.ofByteArray())
            if (r.statusCode() != 200) throw IOException("The window isn't answering")
            r.body()
        }

    override suspend fun screen(): DeviceScreen =
        object : DeviceScreen {
            override val streams = false

            override fun frames(
                maxWidth: Int,
                maxHeight: Int,
            ): Flow<ScreenFrame> =
                flow {
                    var etag: String? = null
                    while (true) {
                        val req = request("/frame").GET().apply { etag?.let { header("If-None-Match", it) } }.build()
                        val r = http.send(req, HttpResponse.BodyHandlers.ofByteArray())
                        if (r.statusCode() == 200) {
                            etag = r.headers().firstValue("ETag").orElse(null)
                            ImageIO.read(r.body().inputStream())?.let { emit(rgba(fit(it, maxWidth, maxHeight))) }
                        } else if (r.statusCode() != 304) {
                            throw IOException("The window answered ${r.statusCode()}")
                        }
                        delay(POLL_MS)
                    }
                }.flowOn(Dispatchers.IO)

            override suspend fun pointer(
                action: PointerAction,
                fx: Float,
                fy: Float,
                frame: ScreenFrame,
            ) {
                val size = lastShownSize ?: screenSize()
                withContext(Dispatchers.IO) { post("/pointer?action=${action.name.lowercase()}&x=${(fx * size.width).roundToInt()}&y=${(fy * size.height).roundToInt()}") }
            }

            override suspend fun key(key: DeviceKey) = press(key)

            override suspend fun type(text: String) = this@OffscreenDriver.type(text)
        }

    override suspend fun tap(
        x: Int,
        y: Int,
    ) = withContext(Dispatchers.IO) {
        post("/pointer?action=down&x=$x&y=$y")
        post("/pointer?action=up&x=$x&y=$y")
    }

    override suspend fun longPress(
        x: Int,
        y: Int,
        holdMs: Int,
    ) {
        withContext(Dispatchers.IO) { post("/pointer?action=down&x=$x&y=$y") }
        delay(holdMs.toLong())
        withContext(Dispatchers.IO) { post("/pointer?action=up&x=$x&y=$y") }
    }

    override suspend fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ) {
        val steps = (durationMs / 16).coerceIn(4, 40)
        withContext(Dispatchers.IO) { post("/pointer?action=down&x=$x1&y=$y1") }
        for (i in 1..steps) {
            withContext(Dispatchers.IO) { post("/pointer?action=move&x=${x1 + (x2 - x1) * i / steps}&y=${y1 + (y2 - y1) * i / steps}") }
            delay((durationMs / steps).toLong())
        }
        withContext(Dispatchers.IO) { post("/pointer?action=up&x=$x2&y=$y2") }
    }

    override suspend fun press(
        key: DeviceKey,
        longPress: Boolean,
    ) = withContext(Dispatchers.IO) { post("/key?name=${URLEncoder.encode(key.name, Charsets.UTF_8)}") }

    override suspend fun type(text: String) = withContext(Dispatchers.IO) { post("/type", text) }

    companion object {
        private const val POLL_MS = 120L
    }
}
