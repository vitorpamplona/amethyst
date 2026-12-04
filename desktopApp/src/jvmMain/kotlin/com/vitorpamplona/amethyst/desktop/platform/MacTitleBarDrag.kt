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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.vitorpamplona.amethyst.commons.ui.layouts.WindowDragRegions
import com.vitorpamplona.amethyst.desktop.napplet.MacMainThread
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cef.browser.mac.CefBrowserWindowMac
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Window
import java.awt.event.MouseEvent
import kotlin.concurrent.thread
import kotlin.math.hypot

/**
 * The macOS title bar band, moved by the app instead of by AppKit.
 *
 * The window draws under a transparent title bar ([applyNativeWindowChrome]) and keeps its tab strip
 * and toolbars in that band, but AppKit still owned it: any drag that started there moved the
 * window, so a tab could never be dragged to a new place (measured: a 250 px drag of a tab moved the
 * window 187 px and left the tabs as they were). [MacTitleBar.takeOver] turns AppKit's dragging off
 * (`NSWindow.movable`), and [titleBarWindowDrag] moves the window from the band itself, for a drag
 * nothing under the pointer claimed. A tab claims its own once past its slop, and reorders.
 */
internal object MacTitleBar {
    private const val TAG = "MacTitleBar"

    @Suppress("FunctionName")
    private interface ObjC : Library {
        fun sel_registerName(name: String): Pointer

        fun objc_getClass(name: String): Pointer
    }

    private val objc by lazy { Native.load("objc", ObjC::class.java) }
    private val msgSend by lazy { Function.getFunction("objc", "objc_msgSend") }

    private fun handleOf(window: Window): Long = runCatching { CefBrowserWindowMac().getWindowHandle(window) }.getOrDefault(0L)

    private fun send(
        receiver: Pointer,
        selector: String,
        vararg args: Any?,
    ): Pointer? = msgSend.invokePointer(arrayOf(receiver, objc.sel_registerName(selector), *args))

    /**
     * Stops AppKit moving [window] from its title bar. Returns whether it did: when it did not, the
     * band keeps AppKit's dragging and [titleBarWindowDrag] must stay out of its way.
     */
    fun takeOver(window: Window): Boolean {
        val handle = handleOf(window)
        if (handle == 0L) {
            Log.w(TAG) { "No native window: macOS keeps moving it from its title bar" }
            return false
        }
        return runCatching {
            // Off the AWT thread: this waits on the AppKit main thread.
            MacMainThread.run { msgSend.invokeVoid(arrayOf(Pointer(handle), objc.sel_registerName("setMovable:"), 0.toByte())) }
        }.onFailure { Log.w(TAG, "Could not take the title bar over from AppKit", it) }.isSuccess
    }

    /**
     * What a double click on the title bar does, as System Settings > Desktop & Dock sets it
     * (`AppleActionOnDoubleClick`): minimize, nothing, or zoom, the default. AppKit did this itself
     * while it owned the band. Off the AWT thread.
     */
    fun doubleClick(window: Window) {
        val handle = handleOf(window)
        if (handle == 0L) return
        runCatching {
            MacMainThread.run {
                val defaults = send(objc.objc_getClass("NSUserDefaults"), "standardUserDefaults") ?: return@run
                val key = send(objc.objc_getClass("NSString"), "stringWithUTF8String:", "AppleActionOnDoubleClick")
                val action = key?.let { send(defaults, "stringForKey:", it) }?.let { send(it, "UTF8String") }?.getString(0, "UTF-8")
                when (action) {
                    "Minimize" -> send(Pointer(handle), "miniaturize:", null)
                    "None" -> Unit
                    else -> send(Pointer(handle), "zoom:", null)
                }
            }
        }.onFailure { Log.w(TAG, "Could not act on the title bar's double click", it) }
    }
}

/** Takes [window]'s title bar over from AppKit on macOS, and reports when it has. */
@Composable
fun TakeOverTitleBar(
    window: Window,
    onTakenOver: () -> Unit,
) {
    if (!PlatformInfo.isMacOS) return
    LaunchedEffect(window) {
        if (withContext(Dispatchers.IO) { MacTitleBar.takeOver(window) }) onTakenOver()
    }
}

/**
 * Moves [window] when a primary-button drag that starts within [band] of the top (or inside a
 * registered top-chrome [dragRegions] rectangle) goes [WindowDragSlop] and nothing under it claimed
 * the movement: a press on a button that wobbles stays a click, and a tab or dock header dragged
 * past its own, smaller slop claims its drag instead. Once the window starts moving, remaining
 * moves and the release are consumed in [PointerEventPass.Initial] so clickable children under the
 * pointer never fire on release. Background-window presses already swallowed by [clickToActivate]
 * still drag the window cleanly. A double click there that nothing took does what the system's
 * title bar does. Inert when [band] is 0 (full screen, other platforms).
 */
