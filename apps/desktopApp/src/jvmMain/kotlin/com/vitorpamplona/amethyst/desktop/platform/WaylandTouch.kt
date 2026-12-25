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

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeScenePointer
import com.vitorpamplona.quartz.utils.Log
import java.awt.Dialog
import java.awt.EventQueue
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.lang.reflect.Method
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Makes a touchscreen work when the app draws natively on Wayland ([WaylandDisplay]).
 *
 * The runtime reports no touch there, so [WaylandTouchscreen] reads it and this hands every finger to
 * the Compose scene under it as a touch, which is what makes lists follow the finger and glide, and
 * long presses and pinches work. A title bar the runtime draws, and anything else that is not Compose,
 * gets a click of the mouse instead.
 */
internal object WaylandTouch {
    private const val TAG = "WaylandTouch"

    /**
     * Once [WaylandDisplay.configure] has run. Without a touchscreen nothing starts: the reader wakes
     * with every event of the connection, not only its own. One plugged in later needs a restart.
     */
    fun installIfNeeded() {
        if (!PlatformInfo.host.isLinux || !InputDevices.hasTouchscreen() || !WaylandDisplay.isActive) return
        try {
            val runtime = WaylandRuntime()
            val routers = HashMap<Long, TouchRouter>()
            WaylandTouchscreen.listen(runtime.display()) { touchscreen, events ->
                EventQueue.invokeLater {
                    val router = routers.getOrPut(touchscreen) { TouchRouter(runtime::pressed) }
                    events.forEach(router::dispatch)
                }
            }
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, "The touchscreen won't work: this runtime is not the one expected", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "The touchscreen won't work: the runtime's Wayland package is closed", e)
        } catch (e: LinkageError) {
            Log.w(TAG, "The touchscreen won't work: libwayland-client is missing or too old", e)
        }
    }
}

/** One finger on the screen, in its window's coordinates. [id] is never reused, [time] is the wall clock's. */
internal class Finger(
    val id: Long,
    var x: Double,
    var y: Double,
    var time: Long,
)

/** What a finger went down on; it keeps getting that finger until it lifts, wherever it moves. */
internal interface TouchTarget {
    fun press(finger: Finger)

    fun move(finger: Finger)

    fun release(finger: Finger)

    fun cancel()
}

/**
 * Follows the fingers of one touchscreen and gives each to the target it went down on. [pressed] finds
 * that target, or null where nothing takes it; two fingers on one panel share its target. Event thread.
 */
internal class TouchRouter(
    private val pressed: (TouchEvent.Down) -> TouchTarget?,
) {
    private class Held(
        val finger: Finger,
        val target: TouchTarget,
    )

    private val held = HashMap<Int, Held>()
    private var clockOffset = 0L

    fun dispatch(event: TouchEvent) {
        when (event) {
            is TouchEvent.Down -> {
                // The compositor's clock starts anywhere: set against this one's at each gesture.
                if (held.isEmpty()) clockOffset = System.currentTimeMillis() - event.time
                val found = pressed(event) ?: return
                val target = held.values.firstOrNull { it.target == found }?.target ?: found
                val finger = Finger(++lastId, event.x, event.y, event.time + clockOffset)
                held[event.finger] = Held(finger, target)
                target.press(finger)
            }

            is TouchEvent.Motion -> {
                val moved = held[event.finger] ?: return
                moved.finger.x = event.x
                moved.finger.y = event.y
                moved.finger.time = event.time + clockOffset
                moved.target.move(moved.finger)
            }

            is TouchEvent.Up -> {
                val lifted = held.remove(event.finger) ?: return
                lifted.finger.time = event.time + clockOffset
                lifted.target.release(lifted.finger)
            }

            TouchEvent.Cancel -> {
                val targets = held.values.mapTo(HashSet()) { it.target }
                held.clear()
                targets.forEach(TouchTarget::cancel)
            }
        }
    }

    private companion object {
        // Compose numbers the mouse 0.
        var lastId = 0L
    }
}

