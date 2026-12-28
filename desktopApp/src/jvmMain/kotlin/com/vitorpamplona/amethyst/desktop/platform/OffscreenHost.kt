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

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.commons.devices.desktop.OffscreenProtocol
import com.vitorpamplona.devicecore.input.DeviceKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import java.awt.Component
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import javax.swing.SwingUtilities
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * A Compose window drawn into images instead of onto a screen ([OffscreenProtocol]): what an agent
 * (or the device panel) looks at and drives while the user's screen, mouse and keyboard stay theirs,
 * on any OS. The scene composes and renders on the UI thread, as a window would; frames and input
 * come and go over localhost behind a token, and the window registers itself so the panel finds it.
 */
@OptIn(ExperimentalComposeUiApi::class)
class OffscreenHost(
    private val title: String,
    val width: Int,
    val height: Int,
    /** The component AWT key events claim to come from: the window's hidden frame. */
    private val source: Component,
    private val registryDir: File = OffscreenProtocol.dir(),
    content: @Composable () -> Unit,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val scene = ImageComposeScene(width, height, Density(1f), Dispatchers.Main, content)
    private val token = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 16)
    private var registration: File? = null
    private val started = System.nanoTime()

    /** The last frame as PNG and its number; rendered on the UI thread, read from the server's. */
    @Volatile
    private var png: ByteArray = ByteArray(0)

    @Volatile
    private var frameNumber = 0L

    val port: Int get() = server.address.port

    fun start() {
        server.createContext("/") { exchange ->
            try {
                handle(exchange)
            } catch (e: Exception) {
                Log.w(TAG, "Off-screen window request failed", e)
                val _ = runCatching { reply(exchange, 500, e.message ?: "failed") }
            } finally {
                exchange.close()
            }
        }
        server.executor = Executors.newVirtualThreadPerTaskExecutor()
        server.start()
        // Renders what changed, as a window's frame clock would: animations ask for the next frame.
        scope.launch {
            render()
            while (true) {
                delay(FRAME_MS)
                if (scene.hasInvalidations()) render()
            }
        }
        register()
    }

    private fun render() {
        val image = scene.render(System.nanoTime() - started)
        image.encodeToData(EncodedImageFormat.PNG)?.bytes?.let {
            png = it
            frameNumber++
        }
    }

    private fun register() {
        if (!registryDir.mkdirs() && !registryDir.isDirectory) return
        val file = File(registryDir, "${ProcessHandle.current().pid()}-$port.json")
        val reg = OffscreenProtocol.Registration(ProcessHandle.current().pid(), port, token, title, width, height)
        file.writeText(OffscreenProtocol.json.encodeToString(OffscreenProtocol.Registration.serializer(), reg))
        file.deleteOnExit()
        registration = file
    }

    private fun handle(exchange: HttpExchange) {
        val given = exchange.requestHeaders.getFirst(OffscreenProtocol.TOKEN_HEADER).orEmpty()
        if (!MessageDigest.isEqual(given.toByteArray(), token.toByteArray())) return reply(exchange, 403, "wrong token")
        val path = exchange.requestURI.path
        val query =
            exchange.requestURI.rawQuery
                ?.split('&')
                ?.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), Charsets.UTF_8) }
                .orEmpty()
        when (path) {
            "/frame" -> {
                val number = frameNumber.toString()
                if (exchange.requestHeaders.getFirst("If-None-Match") == number) {
                    exchange.sendResponseHeaders(304, -1)
                    return
                }
                val bytes = png
                exchange.responseHeaders.add("Content-Type", "image/png")
                exchange.responseHeaders.add("ETag", number)
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.write(bytes)
            }

            "/size" -> {
                reply(exchange, 200, "$width $height")
            }

            "/pointer" -> {
                val x = query["x"]?.toFloatOrNull() ?: return reply(exchange, 400, "x")
                val y = query["y"]?.toFloatOrNull() ?: return reply(exchange, 400, "y")
                val type =
                    when (query["action"]) {
                        "down" -> PointerEventType.Press
                        "move" -> PointerEventType.Move
                        "up" -> PointerEventType.Release
                        else -> return reply(exchange, 400, "action")
                    }
                onUi {
                    val pressed = type != PointerEventType.Release
                    scene.sendPointerEvent(
                        type,
                        Offset(x, y),
                        buttons = PointerButtons(isPrimaryPressed = (pressed && type != PointerEventType.Move) || (type == PointerEventType.Move && dragging)),
                        button = if (type == PointerEventType.Move) null else PointerButton.Primary,
                    )
                    dragging = type == PointerEventType.Press || (dragging && type == PointerEventType.Move)
                }
                reply(exchange, 200, "ok")
            }

            "/key" -> {
                val key = query["name"]?.let { DeviceKey.named(it) } ?: return reply(exchange, 400, "name")
                val code = AWT_KEYS[key] ?: return reply(exchange, 400, "a desktop window has no ${key.name.lowercase()} key")
                onUi { pressKey(code, if (key in CTRL_KEYS) SHORTCUT_MASK else 0) }
                reply(exchange, 200, "ok")
            }

            "/type" -> {
                val text = exchange.requestBody.readBytes().decodeToString()
                onUi { text.forEach(::typeChar) }
                reply(exchange, 200, "ok")
            }

            else -> {
                reply(exchange, 404, "no such path")
            }
        }
    }

    private var dragging = false

    private fun pressKey(
        code: Int,
        modifiers: Int,
    ) {
        val ctrl = modifiers and AwtKeyEvent.CTRL_DOWN_MASK != 0
        val meta = modifiers and AwtKeyEvent.META_DOWN_MASK != 0
        send(code, KeyEventType.KeyDown, 0, ctrl, AwtKeyEvent.KEY_PRESSED, AwtKeyEvent.CHAR_UNDEFINED, modifiers, meta)
        send(code, KeyEventType.KeyUp, 0, ctrl, AwtKeyEvent.KEY_RELEASED, AwtKeyEvent.CHAR_UNDEFINED, modifiers, meta)
    }

    /**
     * One character as a keyboard types it: down, typed, up. Desktop text fields take the
     * character from the typed event (AWT's KEY_TYPED), the others move nothing.
     */
    private fun typeChar(c: Char) {
        val code = AwtKeyEvent.getExtendedKeyCodeForChar(c.code)
        send(code, KeyEventType.KeyDown, c.code, false, AwtKeyEvent.KEY_PRESSED, c, 0)
        send(AwtKeyEvent.VK_UNDEFINED, KeyEventType.Unknown, c.code, false, AwtKeyEvent.KEY_TYPED, c, 0)
        send(code, KeyEventType.KeyUp, c.code, false, AwtKeyEvent.KEY_RELEASED, c, 0)
    }

    /** A Compose key event, with the AWT one it would have come from as its native event. */
    @OptIn(InternalComposeUiApi::class)
    private fun send(
        code: Int,
        type: KeyEventType,
        codePoint: Int,
        ctrl: Boolean,
        awtId: Int,
        awtChar: Char,
        awtModifiers: Int,
        meta: Boolean = false,
    ) {
        val native = AwtKeyEvent(source, awtId, System.currentTimeMillis(), awtModifiers, code, awtChar)
        scene.sendKeyEvent(KeyEvent(Key(code, AwtKeyEvent.KEY_LOCATION_STANDARD), type, codePoint, isCtrlPressed = ctrl, isMetaPressed = meta, nativeEvent = native))
    }

    /** Runs [block] on the UI thread, where the scene lives, and waits for it. */
    private fun onUi(block: () -> Unit) = runBlocking { withContext(Dispatchers.Main) { block() } }

    private fun reply(
        exchange: HttpExchange,
        status: Int,
        text: String,
    ) {
        val bytes = text.toByteArray()
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }

    override fun close() {
        registration?.let { if (!it.delete()) it.deleteOnExit() }
        server.stop(0)
        scope.cancel()
        // On the UI thread, after the frame it may be drawing: closing the scene under a frame frees
        // the surface being drawn to, which throws there or crashes the process.
        if (SwingUtilities.isEventDispatchThread()) scene.close() else SwingUtilities.invokeAndWait { scene.close() }
    }

    companion object {
        private const val TAG = "OffscreenHost"
        private const val FRAME_MS = 33L

        val AWT_KEYS =
            mapOf(
                DeviceKey.BACK to AwtKeyEvent.VK_ESCAPE,
                DeviceKey.ESCAPE to AwtKeyEvent.VK_ESCAPE,
                DeviceKey.ENTER to AwtKeyEvent.VK_ENTER,
                DeviceKey.BACKSPACE to AwtKeyEvent.VK_BACK_SPACE,
                DeviceKey.DELETE to AwtKeyEvent.VK_DELETE,
                DeviceKey.TAB to AwtKeyEvent.VK_TAB,
                DeviceKey.UP to AwtKeyEvent.VK_UP,
                DeviceKey.DOWN to AwtKeyEvent.VK_DOWN,
                DeviceKey.LEFT to AwtKeyEvent.VK_LEFT,
                DeviceKey.RIGHT to AwtKeyEvent.VK_RIGHT,
                DeviceKey.MOVE_HOME to AwtKeyEvent.VK_HOME,
                DeviceKey.MOVE_END to AwtKeyEvent.VK_END,
                DeviceKey.PAGE_UP to AwtKeyEvent.VK_PAGE_UP,
                DeviceKey.PAGE_DOWN to AwtKeyEvent.VK_PAGE_DOWN,
                DeviceKey.COPY to AwtKeyEvent.VK_C,
                DeviceKey.CUT to AwtKeyEvent.VK_X,
                DeviceKey.PASTE to AwtKeyEvent.VK_V,
            )

        /** The ones pressed with Ctrl. */
        val CTRL_KEYS = setOf(DeviceKey.COPY, DeviceKey.CUT, DeviceKey.PASTE)

        /** The shortcut modifier the window's text fields listen for: Cmd on macOS, Ctrl elsewhere. */
        val SHORTCUT_MASK = if (PlatformInfo.host == Platform.MACOS) AwtKeyEvent.META_DOWN_MASK else AwtKeyEvent.CTRL_DOWN_MASK
    }
}
