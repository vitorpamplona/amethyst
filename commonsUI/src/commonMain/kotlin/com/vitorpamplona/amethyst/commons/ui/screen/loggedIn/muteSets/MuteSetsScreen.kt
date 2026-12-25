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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.muteSets.throwIfFailed
import com.vitorpamplona.amethyst.commons.notices.SignerNotice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator_identifier
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator_over_limit
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator_word_count_updated
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_entry_count_updated
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_hint
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_new_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_subscribed
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_title
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_unavailable_explainer
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_unavailable_title
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_your_lists
import com.vitorpamplona.amethyst.commons.ui.components.RemoveButton
import com.vitorpamplona.amethyst.commons.ui.components.UserAvatar
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.fabBottomBarPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.Size40dp
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/** Room under the last row for the "New list" button, so it never covers the hint or a Remove button. */
private val FabClearance = 88.dp

/** How much of an unavailable set's `d` tag its row shows. */
private const val SHORT_IDENTIFIER_LENGTH = 8

/**
 * The account's own mute sets and the ones it subscribes to. A subscription to one of its own sets
 * shows in both sections: owning a set does not apply it, subscribing does.
 */
@Composable
fun MuteSetsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val owned by accountViewModel.account.ownedMuteSets.flow
        .collectAsStateWithLifecycle()
    val subscribed by accountViewModel.account.subscribedMuteSets.flow
        .collectAsStateWithLifecycle()
    val ownedRows = remember(owned) { owned.toImmutableList() }
    val subscribedRows = remember(subscribed) { subscribed.toImmutableList() }

    Scaffold(
        topBar = {
            TopBarWithBackButton(caption = stringRes(Res.string.hidden_words_lists_title), nav)
        },
        floatingActionButton = {
            NewMuteSetFab(
                onClick = { nav.nav(Route.MuteSetMetadataEdit()) },
                modifier = Modifier.fabBottomBarPadding(nav),
            )
        },
    ) { padding ->
        MuteSetsList(
            owned = ownedRows,
            subscribed = subscribedRows,
            onOpenOwned = { nav.nav(Route.MuteSetEditor(it.identifier)) },
            modifier = Modifier.padding(padding),
        ) { set ->
            SubscribedMuteSetRow(
                set = set,
                curatorName = { observeUserNameByHex(set.curator, accountViewModel) },
                curatorPicture = { UserPicture(set.curator, Size40dp, accountViewModel = accountViewModel, nav = nav) },
                onOpen = { nav.nav(Route.MuteSetView(set.curator, set.address.dTag)) },
                onRemove = { unsubscribe(accountViewModel, set.address) },
            )
        }
    }
}

private fun unsubscribe(
    accountViewModel: AccountViewModel,
    address: Address,
) {
    if (!accountViewModel.isWriteable()) {
        accountViewModel.notices.notify(SignerNotice.ReadOnly)
        return
    }
    accountViewModel.launchSigner {
        accountViewModel.account.unsubscribeFromMuteSet(address).throwIfFailed()
    }
}

/**
 * The hub's list, from plain data. [subscribedRow] draws one subscribed set, so the screen can
 * load the curator's profile and a preview can pass a name instead.
 */