fun Modifier.titleBarWindowDrag(
    window: Window,
    band: Dp,
    dragRegions: WindowDragRegions? = null,
): Modifier =
    titleBarWindowDrag(
        band = band,
        dragRegions = dragRegions,
        key = window,
        screenScale = {
            window.graphicsConfiguration
                ?.defaultTransform
                ?.scaleX
                ?.toFloat()
                ?.takeIf { it > 0f } ?: 1f
        },
        pointerScreenLocation = { MouseInfo.getPointerInfo()?.location },
        windowLocation = { window.location },
        moveWindow = { x, y -> window.setLocation(x, y) },
        onDoubleClick = { thread(isDaemon = true) { MacTitleBar.doubleClick(window) } },
    )

internal fun Modifier.titleBarWindowDrag(
    band: Dp,
    dragRegions: WindowDragRegions? = null,
    key: Any = Unit,
    screenScale: () -> Float = { 1f },
    pointerScreenLocation: () -> Point?,
    windowLocation: () -> Point,
    moveWindow: (x: Int, y: Int) -> Unit,
    onDoubleClick: () -> Unit,
): Modifier =
    if (band <= 0.dp) {
        this
    } else {
        pointerInput(key, band, dragRegions) {
            awaitPointerEventScope {
                while (true) {
                    val pressInitial = awaitPointerEvent(PointerEventPass.Initial)
                    if (pressInitial.type != PointerEventType.Press) continue
                    val down = pressInitial.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                    if (down.type == PointerType.Mouse && !pressInitial.buttons.isPrimaryPressed) continue
                    val isDirectHandle = dragRegions?.isDirect(down.position) == true
                    val inZone = isDirectHandle || down.position.y <= band.toPx() || (dragRegions?.contains(down.position) == true)
                    if (!inZone) continue

                    // An outer Initial-pass modifier (clickToActivate on an unfocused window)
                    // already consumed this press before children saw it, or the press landed on a
                    // dedicated non-interactive drag handle (like the sidebar banner beside the
                    // traffic lights) where scrollables underneath must not steal the drag.
                    val swallowedAbove = down.isConsumed
                    val directDrag = swallowedAbove || isDirectHandle
                    if (isDirectHandle && !swallowedAbove) {
                        down.consume()
                    }

                    // Advance past this Press event's Final pass so the inner loop starts on the
                    // next event's Initial pass.
                    awaitPointerEvent(PointerEventPass.Final)

                    val start = pointerScreenLocation() ?: continue
                    val origin = windowLocation()
                    // MouseInfo and Window.location use AWT logical points, while toPx() includes
                    // the display's HiDPI backing scale (2x on Retina).
                    val scale = screenScale().takeIf { it > 0f } ?: 1f
                    val slop = (if (directDrag) ActivationDragSlop else WindowDragSlop).toPx() / scale
                    var moving = false

                    while (true) {
                        val eventInitial = awaitPointerEvent(PointerEventPass.Initial)
                        val changeInitial = eventInitial.changes.firstOrNull { it.id == down.id } ?: break

                        if (moving) {
                            // Consume in Initial BEFORE children's Main pass so clickable children
                            // under the moving window cancel instead of firing onClick on release.
                            changeInitial.consume()
                            if (!changeInitial.pressed) break
                            val now = pointerScreenLocation() ?: break
                            moveWindow(origin.x + (now.x - start.x), origin.y + (now.y - start.y))
                            continue
                        }

                        if (directDrag) {
                            changeInitial.consume()
                            if (!changeInitial.pressed) {
                                if (!swallowedAbove) {
                                    val clicks = (eventInitial.nativeEvent as? MouseEvent)?.clickCount ?: 0
                                    if (clicks == 2) onDoubleClick()
                                }
                                break
                            }
                            val now = pointerScreenLocation() ?: break
                            val dx = now.x - start.x
                            val dy = now.y - start.y
                            if (hypot(dx.toDouble(), dy.toDouble()) < slop) continue
                            moving = true
                            moveWindow(origin.x + dx, origin.y + dy)
                            continue
                        }

                        // After everything under it: a child that takes the drag consumes it first.
                        val eventFinal = awaitPointerEvent(PointerEventPass.Final)
                        val changeFinal = eventFinal.changes.firstOrNull { it.id == down.id } ?: break
                        if (!changeFinal.pressed) {
                            // Released where it was pressed, and not a click anything under it took.
                            val clicks = (eventFinal.nativeEvent as? MouseEvent)?.clickCount ?: 0
                            if (!changeFinal.isConsumed && clicks == 2) onDoubleClick()
                            break
                        }
                        // A tab, dock panel, text selection, or scrollable claimed this drag.
                        if (changeFinal.isConsumed) break
                        // Screen coordinates: the window moving under the pointer must not feed back.
                        val now = pointerScreenLocation() ?: break
                        val dx = now.x - start.x
                        val dy = now.y - start.y
                        if (hypot(dx.toDouble(), dy.toDouble()) < slop) continue
                        moving = true
                        moveWindow(origin.x + dx, origin.y + dy)
                        changeFinal.consume()
                    }
                }
            }
        }
    }

// Larger than a tab's reorder slop and dock drag slop (8 dp), so they claim drags before the window moves.
private val WindowDragSlop = 12.dp

// Smaller slop when clickToActivate already hid the press from children on a background window.
private val ActivationDragSlop = 4.dp
