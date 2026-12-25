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
package com.vitorpamplona.amethyst.commons.ui.navigation.dock

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.dock.PanelId
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dock_panel_assistant

/**
 * The assistant's panel, the same on every platform: its place, icon, name and width, and the
 * screen it steps aside on. What runs it differs (the Claude Code session on the desktop, the
 * user's AI key on Android), so each platform gives only its [waiting] badge, header [actions] and
 * [content].
 */
fun assistantPanelSpec(
    waiting: @Composable () -> Boolean,
    actions: @Composable RowScope.(DockPanelScope) -> Unit = {},
    content: @Composable (DockPanelScope) -> Unit,
): DockPanelSpec =
    DockPanelSpec(
        id = PanelId.ASSISTANT,
        icon = MaterialSymbols.AutoAwesome,
        title = Res.string.dock_panel_assistant,
        defaultWidth = ASSISTANT_PANEL_WIDTH,
        hidesOn = setOf(Route.ClaudeCodeSettingsAssistant::class),
        badge = { if (waiting()) PanelBadge.Attention else PanelBadge.None },
        actions = actions,
        content = content,
    )

private const val ASSISTANT_PANEL_WIDTH = 420f
