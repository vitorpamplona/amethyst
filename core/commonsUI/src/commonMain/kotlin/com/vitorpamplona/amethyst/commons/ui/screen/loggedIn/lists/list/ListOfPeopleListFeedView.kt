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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.lists.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.lists.list.FollowPackViewModel
import com.vitorpamplona.amethyst.commons.lists.list.PeopleListViewModel
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.nip51Lists.ui.PeopleListItem
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.discover_follows
import com.vitorpamplona.amethyst.commons.resources.discover_follows_explainer
import com.vitorpamplona.amethyst.commons.resources.follow_set_create_btn_label
import com.vitorpamplona.amethyst.commons.resources.follow_sets
import com.vitorpamplona.amethyst.commons.resources.follow_sets_explainer
import com.vitorpamplona.amethyst.commons.resources.lists_follow_packs_empty
import com.vitorpamplona.amethyst.commons.resources.lists_follow_sets_empty
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_entry_description
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_title
import com.vitorpamplona.amethyst.commons.ui.components.keyboardScrollable
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.lists.quietFollows.cardSlice
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import org.jetbrains.compose.resources.StringResource

/** As wide as the Quiet follows screen, so the two read as one place. */
private val MaxListsWidth = 640.dp

@Composable
fun AllPeopleListFeedView(
    peopleListModel: PeopleListViewModel,
    followPackModel: FollowPackViewModel,
    accountViewModel: AccountViewModel,
    listState: LazyListState = rememberLazyListState(),
    nav: INav,
) {
    val peopleListFeedState by peopleListModel.listFlow().collectAsStateWithLifecycle()
    val followPackFeedState by followPackModel.listFlow().collectAsStateWithLifecycle()

    PeopleListsContent(
        lists = peopleListFeedState,
        packs = followPackFeedState,
        accountViewModel = accountViewModel,
        listState = listState,
        onQuietFollows = { nav.nav(Route.QuietFollows) },
        listActions =
            ListSectionActions(
                onNew = { nav.nav(Route.PeopleListMetadataEdit()) },
                onOpen = { nav.nav(Route.MyPeopleListView(it.identifierTag)) },
                onEdit = { nav.nav(Route.PeopleListMetadataEdit(it.identifierTag)) },
                onClone = { list, name, description -> peopleListModel.cloneItem(list, name, description) },
                onDelete = { peopleListModel.deleteItem(it) },
            ),
        packActions =
            ListSectionActions(
                onNew = { nav.nav(Route.FollowPackMetadataEdit()) },
                onOpen = { nav.nav(Route.MyFollowPackView(it.identifierTag)) },
                onEdit = { nav.nav(Route.FollowPackMetadataEdit(it.identifierTag)) },
                onClone = { list, name, description -> followPackModel.cloneItem(list, name, description) },
                onDelete = { followPackModel.deleteItem(it) },
            ),
    )
}

/** What a section's New button, rows and row menus do. */
@Immutable
class ListSectionActions(
    val onNew: () -> Unit = {},
    val onOpen: (PeopleList) -> Unit = {},
    val onEdit: (PeopleList) -> Unit = {},
    val onClone: (PeopleList, name: String?, description: String?) -> Unit = { _, _, _ -> },
    val onDelete: (PeopleList) -> Unit = {},
)

/** The Lists screen drawn from its lists alone: the Quiet follows card, then each section. */
@Composable
fun PeopleListsContent(
    lists: List<PeopleList>,
    packs: List<PeopleList>,
    accountViewModel: AccountViewModel,
    listState: LazyListState = rememberLazyListState(),
    onQuietFollows: () -> Unit = {},
    listActions: ListSectionActions = ListSectionActions(),
    packActions: ListSectionActions = ListSectionActions(),
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = MaxListsWidth).fillMaxSize().keyboardScrollable(listState),
            state = listState,
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            item(key = "quiet-follows") {
                QuietFollowsEntry(onClick = onQuietFollows)
            }
            listSection("lists", Res.string.follow_sets, Res.string.follow_sets_explainer, Res.string.lists_follow_sets_empty, lists, listActions, accountViewModel)
            listSection("packs", Res.string.discover_follows, Res.string.discover_follows_explainer, Res.string.lists_follow_packs_empty, packs, packActions, accountViewModel)
        }
    }
}

/**
 * A titled section: its heading with a New button, then its lists in one rounded card, drawn
 * across lazy items so a long section still scrolls smoothly.
 */
private fun LazyListScope.listSection(
    key: String,
    title: StringResource,
    explainer: StringResource,
    empty: StringResource,
    lists: List<PeopleList>,
    actions: ListSectionActions,
    accountViewModel: AccountViewModel,
) {
    item(key = "$key-header") {
        SectionHeader(title, explainer, actions.onNew, Modifier.animateItem())
    }

    if (lists.isEmpty()) {
        item(key = "$key-empty") {
            EmptySection(empty, Modifier.animateItem())
        }
    } else {
        itemsIndexed(lists, key = { _, item -> "$key:${item.identifierTag}" }) { index, list ->
            val last = index == lists.lastIndex
            Column(
                Modifier
                    .animateItem()
                    .padding(horizontal = 10.dp)
                    .clip(cardSlice(first = index == 0, last = last))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                PeopleListItem(
                    peopleList = list,
                    accountViewModel = accountViewModel,
                    onClick = { actions.onOpen(list) },
                    onEditMetadata = { actions.onEdit(list) },
                    onClone = { name, description -> actions.onClone(list, name, description) },
                    onDelete = { actions.onDelete(list) },
                )
                if (!last) {
                    HorizontalDivider(Modifier.padding(start = 80.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: StringResource,
    explainer: StringResource,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 24.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringRes(title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringRes(explainer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        FilledTonalButton(onClick = onNew, contentPadding = PaddingValues(start = 12.dp, end = 16.dp)) {
            Icon(MaterialSymbols.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringRes(Res.string.follow_set_create_btn_label))
        }
    }
}

/** A section with no lists yet: the same card, holding a short note. */
@Composable
private fun EmptySection(
    text: StringResource,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MaterialSymbols.Groups, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            stringRes(text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The way into Quiet follows: a card above the lists, since it feeds them. */
@Composable
private fun QuietFollowsEntry(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MaterialSymbols.HourglassBottom, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringRes(Res.string.quiet_follows_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringRes(Res.string.quiet_follows_entry_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(MaterialSymbols.ChevronRight, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
