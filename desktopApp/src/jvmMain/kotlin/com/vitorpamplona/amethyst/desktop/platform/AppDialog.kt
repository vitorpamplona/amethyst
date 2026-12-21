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
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.awt.RenderSettings
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.DialogState
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import java.awt.Color
import java.awt.Dialog
import java.awt.GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT
import java.awt.KeyEventPostProcessor
import java.awt.KeyboardFocusManager
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JDialog
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import kotlin.math.roundToInt
import java.awt.Window as AwtWindow

/** What a dialog's content gets: its AWT window. */
class AppDialogScope(
    val window: JDialog,
)

/**
 * A dialog in a window of its own: Compose's [DialogWindow] everywhere it can draw, and one Swing draws
 * when the app runs natively on Wayland, where opening Compose's throws (as for [AppWindow]).
 */
@Composable
fun AppDialog(
    onCloseRequest: () -> Unit,
    state: DialogState,
    title: String,
    icon: Painter? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    content: @Composable AppDialogScope.() -> Unit,
) {
    if (WaylandDisplay.isActive) {
        WaylandDialogWindow(onCloseRequest, state, title, icon, undecorated, transparent, resizable, onKeyEvent, content)
    } else {
        DialogWindow(
            onCloseRequest = onCloseRequest,
            state = state,
            title = title,
            icon = icon,
            undecorated = undecorated,
            transparent = transparent,
            resizable = resizable,
            onKeyEvent = onKeyEvent,
        ) {
            val scope = remember(window) { AppDialogScope(window) }
            scope.content()
        }
    }
}

/**
 * The same for a dialog as [WaylandWindow][AppWindow] is for a window. The compositor places it, over
 * the window it belongs to, so the position in [state] goes unused. Never wider or taller than the
 * screen: a phone's is narrower than these dialogs, and what hung over its edge could not be reached.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WaylandDialogWindow(
    onCloseRequest: () -> Unit,
    state: DialogState,
    title: String,
    icon: Painter?,
    undecorated: Boolean,
    transparent: Boolean,
    resizable: Boolean,
    onKeyEvent: (KeyEvent) -> Boolean,
    content: @Composable AppDialogScope.() -> Unit,
) {
    val currentContent by rememberUpdatedState(content)
    val currentOnCloseRequest by rememberUpdatedState(onCloseRequest)
    val currentOnKeyEvent by rememberUpdatedState(onKeyEvent)
    val exceptionHandlerFactory = LocalWindowExceptionHandlerFactory.current
    val parentLocals by rememberUpdatedState(currentCompositionLocalContext)
    // Not modal: the app's other windows stay usable, as with Compose's dialog when it has no owner.
    val dialog = remember { WaylandDialog(ownerWindow(), Dialog.ModalityType.MODELESS) }

    SideEffect {
        if (dialog.title != title) dialog.title = title
        if (dialog.isResizable != resizable) dialog.isResizable = resizable
    }

    DisposableEffect(dialog) {
        val panel = ComposePanel(renderSettings = RenderSettings.SwingGraphics())
        val scope = AppDialogScope(dialog)
        panel.exceptionHandler = exceptionHandlerFactory.exceptionHandler(dialog)
        panel.setContent {
            val windowLocals = currentCompositionLocalContext
            CompositionLocalProvider(parentLocals) {
                CompositionLocalProvider(windowLocals) { ProvideDesktopUiScale { currentContent(scope) } }
            }
        }
        dialog.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        dialog.isUndecorated = undecorated
        if (transparent && dialog.graphicsConfiguration.device.isWindowTranslucencySupported(PERPIXEL_TRANSLUCENT)) {
            dialog.background = Color(0, 0, 0, 0)
            panel.background = Color(0, 0, 0, 0)
        }
        icon?.let { dialog.setIconImage(it.toAwtImage(Density(1f), LayoutDirection.Ltr, Size(DIALOG_ICON_SIZE, DIALOG_ICON_SIZE))) }
        dialog.contentPane.add(panel)
        dialog.applySize(state.size)

        val closeListener =
            object : WindowAdapter() {
                override fun windowClosing(e: WindowEvent) = currentOnCloseRequest()
            }
        dialog.addWindowListener(closeListener)
        val sizeListener =
            object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) {
                    state.size = DpSize(dialog.width.dp, dialog.height.dp)
                }
            }
        dialog.addComponentListener(sizeListener)
        // After the content, as a key handler around it would be.
        val keys =
            KeyEventPostProcessor { event ->
                val source = event.component
                val owner = source as? AwtWindow ?: source?.let { SwingUtilities.getWindowAncestor(it) }
                owner === dialog && !event.isConsumed && currentOnKeyEvent(event.toComposeKeyEvent())
            }
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventPostProcessor(keys)
        dialog.setLocationRelativeTo(dialog.owner)
        dialog.isVisible = true

        onDispose {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventPostProcessor(keys)
            dialog.removeWindowListener(closeListener)
            dialog.removeComponentListener(sizeListener)
            panel.dispose()
            dialog.dispose()
        }
    }

    LaunchedEffect(dialog) {
        snapshotFlow { state.size }.collect { dialog.applySize(it) }
    }
}

/** The window in use, for the compositor to keep the dialog over it; any open one when none has the focus. */
private fun ownerWindow(): AwtWindow? =
    KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        ?: AwtWindow.getWindows().lastOrNull { it is WaylandFrame && it.isVisible }

private fun JDialog.applySize(size: DpSize) {
    if (!size.isSpecified) return
    val screen = (owner ?: this).graphicsConfiguration.bounds
    val width =
        size.width.value
            .roundToInt()
            .coerceAtMost(screen.width)
    val height =
        size.height.value
            .roundToInt()
            .coerceAtMost(screen.height)
    if (this.width != width || this.height != height) setSize(width, height)
}

private const val DIALOG_ICON_SIZE = 256f