@Composable
fun MuteSetsList(
    owned: ImmutableList<OwnedMuteSet>,
    subscribed: ImmutableList<SubscribedMuteSet>,
    onOpenOwned: (OwnedMuteSet) -> Unit,
    modifier: Modifier = Modifier,
    subscribedRow: @Composable (SubscribedMuteSet) -> Unit,
) {
    if (owned.isEmpty() && subscribed.isEmpty()) {
        EmptyMuteSets(modifier)
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 10.dp, bottom = FabClearance),
    ) {
        if (owned.isNotEmpty()) {
            item(key = "owned-header") { SectionHeader(stringRes(Res.string.hidden_words_lists_your_lists)) }
            items(owned, key = { "owned:" + it.identifier }) { set ->
                OwnedMuteSetRow(set, onClick = { onOpenOwned(set) })
                HorizontalDivider(thickness = DividerThickness)
            }
        }
        if (subscribed.isNotEmpty()) {
            item(key = "subscribed-header") { SectionHeader(stringRes(Res.string.hidden_words_lists_subscribed)) }
            items(subscribed, key = { "subscribed:" + it.address.toValue() }) { set ->
                subscribedRow(set)
                HorizontalDivider(thickness = DividerThickness)
            }
        }
        item(key = "hint") {
            Text(
                text = stringRes(Res.string.hidden_words_lists_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun EmptyMuteSets(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            symbol = MaterialSymbols.AutoMirrored.FormatListBulleted,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(64.dp),
        )
        Text(
            text = stringRes(Res.string.hidden_words_lists_hint),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
    }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun OwnedMuteSetRow(
    set: OwnedMuteSet,
    onClick: () -> Unit,
) {
    MuteSetRow(
        title = muteSetTitle(set.title),
        supporting = muteSetCountUpdated(set),
        onClick = onClick,
    )
}

/**
 * One subscribed set in any of its states; only an unavailable one has no tap target. Every row
 * names the curator, and an unavailable one adds the start of the set's `d` tag, so two missing
 * sets by one curator still read differently. The screen's picture opens the curator's profile, as
 * an author's picture does everywhere; the rest of the row opens the set. Unsubscribing from a set
 * that loads is the detail screen's job.
 */
@Composable
fun SubscribedMuteSetRow(
    set: SubscribedMuteSet,
    curatorName: @Composable () -> String,
    curatorPicture: @Composable () -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    if (set.state == SubscribedMuteSet.State.Unavailable) {
        MuteSetRow(
            title = stringRes(Res.string.hidden_words_lists_unavailable_title),
            supporting = stringRes(Res.string.hidden_words_lists_by_curator_identifier, curatorName(), set.address.dTag.take(SHORT_IDENTIFIER_LENGTH)),
            detail = stringRes(Res.string.hidden_words_lists_unavailable_explainer),
            onClick = null,
            leading = curatorPicture,
            trailing = { RemoveButton(onClick = onRemove) },
        )
        return
    }

    val overLimit = set.state == SubscribedMuteSet.State.OverLimit
    MuteSetRow(
        title = muteSetTitle(set.title),
        supporting =
            if (overLimit) {
                stringRes(Res.string.hidden_words_lists_by_curator_over_limit, curatorName())
            } else if (!set.entries.isEmpty()) {
                val count = set.words.size + set.entries.size
                stringRes(Res.string.hidden_words_lists_by_curator, curatorName()) + " \u00B7 " +
                    pluralStringRes(Res.plurals.hidden_words_lists_entry_count_updated, count, count, timeAgo(set.createdAt, prefix = ""))
            } else {
                pluralStringRes(
                    Res.plurals.hidden_words_lists_by_curator_word_count_updated,
                    set.words.size,
                    curatorName(),
                    set.words.size,
                    timeAgo(set.createdAt, prefix = ""),
                )
            },
        supportingColor = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = onOpen,
        leading = curatorPicture,
    )
}

@Composable
private fun MuteSetRow(
    title: String,
    supporting: String,
    onClick: (() -> Unit)?,
    detail: String? = null,
    supportingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {
        Icon(
            symbol = MaterialSymbols.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    },
) {
    // Deprecated: the replacement overload takes ListItemShapes and ListItemElevation: not a drop-in.
    @Suppress("DEPRECATION")
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            if (detail == null) {
                Text(supporting, color = supportingColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                Column {
                    Text(supporting, color = supportingColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, color = supportingColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        leadingContent = leading,
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

@Composable
fun NewMuteSetFab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExtendedFloatingActionButton(
        text = { Text(text = stringRes(Res.string.hidden_words_lists_new_list)) },
        icon = { Icon(symbol = MaterialSymbols.Add, contentDescription = null) },
        onClick = onClick,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

private const val PREVIEW_ME = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
private const val PREVIEW_CURATOR = "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194"

private fun previewOwned() =
    persistentListOf(
        OwnedMuteSet(
            address = MuteSetEvent.createAddress(PREVIEW_ME, "giveaway"),
            title = "Crypto giveaway spam",
            description = null,
            words = List(23) { "word$it" },
            createdAt = TimeUtils.now() - 2 * TimeUtils.ONE_DAY,
        ),
        OwnedMuteSet(
            address = MuteSetEvent.createAddress(PREVIEW_ME, "untitled"),
            title = null,
            description = null,
            words = listOf("one"),
            createdAt = TimeUtils.now() - 5 * TimeUtils.ONE_MINUTE,
        ),
    )

private fun previewSubscribed(
    dTag: String,
    title: String?,
    words: Int,
    state: SubscribedMuteSet.State,
) = SubscribedMuteSet(
    address = MuteSetEvent.createAddress(PREVIEW_CURATOR, dTag),
    relayHint = null,
    title = title,
    description = null,
    words = List(words) { "word$it" },
    rawWordCount = words,
    createdAt = if (state == SubscribedMuteSet.State.Unavailable) null else TimeUtils.now() - 3 * TimeUtils.ONE_HOUR,
    state = state,
)

private fun previewSubscribedInEveryState() =
    persistentListOf(
        previewSubscribed("phishing", "Phishing domains", 142, SubscribedMuteSet.State.Loaded),
        previewSubscribed("bait", "Engagement bait", 31, SubscribedMuteSet.State.Remembered),
        previewSubscribed("huge", "Every word ever", 900, SubscribedMuteSet.State.OverLimit),
        previewSubscribed("missing", null, 0, SubscribedMuteSet.State.Unavailable),
        previewSubscribed("deleted-airdrops", null, 0, SubscribedMuteSet.State.Unavailable),
    )

@Composable
private fun MuteSetsPreview(
    owned: ImmutableList<OwnedMuteSet>,
    subscribed: ImmutableList<SubscribedMuteSet>,
) {
    ThemeComparisonColumn {
        Scaffold(floatingActionButton = { NewMuteSetFab(onClick = {}) }) { padding ->
            MuteSetsList(owned, subscribed, onOpenOwned = {}, modifier = Modifier.padding(padding)) { set ->
                SubscribedMuteSetRow(
                    set = set,
                    curatorName = { "nostr.watch" },
                    curatorPicture = { UserAvatar(userHex = set.curator, pictureUrl = null, size = Size40dp) },
                    onOpen = {},
                    onRemove = {},
                )
            }
        }
    }
}

@Preview
@Composable
fun MuteSetsEmptyPreview() {
    MuteSetsPreview(owned = persistentListOf(), subscribed = persistentListOf())
}

@Preview
@Composable
fun MuteSetsOwnedOnlyPreview() {
    MuteSetsPreview(owned = previewOwned(), subscribed = persistentListOf())
}

@Preview
@Composable
fun MuteSetsSubscribedStatesPreview() {
    MuteSetsPreview(owned = previewOwned().subList(0, 1), subscribed = previewSubscribedInEveryState())
}
