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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEntries
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_authors
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_hashtags
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_entry_count_updated
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_subscribe
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_unsubscribe
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_untitled
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_word_count_updated
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.more_options
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.resources.settings_section_threads
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.Size25dp
import com.vitorpamplona.amethyst.commons.ui.theme.StdPadding
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import org.jetbrains.compose.resources.StringResource

/** A mute set's name as every screen shows it: a missing or blank title reads "Untitled list". */
@Composable
fun muteSetTitle(title: String?): String = title?.takeIf { it.isNotBlank() } ?: stringRes(Res.string.hidden_words_lists_untitled)

/**
 * A labelled switch the whole row toggles: "Start from my hidden words" on the form, "Hide these
 * for me too" in the editor. The switch itself takes no clicks, so one tap is one change.
 */
@Composable
internal fun MuteSetSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    supporting: String? = null,
    enabled: Boolean = true,
) {
    // Deprecated: the replacement overload takes ListItemShapes and ListItemElevation: not a drop-in.
    @Suppress("DEPRECATION")
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = supporting?.let { { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
    )
}

/** What the mute set screens show instead of signing when the account has no private key. */
internal fun AccountViewModel.toastReadOnly() = toastManager.toast(Res.string.read_only_user, Res.string.login_with_a_private_key_to_be_able_to_sign_events)

/**
 * Subscribe or Unsubscribe, as [isSubscribed] says: the card's button and the detail screen's.
 * Off while [isSwitching], so a second tap sends nothing.
 */
@Composable
internal fun MuteSetSubscribeButton(
    isSubscribed: Boolean,
    isSwitching: Boolean,
    onSubscribedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isSubscribed) {
        OutlinedButton(onClick = { onSubscribedChange(false) }, enabled = !isSwitching, modifier = modifier) {
            Text(stringRes(Res.string.hidden_words_lists_unsubscribe))
        }
    } else {
        Button(onClick = { onSubscribedChange(true) }, enabled = !isSwitching, modifier = modifier) {
            Text(stringRes(Res.string.hidden_words_lists_subscribe))
        }
    }
}

/** The mute set screens' overflow menu: a More Options button, and [items] with a way to close it. */
@Composable
internal fun MuteSetOverflowMenu(items: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }

    IconButton(onClick = { open = true }) {
        Icon(symbol = MaterialSymbols.MoreVert, contentDescription = stringRes(Res.string.more_options), modifier = Modifier.size(22.dp))
    }

    RoundedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        RoundedMenuSection {
            items { open = false }
        }
    }
}

/**
 * A set's people, hashtags and threads, one section each, drawn only when it has any. [trailing]
 * gets each entry as [com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEntries.parse]
 * reads it back.
 */
internal fun LazyListScope.muteSetEntries(
    entries: MuteSetEntries,
    userLabel: @Composable (HexKey) -> Unit,
    trailing: @Composable (String) -> Unit = {},
) {
    entrySection("p", Res.string.custom_feeds_authors, entries.users, { it.hexToByteArray().toNpub() }, trailing, userLabel)
    entrySection("t", Res.string.custom_feeds_hashtags, entries.hashtags, { "#$it" }, trailing) { Text("#$it", fontWeight = FontWeight.Bold) }
    entrySection("e", Res.string.settings_section_threads, entries.threads, { NNote.create(it) }, trailing) {
        val id = remember(it) { NNote.create(it) }
        Text(id, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
    }
}

private fun LazyListScope.entrySection(
    key: String,
    title: StringResource,
    entries: Set<String>,
    toText: (String) -> String,
    trailing: @Composable (String) -> Unit,
    label: @Composable (String) -> Unit,
) {
    if (entries.isEmpty()) return
    item(key = "entries:$key") { SectionHeader(stringRes(title)) }
    items(entries.toList(), key = { "$key:$it" }) { entry ->
        Row(modifier = Modifier.fillMaxWidth().then(StdPadding), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { label(entry) }
            trailing(remember(entry) { toText(entry) })
        }
        HorizontalDivider(thickness = DividerThickness)
    }
}

/** A muted person's row label: the picture and the name. */
@Composable
internal fun MuteSetUserLabel(
    pubKey: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UserPicture(pubKey, Size25dp, accountViewModel = accountViewModel, nav = nav)
        Text(observeUserNameByHex(pubKey, accountViewModel), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How much a set holds and when it last changed: in words, or in entries when it has other kinds too. */
@Composable
internal fun muteSetCountUpdated(set: OwnedMuteSet): String {
    val words = set.distinctWords.size
    val updated = timeAgo(set.createdAt, prefix = "")
    if (set.entries.isEmpty()) return pluralStringRes(Res.plurals.hidden_words_lists_word_count_updated, words, words, updated)
    val count = words + set.entries.size
    return pluralStringRes(Res.plurals.hidden_words_lists_entry_count_updated, count, count, updated)
}
