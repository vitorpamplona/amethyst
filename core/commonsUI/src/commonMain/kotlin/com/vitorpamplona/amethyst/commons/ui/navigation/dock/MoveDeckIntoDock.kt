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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.vitorpamplona.amethyst.commons.model.NavigationLayoutType
import com.vitorpamplona.amethyst.commons.model.dock.DockLayoutPreferences
import com.vitorpamplona.amethyst.commons.model.dock.importDeck
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dock_import_notice
import com.vitorpamplona.amethyst.commons.resources.dock_layouts
import com.vitorpamplona.amethyst.commons.resources.dock_workspace_number
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.flow.first

/**
 * Brings the deck of older builds into the dock, once per account: its columns become pinned
 * screens in columns of their own, on screen when the device had the deck on, and each workspace
 * becomes a saved layout ([importDeck]). A device that had the deck on runs the stack from then on.
 * The columns the legacy desktop app had and this one cannot show are told once.
 */
@Composable
fun MoveDeckIntoDock(
    accountViewModel: AccountViewModel,
    prefs: DockLayoutPreferences,
) {
    LaunchedEffect(accountViewModel, prefs) {
        val settings = accountViewModel.account.settings
        val layoutChoice = accountViewModel.settings.uiSettingsFlow.navigationLayout
        val deck = settings.deck.value
        val showing = layoutChoice.value == NavigationLayoutType.DECK
        val pending = !deck.importedToDock && (showing || deck.isCustomized || deck.importNotice.isNotEmpty())
        if (pending) {
            // Read what the device kept first: a change made before then would be overwritten by it.
            prefs.loaded.first { it }
            val names = deck.workspaces.indices.map { loadStringRes(Res.string.dock_workspace_number, it + 1) }
            val import = importDeck(deck, prefs.flow.value, showing, prefs.saved.value.keys, workspaceName = { names[it] })
            if (showing) prefs.update { import.live }
            import.named.forEach { (name, layout) -> prefs.saveAs(name, layout) }
            if (deck.importNotice.isNotEmpty()) {
                accountViewModel.toastManager.toast(Res.string.dock_layouts, Res.string.dock_import_notice, deck.importNotice.joinToString(", "))
            }
            settings.updateDeck { it.copy(importedToDock = true, importNotice = emptyList()) }
        }
        if (showing) layoutChoice.value = NavigationLayoutType.STACK
    }
}
