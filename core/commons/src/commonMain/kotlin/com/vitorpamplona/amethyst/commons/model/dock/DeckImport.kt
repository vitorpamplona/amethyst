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
package com.vitorpamplona.amethyst.commons.model.dock

import com.vitorpamplona.amethyst.commons.model.deck.DeckLayout
import com.vitorpamplona.amethyst.commons.model.deck.DeckWorkspace

/**
 * What an account's deck from an older build becomes in the dock: [live], the layout on screen
 * now, and [named], one saved layout per workspace, so every workspace stays a pick away in the
 * dock's layouts menu.
 */
class DeckImport(
    val live: DockLayout,
    val named: Map<String, DockLayout>,
)

/**
 * Brings [deck] into the dock: each of its columns becomes a pinned screen in a column of its own,
 * at the dock's inner edge and in the deck's order, where the deck stood (between the main screen
 * and the dock), keeping its width.
 *
 * - [showing]: the user had the deck on, so the active workspace's columns join the dock on screen.
 *   Otherwise the dock on screen is left as it is.
 * - Every workspace is saved as a layout, named as the deck named it or [workspaceName] for one
 *   left blank; a name the dock already uses gets a number, never replacing what the user saved.
 * - An untouched deck (the one Notifications column every account started with) is saved as nothing.
 */
fun importDeck(
    deck: DeckLayout,
    into: DockLayout,
    showing: Boolean,
    takenNames: Set<String>,
    workspaceName: (index: Int) -> String,
    newId: () -> PanelId = PanelId::newScreen,
): DeckImport {
    val live = if (showing) into.withDeckColumns(deck.current, newId) else into
    if (!deck.isCustomized) return DeckImport(live, emptyMap())

    val base = into.screens.keys.fold(into) { layout, id -> layout.unpin(id) }
    val taken = takenNames.toMutableSet()
    val named = linkedMapOf<String, DockLayout>()
    deck.workspaces.forEachIndexed { index, workspace ->
        val wanted = workspace.name.trim().ifBlank { workspaceName(index) }
        var name = wanted
        var n = 2
        while (name in taken) name = "$wanted (${n++})"
        taken += name
        named[name] = base.withDeckColumns(workspace, newId)
    }
    return DeckImport(live, named)
}

/** [workspace]'s columns as pinned screens, each in a column of its own, before the dock's own columns. */
private fun DockLayout.withDeckColumns(
    workspace: DeckWorkspace,
    newId: () -> PanelId,
): DockLayout =
    workspace.columns.foldIndexed(this) { index, layout, column ->
        layout.addScreenColumn(newId(), DockLayout.encodeRoute(column.root), index = index, width = column.width)
    }
