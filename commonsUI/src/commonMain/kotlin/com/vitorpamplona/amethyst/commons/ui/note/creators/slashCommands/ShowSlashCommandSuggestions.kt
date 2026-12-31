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
package com.vitorpamplona.amethyst.commons.ui.note.creators.slashCommands

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands.SlashCommandCompletion
import com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands.SlashCommandTarget
import com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands.usage
import com.vitorpamplona.amethyst.commons.ui.note.types.slashCommands.LoadInstalledSlashCommands
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent

/**
 * The installed slash commands (NIP-CD) that a `/` typed at the start of [message] may become, for
 * an event like [target]. Picking one writes its trigger into [message], then calls [onChanged].
 */
@Composable
fun ShowSlashCommandSuggestions(
    message: TextFieldState,
    target: () -> SlashCommandTarget,
    accountViewModel: AccountViewModel,
    onChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Loaded past the trigger too: a pasted or restored invocation has no moment of typing it, and
    // sending one needs the definitions to know which relays its executors listen on.
    val mayInvoke by remember(message) { derivedStateOf { message.text.startsWith('/') } }
    if (!mayInvoke) return
    LoadInstalledSlashCommands(accountViewModel)

    val isTyping by remember(message) { derivedStateOf { SlashCommandCompletion.prefixOf(message.text) != null } }
    if (!isTyping) return

    val installed by accountViewModel.account.installedSlashCommands.definitions
        .collectAsStateWithLifecycle()
    val currentTarget by rememberUpdatedState(target)
    val suggestions by remember(message, accountViewModel) {
        derivedStateOf { SlashCommandCompletion.suggestions(message.text, installed, accountViewModel.userProfile().pubkeyHex, currentTarget()) }
    }
    if (suggestions.isEmpty()) return

    LazyColumn(contentPadding = PaddingValues(top = 10.dp), modifier = modifier) {
        items(suggestions, key = { it.addressTag() }) { command ->
            SlashCommandSuggestion(command, accountViewModel) {
                SlashCommandCompletion.triggerFor(command, suggestions)?.let {
                    message.setTextAndPlaceCursorAtEnd(it)
                    onChanged()
                }
            }
            HorizontalDivider(thickness = DividerThickness)
        }
    }
}

@Composable
private fun SlashCommandSuggestion(
    command: SlashCommandEvent,
    accountViewModel: AccountViewModel,
    onClick: () -> Unit,
) {
    val usage = remember(command) { command.usage() }
    val name = observeUserNameByHex(command.pubKey, accountViewModel)

    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(usage, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = listOfNotNull(command.title(), name).joinToString(" \u00B7 "),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        command.description()?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
