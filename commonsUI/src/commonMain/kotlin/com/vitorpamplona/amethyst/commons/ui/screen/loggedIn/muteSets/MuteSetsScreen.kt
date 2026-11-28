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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserName
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator_over_limit
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator_word_count_updated
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_hint
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_new_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_subscribed
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_title
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_unavailable_explainer
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_unavailable_title
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_untitled
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_word_count_updated
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_your_lists
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.ui.components.RemoveButton
import com.vitorpamplona.amethyst.commons.ui.components.UserAvatar
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.fabBottomBarPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.Size40dp
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** Room under the last row for the "New list" button, so it never covers the hint or a Remove button. */
private val FabClearance = 88.dp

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
            owned = owned,
            subscribed = subscribed,
            onOpenOwned = { nav.nav(Route.MuteSetEditor(it.identifier)) },
            modifier = Modifier.padding(padding),
        ) { set ->
            LoadUser(set.curator) { curator ->
                SubscribedMuteSetRow(
                    set = set,
                    curatorName = curator?.let { observeUserName(it, accountViewModel).value } ?: "",
                    curatorPicture = { UserPicture(set.curator, Size40dp, accountViewModel = accountViewModel, nav = nav) },
                    onOpen = { nav.nav(Route.MuteSetView(set.curator, set.address.dTag)) },
                    onRemove = { unsubscribe(accountViewModel, set.address) },
                )
            }
        }
    }
}

private fun unsubscribe(
    accountViewModel: AccountViewModel,
    address: Address,
) {
    if (!accountViewModel.isWriteable()) {
        accountViewModel.toastManager.toast(
            Res.string.read_only_user,
            Res.string.login_with_a_private_key_to_be_able_to_sign_events,
        )
        return
    }
    accountViewModel.launchSigner {
        val result = accountViewModel.account.unsubscribeFromMuteSet(address)
        // Rethrown so launchSigner reports it the way it reports every other signer failure.
        if (result is MuteSetSubscriptionResult.Failed) {
            val cause = result.cause
            throw if (cause is SignerExceptions) cause else IllegalStateException(cause.message, cause)
        }
    }
}

/**
 * The hub's list, from plain data. [subscribedRow] draws one subscribed set, so the screen can
 * load the curator's profile and a preview can pass a name instead.
 */
@Composable
fun MuteSetsList(
    owned: List<OwnedMuteSet>,
    subscribed: List<SubscribedMuteSet>,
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
private fun SectionHeader(text: String) {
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
        title = set.displayTitle(),
        supporting = pluralStringRes(Res.plurals.hidden_words_lists_word_count_updated, set.words.size, set.words.size, timeAgo(set.createdAt, prefix = "")),
        onClick = onClick,
    )
}

/** One subscribed set in any of its states; only an unavailable one has no tap target. */
@Composable
fun SubscribedMuteSetRow(
    set: SubscribedMuteSet,
    curatorName: String,
    curatorPicture: @Composable () -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    when (set.state) {
        SubscribedMuteSet.State.Unavailable -> {
            MuteSetRow(
                title = stringRes(Res.string.hidden_words_lists_unavailable_title),
                supporting = stringRes(Res.string.hidden_words_lists_unavailable_explainer),
                onClick = null,
                trailing = { RemoveButton(onClick = onRemove) },
            )
        }

        SubscribedMuteSet.State.OverLimit -> {
            MuteSetRow(
                title = set.displayTitle(),
                supporting = stringRes(Res.string.hidden_words_lists_by_curator_over_limit, curatorName),
                supportingColor = MaterialTheme.colorScheme.error,
                onClick = onOpen,
                leading = curatorPicture,
            )
        }

        SubscribedMuteSet.State.Loaded, SubscribedMuteSet.State.Remembered -> {
            MuteSetRow(
                title = set.displayTitle(),
                supporting =
                    pluralStringRes(
                        Res.plurals.hidden_words_lists_by_curator_word_count_updated,
                        set.words.size,
                        curatorName,
                        set.words.size,
                        timeAgo(set.createdAt, prefix = ""),
                    ),
                onClick = onOpen,
                leading = curatorPicture,
            )
        }
    }
}

@Composable
private fun MuteSetRow(
    title: String,
    supporting: String,
    onClick: (() -> Unit)?,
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
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(supporting, color = supportingColor, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = leading,
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

@Composable
private fun OwnedMuteSet.displayTitle() = title?.takeIf { it.isNotBlank() } ?: stringRes(Res.string.hidden_words_lists_untitled)

@Composable
private fun SubscribedMuteSet.displayTitle() = title?.takeIf { it.isNotBlank() } ?: stringRes(Res.string.hidden_words_lists_untitled)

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
    listOf(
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
    title = if (state == SubscribedMuteSet.State.Unavailable) null else title,
    description = null,
    words = if (state == SubscribedMuteSet.State.Unavailable) emptyList() else List(words) { "word$it" },
    rawWordCount = words,
    createdAt = if (state == SubscribedMuteSet.State.Unavailable) null else TimeUtils.now() - 3 * TimeUtils.ONE_HOUR,
    state = state,
)

private fun previewSubscribedInEveryState() =
    listOf(
        previewSubscribed("phishing", "Phishing domains", 142, SubscribedMuteSet.State.Loaded),
        previewSubscribed("bait", "Engagement bait", 31, SubscribedMuteSet.State.Remembered),
        previewSubscribed("huge", "Every word ever", 900, SubscribedMuteSet.State.OverLimit),
        previewSubscribed("missing", null, 0, SubscribedMuteSet.State.Unavailable),
    )

@Composable
private fun MuteSetsPreview(
    owned: List<OwnedMuteSet>,
    subscribed: List<SubscribedMuteSet>,
) {
    ThemeComparisonColumn {
        Scaffold(floatingActionButton = { NewMuteSetFab(onClick = {}) }) { padding ->
            MuteSetsList(owned, subscribed, onOpenOwned = {}, modifier = Modifier.padding(padding)) { set ->
                SubscribedMuteSetRow(
                    set = set,
                    curatorName = "nostr.watch",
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
    MuteSetsPreview(owned = emptyList(), subscribed = emptyList())
}

@Preview
@Composable
fun MuteSetsOwnedOnlyPreview() {
    MuteSetsPreview(owned = previewOwned(), subscribed = emptyList())
}

@Preview
@Composable
fun MuteSetsSubscribedStatesPreview() {
    MuteSetsPreview(owned = previewOwned().take(1), subscribed = previewSubscribedInEveryState())
}
