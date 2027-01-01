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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.PendingActions.Key.InList
import com.vitorpamplona.amethyst.commons.model.PendingActions.ListKind
import com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands.usage
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.kind_card_more
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.resources.slash_command_label
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.observeShown
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size25dp
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent

/** The arguments described in a card; the event is someone else's and may hold any number. */
private const val MAX_ARGS = 10

/**
 * A slash command (NIP-CD kind 31992) wherever its note is drawn: how it is written, what it does
 * and who runs it, with a button that adds it to the account's installed commands or takes it out.
 */
@Composable
fun RenderSlashCommand(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? SlashCommandEvent ?: return
    val usage = remember(event) { event.usage() }
    val args = remember(event) { event.args().filter { it.label != null || it.choices.isNotEmpty() } }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringRes(Res.string.slash_command_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        event.title()?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(usage, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        event.description()?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        args.take(MAX_ARGS).forEach { arg ->
            val details = listOfNotNull(arg.label, arg.choices.joinToString(" | ").ifEmpty { null }).joinToString(": ")
            Text(
                text = "${arg.name} \u00B7 $details",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (args.size > MAX_ARGS) {
            Text(stringRes(Res.string.kind_card_more, args.size - MAX_ARGS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            UserPicture(event.pubKey, Size25dp, accountViewModel = accountViewModel, nav = nav)
            Text(
                text = observeUserNameByHex(event.pubKey, accountViewModel),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            InstallSlashCommandButton(baseNote, event, accountViewModel)
        }
    }
}

@Composable
private fun InstallSlashCommandButton(
    note: Note,
    command: SlashCommandEvent,
    accountViewModel: AccountViewModel,
) {
    // Without a trigger it can't be invoked, so there is nothing to install.
    if (!accountViewModel.isWriteable() || command.command() == null) return

    val address = remember(command) { command.address() }
    val installed by accountViewModel.account.installedSlashCommands.flow
        .collectAsStateWithLifecycle()
    val isInstalled = observeShown(InList(ListKind.SLASH_COMMAND, address.toValue()), address in installed, accountViewModel)

    if (isInstalled) {
        OutlinedButton(onClick = { accountViewModel.uninstallSlashCommand(address) }) { Text(stringRes(Res.string.remove)) }
    } else {
        Button(onClick = { accountViewModel.installSlashCommand(AddressBookmark(address, note.relayHintUrl())) }) { Text(stringRes(Res.string.add)) }
    }
}
