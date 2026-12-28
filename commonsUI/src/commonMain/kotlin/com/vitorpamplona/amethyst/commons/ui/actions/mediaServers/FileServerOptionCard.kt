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
package com.vitorpamplona.amethyst.commons.ui.actions.mediaServers

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.file_server
import com.vitorpamplona.amethyst.commons.resources.file_server_description
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuItemModifier
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * Where a composer's file (a voice message) uploads to, as a composer option card: one picker
 * tile with the chosen server, which opens the account's servers in a menu. The card can't be
 * removed: every upload needs a server.
 */
@Composable
fun FileServerOptionCard(
    fileServers: List<ServerName>,
    selectedServer: ServerName?,
    onSelect: (ServerName) -> Unit,
    enabled: Boolean = true,
) {
    val current = fileServers.firstOrNull { it == selectedServer } ?: fileServers.firstOrNull()
    val title = stringRes(Res.string.file_server)
    ComposerOptionCard(
        icon = MaterialSymbols.CloudUpload,
        title = title,
        summary = current?.name ?: stringRes(Res.string.file_server_description),
        info = stringRes(Res.string.file_server_description),
    ) {
        var open by remember { mutableStateOf(false) }
        Box {
            ComposerActionTile(
                label = title,
                value = current?.name,
                icon = MaterialSymbols.Dns,
                enabled = enabled && fileServers.size > 1,
                onClick = { open = true },
            )
            RoundedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                RoundedMenuSection {
                    fileServers.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.name) },
                            leadingIcon = { if (option == current) Icon(MaterialSymbols.Check, contentDescription = null) },
                            onClick = {
                                onSelect(option)
                                open = false
                            },
                            modifier = RoundedMenuItemModifier,
                        )
                    }
                }
            }
        }
    }
}
