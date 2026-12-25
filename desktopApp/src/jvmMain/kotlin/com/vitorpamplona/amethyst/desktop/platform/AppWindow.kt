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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.awt.RenderSettings
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.vitorpamplona.amethyst.commons.devices.desktop.OffscreenProtocol
import com.vitorpamplona.amethyst.commons.ui.render.SoftwareDrawing
import com.vitorpamplona.quartz.utils.Log
import org.jetbrains.skiko.GraphicsApi
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dialog
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Graphics
import java.awt.GraphicsDevice
import java.awt.GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT
import java.awt.GraphicsEnvironment
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import kotlin.math.roundToInt
import java.awt.Window as AwtWindow
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * What a window's content gets: its AWT frame, and, when Compose's own [Window] hosts it, that
 * window's [FrameWindowScope] (the macOS menu bar and title bar need it; neither exists on Linux).
 */
class AppWindowScope(
    val window: JFrame,
    val frameScope: FrameWindowScope?,
)

/**
 * A top-level window: Compose's [Window] everywhere it can draw, and a Swing-drawn [WaylandWindow]
 * when the app runs natively on Wayland ([WaylandDisplay]), where Compose's window surface can't.
 * [fullscreenDevice] is the screen a [WindowPlacement.Fullscreen] placement uses on Wayland, where a
 * window can't be placed on a screen first; elsewhere the window's position picks it.
 */
@Composable
fun AppWindow(
    onCloseRequest: () -> Unit,
    state: WindowState,
    title: String,
    icon: Painter? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    alwaysOnTop: Boolean = false,
    fullscreenDevice: GraphicsDevice? = null,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    visible: Boolean = true,
    content: @Composable AppWindowScope.() -> Unit,
) {
    if (OffscreenProtocol.enabled()) {
        OffscreenWindow(state, title, content)
    } else if (WaylandDisplay.isActive) {
        WaylandWindow(onCloseRequest, state, title, icon, undecorated, transparent, resizable, alwaysOnTop, fullscreenDevice, onPreviewKeyEvent, visible, content)
    } else {
        Window(
            onCloseRequest = onCloseRequest,
            state = state,
            visible = visible,
            title = title,
            icon = icon,
            undecorated = undecorated,
            transparent = transparent,
            resizable = resizable,
            alwaysOnTop = alwaysOnTop,
            onPreviewKeyEvent = onPreviewKeyEvent,
        ) {
            val scope = remember(window) { AppWindowScope(window, this) }
            // Skia picks the renderer when the window first draws, and falls back to software if the
            // GPU fails later: the drawing follows it (SoftwareDrawing).
            DisposableEffect(window) {
                var open = true
                val update = {
                    if (open) {
                        val api = window.renderApi
                        SoftwareDrawing.report(window, api.isSoftware())
                        Log.i("AppWindow") { "Skia renders with $api" }
                    }
                }
                update()
                window.onRenderApiChanged(update)
                onDispose {
                    // The listener can't be removed: it stops reporting instead.
                    open = false
                    SoftwareDrawing.forget(window)
                }
            }
            ProvideFramePrefetch(window) { ProvideDesktopUiScale { scope.content() } }
        }
    }
}

/**
 * A window drawn off screen ([OffscreenHost]), with `AMETHYST_OFFSCREEN=1`: the same content,
 * composed in a root of its own with the parent's locals carried over (as [WaylandWindow] does),
 * at the window's size, for agents and the device panel to look at and drive. The [JFrame] the
 * content may ask for is never shown.
 */
@Composable
private fun OffscreenWindow(
    state: WindowState,
    title: String,
    content: @Composable AppWindowScope.() -> Unit,
) {
    val currentContent by rememberUpdatedState(content)
    val parentLocals by rememberUpdatedState(currentCompositionLocalContext)
    val frame = remember { JFrame(title) }
    DisposableEffect(frame) {
        val width =
            state.size.width.value
                .takeIf { it.isFinite() && it > 0 }
                ?.toInt() ?: OFFSCREEN_WIDTH
        val height =
            state.size.height.value
                .takeIf { it.isFinite() && it > 0 }
                ?.toInt() ?: OFFSCREEN_HEIGHT
        val scope = AppWindowScope(frame, frameScope = null)
        val host =
            OffscreenHost(title, width, height, frame) {
                CompositionLocalProvider(parentLocals) { ProvideDesktopUiScale { currentContent(scope) } }
            }
        host.start()
        Log.i("AppWindow") { "\"$title\" draws off screen at ${width}x$height on localhost:${host.port}" }
        onDispose {
            host.close()
            frame.dispose()
        }
    }
}

