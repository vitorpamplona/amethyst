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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.notifications.NotificationTypeFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.dock_add_column
import com.vitorpamplona.amethyst.commons.resources.dock_column_articles
import com.vitorpamplona.amethyst.commons.resources.dock_column_bookmarks
import com.vitorpamplona.amethyst.commons.resources.dock_column_chess
import com.vitorpamplona.amethyst.commons.resources.dock_column_custom_feeds
import com.vitorpamplona.amethyst.commons.resources.dock_column_discover
import com.vitorpamplona.amethyst.commons.resources.dock_column_drafts
import com.vitorpamplona.amethyst.commons.resources.dock_column_follow_packs
import com.vitorpamplona.amethyst.commons.resources.dock_column_hashtag
import com.vitorpamplona.amethyst.commons.resources.dock_column_home
import com.vitorpamplona.amethyst.commons.resources.dock_column_messages
import com.vitorpamplona.amethyst.commons.resources.dock_column_my_profile
import com.vitorpamplona.amethyst.commons.resources.dock_column_notifications
import com.vitorpamplona.amethyst.commons.resources.dock_column_relays
import com.vitorpamplona.amethyst.commons.resources.dock_column_search
import com.vitorpamplona.amethyst.commons.resources.dock_column_settings
import com.vitorpamplona.amethyst.commons.resources.dock_column_wallet
import com.vitorpamplona.amethyst.commons.resources.dock_pin_screen
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications.notificationTypeFilterLabel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import org.jetbrains.compose.resources.StringResource

/** One thing a new column can show: its name, the icon that marks it, and where it goes. */
private class ColumnChoice(
    val label: StringResource,
    val icon: MaterialSymbol,
    val route: Route,
)

/** What a new column can show, besides the screen on now. */
private fun columnChoices(myPubKey: String): List<ColumnChoice> =
    listOf(
        ColumnChoice(Res.string.dock_column_home, MaterialSymbols.Home, Route.Home),
        ColumnChoice(Res.string.dock_column_notifications, MaterialSymbols.Notifications, Route.Notification()),
        ColumnChoice(Res.string.dock_column_messages, MaterialSymbols.Chat, Route.Message),
        ColumnChoice(Res.string.dock_column_discover, MaterialSymbols.Explore, Route.Discover()),
        ColumnChoice(Res.string.dock_column_search, MaterialSymbols.Search, Route.Search()),
        ColumnChoice(Res.string.dock_column_articles, MaterialSymbols.AutoMirrored.Article, Route.Articles),
        ColumnChoice(Res.string.dock_column_bookmarks, MaterialSymbols.Bookmark, Route.Bookmarks),
        ColumnChoice(Res.string.dock_column_my_profile, MaterialSymbols.Person, Route.Profile(myPubKey)),
        ColumnChoice(Res.string.dock_column_custom_feeds, MaterialSymbols.AutoMirrored.Feed, Route.CustomFeeds),
        ColumnChoice(Res.string.dock_column_drafts, MaterialSymbols.Drafts, Route.Drafts),
        ColumnChoice(Res.string.dock_column_wallet, MaterialSymbols.AccountBalanceWallet, Route.Wallet),
        ColumnChoice(Res.string.dock_column_chess, MaterialSymbols.ChessKnight, Route.Chess),
        ColumnChoice(Res.string.dock_column_follow_packs, MaterialSymbols.Groups, Route.FollowPacks),
        ColumnChoice(Res.string.dock_column_relays, MaterialSymbols.Dns, Route.EditRelays),
        ColumnChoice(Res.string.dock_column_settings, MaterialSymbols.Settings, Route.AllSettings),
    )

/**
 * The hashtag a typed [input] names, lowercased like every other way into a hashtag feed, or null
 * when it is not one word: "a b" or "#a #b" would make a column that matches nothing.
 */
internal fun columnHashtag(input: String): String? {
    val tag = input.trim().removePrefix("#").lowercase()
    return tag.takeIf { it.isNotEmpty() && it.none { c -> c.isWhitespace() || c == '#' } }
}

/**
 * What a new column of the dock shows, while [DockController.pickingColumn] is set: the screen on
 * now ([onPinScreen]), a section, or a hashtag. Each opens as a pinned screen in a column of its own.
 */
@Composable
internal fun DockAddColumnDialog(
    controller: DockController,
    accountViewModel: AccountViewModel,
    onPinScreen: () -> Unit,
) {
    if (!controller.pickingColumn) return
    val dismiss = { controller.pickingColumn = false }
    val pick = { route: Route ->
        controller.pickingColumn = false
        controller.addColumn(route)
        Unit
    }
    var hashtag by remember { mutableStateOf("") }
    val tag = columnHashtag(hashtag)
    AlertDialog(
        onDismissRequest = dismiss,
        // A dialog's default surfaceContainerHigh is the field's own fill; one step lower keeps it visible.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringRes(Res.string.dock_add_column)) },
        text = {
            Column(
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
            ) {
                FormCard {
                    PickRow(stringRes(Res.string.dock_pin_screen), MaterialSymbols.PushPin) {
                        controller.pickingColumn = false
                        onPinScreen()
                    }
                }
                FormCard {
                    columnChoices(accountViewModel.account.signer.pubKey).forEachIndexed { index, choice ->
                        if (index > 0) FormDivider(PickRowDividerIndent)
                        PickRow(stringRes(choice.label), choice.icon) { pick(choice.route) }
                        if (choice.route is Route.Notification) NotificationTypeChoices(pick)
                    }
                }
                // The tag icon names the field; Done or the button opens the column.
                FormTextField(
                    value = hashtag,
                    onValueChange = { hashtag = it },
                    placeholder = stringRes(Res.string.dock_column_hashtag),
                    leadingIcon = MaterialSymbols.Tag,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (tag != null) pick(Route.Hashtag(tag)) }),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (tag != null) pick(Route.Hashtag(tag)) }, enabled = tag != null) { Text(stringRes(Res.string.dock_add_column)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

/** A notifications column that starts on one kind: replies, reposts, reactions or zaps. */
@Composable
private fun NotificationTypeChoices(pick: (Route) -> Unit) {
    FlowRow(
        // Lined up with the row text above, so the chips read as part of the Notifications row.
        modifier = Modifier.fillMaxWidth().padding(start = PickRowDividerIndent, end = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NotificationTypeFilter.entries
            .filter { it != NotificationTypeFilter.ALL }
            .forEach { filter ->
                AssistChip(
                    onClick = { pick(Route.Notification(typeFilter = filter)) },
                    label = {
                        Text(
                            text = stringRes(notificationTypeFilterLabel(filter)),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    },
                )
            }
    }
}

/** Where the text of a [PickRow] starts: the row padding, the icon and the gap after it. */
private val PickRowDividerIndent = 52.dp

/** A compact choice in a [FormCard]: its icon, its name; the whole row picks it. */
@Composable
private fun PickRow(
    label: String,
    icon: MaterialSymbol,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
