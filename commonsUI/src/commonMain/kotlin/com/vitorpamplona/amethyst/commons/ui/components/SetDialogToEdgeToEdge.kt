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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties

/**
 * Stretches the enclosing dialog's window over the whole activity and matches its system-bar
 * icon colours to the theme. Android only; other platforms' dialogs need no such fix.
 */
@Composable
expect fun SetDialogToEdgeToEdge()

/**
 * Properties for a full-window dialog drawn edge to edge (pair with [SetDialogToEdgeToEdge]). On
 * Android the dialog window also stops fitting the system bars; on Desktop it covers macOS's
 * transparent title bar and hands its inset to the content, whose top bars keep clear of the
 * traffic lights as they keep clear of Android's status bar.
 */
expect fun edgeToEdgeDialogProperties(
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
): DialogProperties

/**
 * Properties for a dialog that sizes and places its own card in the window (the composer's). On
 * Desktop it keeps the window's insets, macOS's title bar among them, for its content and for the
 * full-window dialogs it opens: a dialog fitted to the insets hands its content none, and a
 * drawing opened from the composer then put its Cancel under the traffic lights. The card keeps
 * clear of the title bar itself, by [com.vitorpamplona.amethyst.commons.ui.layouts.LocalTitleBarOverlay].
 */
expect fun cardDialogProperties(
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
): DialogProperties

/**
 * Properties for a full-screen media viewer that draws its own backdrop and its own open/close
 * animation: edge to edge, no platform scrim and no platform enter/exit animation where the
 * platform has them (desktop and iOS).
 */
expect fun mediaViewerDialogProperties(): DialogProperties
