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
package com.vitorpamplona.amethyst.commons.ui.note.types.slashCommands

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.event.EventFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.observeNoteRelays
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.SlashCommandInvocation

private val ChipShape = RoundedCornerShape(8.dp)

/**
 * Draws [text] through [body], with a slash command it starts with (NIP-CD) as a chip above what
 * follows it. Only commands the account installed are recognized; every one the invocation
 * resolves to gets its chip. Any other text goes to [body] as it is.
 */
@Composable
fun WithSlashCommandChips(
    note: Note,
    text: String,
    accountViewModel: AccountViewModel,
    nav: INav,
    body: @Composable (String) -> Unit,
) {
    // Nearly every text stops here, before anything is observed.
    val invocation = remember(text) { SlashCommandInvocation.parse(text) } ?: return body(text)
    val event = note.event ?: return body(text)

    LoadInstalledSlashCommands(accountViewModel)
    val installed by accountViewModel.account.installedSlashCommands.definitions
        .collectAsStateWithLifecycle()
    // More relays may deliver it later, the one a command listens on among them.
    val seenOn by observeNoteRelays(note)
    val commands =
        remember(installed, invocation, event, seenOn) {
            val relays = seenOn.toSet().ifEmpty { null }
            installed.filter { it.isNamedBy(invocation) && it.isInScope(event.kind, event.pubKey, event.tags, relays) }
        }
    if (commands.isEmpty()) return body(text)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            commands.forEach { command -> key(command.addressTag()) { SlashCommandChip(command, nav) } }
        }
        if (invocation.argumentText.isNotBlank()) body(invocation.argumentText)
    }
}

/** The command's trigger and title; a tap opens its definition. */
@Composable
private fun SlashCommandChip(
    command: SlashCommandEvent,
    nav: INav,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = ChipShape,
        modifier = Modifier.clip(ChipShape).clickable { nav.nav(Route.Note(command.addressTag())) },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(symbol = MaterialSymbols.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("/${command.command().orEmpty()}", fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
            command.title()?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Keeps the installed commands' definitions loading while something on screen needs them. */
@Composable
fun LoadInstalledSlashCommands(accountViewModel: AccountViewModel) {
    val notes by accountViewModel.account.installedSlashCommands.flowNotes
        .collectAsStateWithLifecycle()
    notes.forEach { note -> key(note.idHex) { EventFinderFilterAssemblerSubscription(note, accountViewModel) } }
}