/** What this needs of the runtime's own Wayland toolkit. None of it is public: see `--add-opens` in the build. */
private class WaylandRuntime {
    private val toolkit = Class.forName("sun.awt.wl.WLToolkit")
    private val peerFromSurface = toolkit.method("peerFromSurface", Long::class.java)
    private val getInputState = toolkit.method("getInputState")
    private val inputState = Class.forName("sun.awt.wl.WLInputState")
    private val setInputState = toolkit.method("setInputState", inputState)
    private val inputStateFields = inputState.recordComponents.onEach { it.accessor.isAccessible = true }
    private val newInputState = inputState.getDeclaredConstructor(*inputStateFields.map { it.type }.toTypedArray()).apply { isAccessible = true }
    private val newSerial = Class.forName("sun.awt.wl.WLInputSerial").getDeclaredConstructor(Long::class.java).apply { isAccessible = true }
    private val windowPeer = Class.forName("sun.awt.wl.WLWindowPeer")
    private val getWindow = windowPeer.method("getTarget")
    private val postMouseEvent = windowPeer.method("postMouseEvent", MouseEvent::class.java)

    fun display(): Long {
        val display = Class.forName("sun.awt.wl.WLDisplay")
        return display.method("getDisplayPtr").invoke(display.method("getInstance").invoke(null)) as Long
    }

    @OptIn(InternalComposeUiApi::class)
    fun pressed(event: TouchEvent.Down): TouchTarget? {
        val peer = peerFromSurface.invoke(null, event.surface) ?: return null
        val window = getWindow.invoke(peer) as? Window ?: return null
        if (isBlocked(window)) return null
        remember(event.serial)
        val under = SwingUtilities.getDeepestComponentAt(window, event.x.roundToInt(), event.y.roundToInt())
        val panel = under as? ComposePanel ?: under?.let { SwingUtilities.getAncestorOfClass(ComposePanel::class.java, it) as? ComposePanel }
        val scene = panel?.let(ComposeScenes::of)
        return if (scene != null) ComposeTouchTarget(window, panel, scene) else MouseTouchTarget(window) { postMouseEvent.invoke(peer, it) }
    }

    /**
     * The compositor lets an app set the clipboard, move its window or open a menu only in answer to
     * the user, and the proof is the serial of the event: the runtime looks for a button's.
     */
    private fun remember(serial: Long) {
        val now = getInputState.invoke(null)
        val stamp = newSerial.newInstance(serial)
        val values =
            inputStateFields.map {
                if (it.name == "pointerButtonSerial" || it.name == "latestInputSerial") stamp else it.accessor.invoke(now)
            }
        setInputState.invoke(null, newInputState.newInstance(*values.toTypedArray()))
    }

    /** A modal dialog is open above [window]. AWT holds back the mouse and the keyboard by itself. */
    private fun isBlocked(window: Window) = Window.getWindows().any { it !== window && it is Dialog && it.isModal && it.isVisible && window.owner !== it }

    private fun Class<*>.method(
        name: String,
        vararg parameters: Class<*>,
    ): Method = getDeclaredMethod(name, *parameters).apply { isAccessible = true }
}

/**
 * The scene a [ComposePanel] draws. Compose has no public way to hand a panel a touch on the desktop: it
 * turns AWT's mouse events into pointer events itself, and AWT has no touch. `ComposeScenesTest` fails
 * when an update of Compose moves it.
 */
@OptIn(InternalComposeUiApi::class)
internal object ComposeScenes {
    fun of(panel: ComposePanel): ComposeScene? =
        try {
            val scene =
                panel
                    .read("_composeContainer")
                    ?.read("mediator")
                    ?.read("scene\$delegate")
            (scene as? Lazy<*>)?.value as? ComposeScene
        } catch (e: ReflectiveOperationException) {
            Log.w("WaylandTouch", "This version of Compose hides its scene", e)
            null
        }

    private fun Any.read(field: String): Any? = javaClass.getDeclaredField(field).apply { isAccessible = true }.get(this)
}