private const val OFFSCREEN_WIDTH = 1280
private const val OFFSCREEN_HEIGHT = 800

/**
 * A [JFrame] holding a [ComposePanel] that draws through Swing ([RenderSettings.SwingGraphics]):
 * Skiko renders each frame on the CPU and Swing hands it to the compositor. Compose's [Window] can't
 * be told to draw that way (its panel always asks Skiko for a native surface, which needs X11), so
 * this does what it does for the parts the app uses: the [WindowState] both ways, the close request,
 * window-wide key handling and the crash window.
 *
 * Wayland doesn't let a window place itself or learn where it is. The position in [state] is left
 * as it came (the one saved on X11, say) and only filled in when it had none, so the size can be
 * saved; the compositor ignores it on the way in.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WaylandWindow(
    onCloseRequest: () -> Unit,
    state: WindowState,
    title: String,
    icon: Painter?,
    undecorated: Boolean,
    transparent: Boolean,
    resizable: Boolean,
    alwaysOnTop: Boolean,
    fullscreenDevice: GraphicsDevice?,
    onPreviewKeyEvent: (KeyEvent) -> Boolean,
    visible: Boolean,
    content: @Composable AppWindowScope.() -> Unit,
) {
    val currentContent by rememberUpdatedState(content)
    val currentOnCloseRequest by rememberUpdatedState(onCloseRequest)
    val currentOnPreviewKeyEvent by rememberUpdatedState(onPreviewKeyEvent)
    val exceptionHandlerFactory = LocalWindowExceptionHandlerFactory.current
    // The panel's composition is a root of its own, not a child of this one as Compose's Window's is,
    // so the locals provided around this window (the theme, the platform ports) are carried over.
    val parentLocals by rememberUpdatedState(currentCompositionLocalContext)

    val frame = remember { WaylandFrame() }

    // Only what changed: each setter reaches the compositor even with the same value, and the video
    // overlay recomposes with every tick of the player's clock.
    SideEffect {
        if (frame.title != title) frame.title = title
        if (frame.isResizable != resizable) frame.isResizable = resizable
        if (frame.isAlwaysOnTop != alwaysOnTop) frame.isAlwaysOnTop = alwaysOnTop
        if (frame.isDisplayable && frame.isVisible != visible) frame.isVisible = visible
        frame.fullscreenDevice = fullscreenDevice
    }

    DisposableEffect(frame) {
        // Before the placement below: effects run ahead of the SideEffect that keeps it current.
        frame.fullscreenDevice = fullscreenDevice
        val panel = ComposePanel(renderSettings = RenderSettings.SwingGraphics())
        val scope = AppWindowScope(frame, frameScope = null)
        panel.exceptionHandler = exceptionHandlerFactory.exceptionHandler(frame)
        panel.setContent {
            // The panel's own window locals (density, window info, focus) win over the parent's.
            val windowLocals = currentCompositionLocalContext
            CompositionLocalProvider(parentLocals) {
                CompositionLocalProvider(windowLocals) { ProvideFramePrefetch(frame) { ProvideDesktopUiScale { currentContent(scope) } } }
            }
        }

        frame.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        frame.isUndecorated = undecorated
        if (transparent && frame.graphicsConfiguration.device.isWindowTranslucencySupported(PERPIXEL_TRANSLUCENT)) {
            frame.background = Color(0, 0, 0, 0)
            panel.background = Color(0, 0, 0, 0)
        }
        icon?.let { frame.iconImage = it.toAwtImage(Density(1f), LayoutDirection.Ltr, Size(ICON_SIZE, ICON_SIZE)) }
        if (transparent) {
            frame.contentPane.add(panel)
        } else {
            frame.contentPane = OpaqueComposeHost(panel)
        }

        frame.applySize(state.size)
        when (val position = state.position) {
            is WindowPosition.Absolute -> frame.setLocation(position.x.value.roundToInt(), position.y.value.roundToInt())
            is WindowPosition.Aligned -> frame.setLocationRelativeTo(null)
            WindowPosition.PlatformDefault -> frame.isLocationByPlatform = true
        }

        val closeListener =
            object : WindowAdapter() {
                override fun windowClosing(e: WindowEvent) = currentOnCloseRequest()

                override fun windowStateChanged(e: WindowEvent) {
                    state.isMinimized = frame.extendedState and Frame.ICONIFIED != 0
                    val placement = frame.placement()
                    frame.reportedPlacement = placement
                    state.placement = placement
                }
            }
        frame.addWindowListener(closeListener)
        frame.addWindowStateListener(closeListener)

        val boundsListener =
            object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) = saveFloatingBounds()

                override fun componentMoved(e: ComponentEvent) = saveFloatingBounds()

                private fun saveFloatingBounds() {
                    if (frame.placement() != WindowPlacement.Floating) return
                    // Full screen the compositor entered (a shortcut) is not reported to AWT: a frame
                    // covering its screen is not a floating size worth keeping.
                    if (frame.size == frame.graphicsConfiguration?.bounds?.size) return
                    frame.reportedSize = DpSize(frame.width.dp, frame.height.dp)
                    state.size = frame.reportedSize
                    // Saved bounds need a position; what AWT reports here means nothing on Wayland.
                    if (state.position !is WindowPosition.Absolute) state.position = WindowPosition(frame.x.dp, frame.y.dp)
                }
            }
        frame.addComponentListener(boundsListener)

        // Compose's Window runs onPreviewKeyEvent ahead of the focused composable; a dispatcher on
        // this window's AWT keys does the same here.
        val keyDispatcher =
            KeyEventDispatcher { event ->
                val source = event.component
                val owner = source as? AwtWindow ?: source?.let { SwingUtilities.getWindowAncestor(it) }
                owner === frame && currentOnPreviewKeyEvent(event.toComposeKeyEvent())
            }
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher)

        // As if the frame had reported what it opens with. A phone's compositor, or a tiling one, gives
        // the window another size at once, and applying the saved size and placement again after that
        // shrank it back, leaving the rest of the screen black.
        frame.reportedSize = state.size
        frame.reportedPlacement = state.placement
        frame.isVisible = visible
        if (!transparent) frame.rootPane.paintWithoutSwingBuffer()
        if (state.placement != WindowPlacement.Floating) frame.applyPlacement(state.placement)
        // Swing-drawn: Skia renders every frame on the CPU.
        SoftwareDrawing.report(frame, software = true)

        onDispose {
            SoftwareDrawing.forget(frame)
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher)
            frame.removeWindowListener(closeListener)
            frame.removeWindowStateListener(closeListener)
            frame.removeComponentListener(boundsListener)
            frame.fullScreenDevice()?.fullScreenWindow = null
            panel.dispose()
            frame.dispose()
        }
    }

    // The app changing the state (going full screen, say) after the window opened. A value the frame
    // itself reported is not applied back: mid-resize the frame has already moved on, and setting the
    // older size would snap it back.
    LaunchedEffect(frame) {
        snapshotFlow { state.placement }.collect { if (it != frame.reportedPlacement && it != frame.placement()) frame.applyPlacement(it) }
    }
    LaunchedEffect(frame) {
        snapshotFlow { state.size }.collect { size ->
            if (size != frame.reportedSize && size.isSpecified && frame.placement() == WindowPlacement.Floating) frame.applySize(size)
        }
    }
}

/**
 * The Compose event for an AWT key event, as Compose's own window builds it before dispatching. The
 * builder is internal to Compose (its own conversion is `internal`), hence the opt-in.
 */
