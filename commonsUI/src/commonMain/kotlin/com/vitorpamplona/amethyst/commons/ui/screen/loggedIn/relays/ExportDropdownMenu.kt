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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.export_actions_dialog_title
import com.vitorpamplona.amethyst.commons.resources.export_as_text
import com.vitorpamplona.amethyst.commons.resources.export_as_zip
import com.vitorpamplona.amethyst.commons.resources.export_relay_settings
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.rememberFileSharer
import com.vitorpamplona.amethyst.commons.ui.components.rememberTextSharer
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayExporter
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayListCollection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayZipExporter
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.launch

@Composable
fun ExportDropdownMenu(collection: () -> RelayListCollection) {
    var expanded by remember { mutableStateOf(false) }
    val textSharer = rememberTextSharer()
    val fileSharer = rememberFileSharer()
    val scope = rememberCoroutineScope()

    IconButton(onClick = { expanded = true }) {
        Icon(
            symbol = MaterialSymbols.Share,
            contentDescription = stringRes(Res.string.export_relay_settings),
        )
    }

    if (expanded) {
        M3ActionDialog(
            title = stringRes(Res.string.export_actions_dialog_title),
            onDismiss = { expanded = false },
        ) {
            M3ActionSection {
                M3ActionRow(
                    icon = MaterialSymbols.Description,
                    text = stringRes(Res.string.export_as_text),
                ) {
                    expanded = false
                    scope.launch { RelayExporter(textSharer).export(collection()) }
                }
                M3ActionRow(
                    icon = MaterialSymbols.FolderZip,
                    text = stringRes(Res.string.export_as_zip),
                ) {
                    expanded = false
                    scope.launch { RelayZipExporter(fileSharer).export(collection()) }
                }
            }
        }
    }
}