/** The fingers on one [panel], as touches in its [scene]. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
internal class ComposeTouchTarget(
    private val window: Window,
    private val panel: ComposePanel,
    private val scene: ComposeScene,
) : TouchTarget {
    private val down = LinkedHashMap<Long, Finger>()

    override fun press(finger: Finger) {
        down[finger.id] = finger
        send(PointerEventType.Press, finger)
    }

    override fun move(finger: Finger) = send(PointerEventType.Move, finger)

    override fun release(finger: Finger) {
        // Still part of its own release, as a finger no longer down.
        send(PointerEventType.Release, finger)
        down.remove(finger.id)
    }

    override fun cancel() {
        down.clear()
        guarded { scene.cancelPointerInput() }
    }

    private fun send(
        type: PointerEventType,
        changed: Finger,
    ) = guarded {
        val origin = SwingUtilities.convertPoint(window, 0, 0, panel)
        val scale = panel.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        scene.sendPointerEvent(
            eventType = type,
            pointers =
                down.values.map {
                    ComposeScenePointer(
                        id = PointerId(it.id),
                        position = Offset(((it.x + origin.x) * scale).toFloat(), ((it.y + origin.y) * scale).toFloat()),
                        pressed = type != PointerEventType.Release || it !== changed,
                        type = PointerType.Touch,
                    )
                },
            timeMillis = changed.time,
        )
    }

    /** As the panel treats its mouse events: nothing once it is off its window, and its handler gets what the app throws. */
    private inline fun guarded(block: () -> Unit) {
        if (!panel.isDisplayable) return
        try {
            block()
        } catch (e: Throwable) {
            panel.exceptionHandler?.onException(e) ?: throw e
        }
    }

    // The same panel is the same target, so a second finger on it joins the first.
    override fun equals(other: Any?) = other is ComposeTouchTarget && other.panel === panel

    override fun hashCode() = System.identityHashCode(panel)
}

/** A finger as the mouse's main button, for a [window]'s title bar or Swing content. Only its first finger counts. */
internal class MouseTouchTarget(
    private val window: Window,
    private val post: (MouseEvent) -> Unit,
) : TouchTarget {
    private var first: Finger? = null
    private var pressedX = 0.0
    private var pressedY = 0.0
    private var dragged = false

    override fun press(finger: Finger) {
        if (first != null) return
        first = finger
        pressedX = finger.x
        pressedY = finger.y
        send(MouseEvent.MOUSE_ENTERED, finger)
        send(MouseEvent.MOUSE_PRESSED, finger)
    }

    override fun move(finger: Finger) {
        if (finger !== first) return
        // A finger is never still: within this it is a tap.
        if (!dragged && maxOf(abs(finger.x - pressedX), abs(finger.y - pressedY)) < TAP_SLOP) return
        dragged = true
        send(MouseEvent.MOUSE_DRAGGED, finger)
    }

    override fun release(finger: Finger) {
        if (finger !== first) return
        send(MouseEvent.MOUSE_RELEASED, finger)
        if (!dragged) send(MouseEvent.MOUSE_CLICKED, finger)
        send(MouseEvent.MOUSE_EXITED, finger)
        first = null
        dragged = false
    }

    override fun cancel() {
        first?.let { send(MouseEvent.MOUSE_EXITED, it) }
        first = null
        dragged = false
    }

    private fun send(
        id: Int,
        finger: Finger,
    ) {
        if (!window.isShowing) return
        val held = id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_DRAGGED
        val isButton = id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED || id == MouseEvent.MOUSE_CLICKED
        val x = finger.x.roundToInt()
        val y = finger.y.roundToInt()
        val origin = window.locationOnScreen
        post(
            MouseEvent(
                window,
                id,
                finger.time,
                if (held) InputEvent.BUTTON1_DOWN_MASK else 0,
                x,
                y,
                origin.x + x,
                origin.y + y,
                if (isButton) 1 else 0,
                false,
                if (isButton) MouseEvent.BUTTON1 else MouseEvent.NOBUTTON,
            ),
        )
    }

    override fun equals(other: Any?) = other is MouseTouchTarget && other.window === window

    override fun hashCode() = System.identityHashCode(window)

    private companion object {
        const val TAP_SLOP = 10.0
    }
}