@OptIn(InternalComposeUiApi::class)
internal fun AwtKeyEvent.toComposeKeyEvent(): KeyEvent =
    KeyEvent(
        key = Key(keyCode, keyLocation),
        type =
            when (id) {
                AwtKeyEvent.KEY_PRESSED -> KeyEventType.KeyDown
                AwtKeyEvent.KEY_RELEASED -> KeyEventType.KeyUp
                else -> KeyEventType.Unknown
            },
        codePoint = keyChar.code,
        isCtrlPressed = isControlDown,
        isMetaPressed = isMetaDown,
        isAltPressed = isAltDown,
        isShiftPressed = isShiftDown,
        nativeEvent = this,
    )

/**
 * The JetBrains Runtime's Wayland toolkit tears every window down from a shutdown hook, on its own
 * thread, and a [ComposePanel] refuses to be detached off the event thread: each logout or kill
 * left a "crash" report for the next start. The JVM is exiting then, and the compositor drops the
 * window's surfaces when the process disconnects, so off the event thread the teardown is skipped.
 * Closing a window normally detaches it on the event thread, as before.
 */
internal class WaylandFrame : JFrame() {
    /** The last size and placement this frame reported to its [WindowState], on the event thread. */
    var reportedSize: DpSize = DpSize.Unspecified
    var reportedPlacement: WindowPlacement? = null

    /** Where [WindowPlacement.Fullscreen] goes; null for the screen the frame is on. */
    var fullscreenDevice: GraphicsDevice? = null

    override fun removeNotify() {
        if (EventQueue.isDispatchThread()) super.removeNotify()
    }
}

/** A dialog that skips the same shutdown-time teardown as [WaylandFrame]. */
internal class WaylandDialog(
    owner: AwtWindow?,
    modality: Dialog.ModalityType,
) : JDialog(owner, modality) {
    override fun removeNotify() {
        if (EventQueue.isDispatchThread()) super.removeNotify()
    }
}

/**
 * Has Swing paint this component and those in it straight into the window, not into its own buffer first,
 * which would only add a copy of every frame: Skiko hands over finished pixels, and on Wayland the window
 * is itself a buffer that the compositor sees only when Swing is done painting.
 */
private fun JComponent.paintWithoutSwingBuffer() {
    isDoubleBuffered = false
    components.forEach { (it as? JComponent)?.paintWithoutSwingBuffer() }
}

private fun JFrame.applySize(size: DpSize) {
    val width = if (size.width.isSpecified) size.width.value.roundToInt() else DEFAULT_WIDTH
    val height = if (size.height.isSpecified) size.height.value.roundToInt() else DEFAULT_HEIGHT
    setSize(width, height)
}

/** The screen this frame is full screen on, whichever that is. */
private fun JFrame.fullScreenDevice(): GraphicsDevice? = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.firstOrNull { it.fullScreenWindow === this }

private fun JFrame.placement(): WindowPlacement =
    when {
        fullScreenDevice() != null -> WindowPlacement.Fullscreen
        extendedState and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH -> WindowPlacement.Maximized
        else -> WindowPlacement.Floating
    }

private fun WaylandFrame.applyPlacement(placement: WindowPlacement) {
    when (placement) {
        WindowPlacement.Fullscreen -> {
            val device = fullscreenDevice ?: graphicsConfiguration?.device ?: return
            if (device.isFullScreenSupported) device.fullScreenWindow = this
        }

        WindowPlacement.Maximized -> {
            fullScreenDevice()?.fullScreenWindow = null
            extendedState = extendedState or Frame.MAXIMIZED_BOTH
        }

        WindowPlacement.Floating -> {
            fullScreenDevice()?.fullScreenWindow = null
            extendedState = extendedState and Frame.MAXIMIZED_BOTH.inv()
        }
    }
}

private const val ICON_SIZE = 256f
private const val DEFAULT_WIDTH = 800
private const val DEFAULT_HEIGHT = 600

private fun GraphicsApi.isSoftware() = this == GraphicsApi.SOFTWARE_FAST || this == GraphicsApi.SOFTWARE_COMPAT

/**
 * The content pane of an opaque Wayland window, holding its [ComposePanel].
 *
 * Swing paints a component's opaque ancestor before the component, so every frame Skiko's Swing
 * painter drew began with this pane filling its background, at scale 2 5% of the UI thread. The
 * frame is opaque and covers the whole pane, so the pane paints nothing of its own.
 *
 * Not drawing the frame with `AlphaComposite.Src` instead of the default blend: Java2D has no fast
 * loop for it here and took the generic one, 29% of the UI thread against the blend's 18%.
 */
private class OpaqueComposeHost(
    panel: ComposePanel,
) : JPanel(BorderLayout()) {
    init {
        add(panel)
    }

    override fun paintComponent(g: Graphics) {
        // Nothing: the panel covers the pane.
    }
}
