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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.emojipacks.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.OwnedEmojiPack
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserName
import com.vitorpamplona.amethyst.commons.relays.ui.RelayDragState
import com.vitorpamplona.amethyst.commons.relays.ui.draggableRelayItem
import com.vitorpamplona.amethyst.commons.relays.ui.relayDragHandle
import com.vitorpamplona.amethyst.commons.relays.ui.rememberRelayDragState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.edit_emoji_pack
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_actions_dialog_title
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_emoji_count
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_yours
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_find_more
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_in_use
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_in_use_explainer
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_not_in_use
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_not_in_use_explainer
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_title
import com.vitorpamplona.amethyst.commons.resources.my_emoji_list_by_author
import com.vitorpamplona.amethyst.commons.resources.my_emoji_list_empty
import com.vitorpamplona.amethyst.commons.resources.new_emoji_pack
import com.vitorpamplona.amethyst.commons.resources.no_emoji_packs
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.reactions_settings_reorder
import com.vitorpamplona.amethyst.commons.ui.components.ClickableBox
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.keyboardScrollable
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.fabBottomBarPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.VerticalDotsIcon
import com.vitorpamplona.amethyst.commons.ui.platform.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.taggedEmojis
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

private val EmojiPreviewShape = RoundedCornerShape(6.dp)
private val EmojiPreviewSize = 40.dp
private val EmojiPreviewSpacing = 6.dp

@Composable
fun ListOfEmojiPacksScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    ListOfEmojiPacksFeed(
        listSource = accountViewModel.account.ownedEmojiPacks.listFeedFlow,
        selectedPackIdsFlow = accountViewModel.account.emoji.selectedPackIds,
        addEmojiPack = { nav.nav(Route.EmojiPackMetadataEdit()) },
        findMorePacks = { nav.nav(Route.BrowseEmojiSets) },
        openPack = { note ->
            val route =
                if (accountViewModel.isLoggedUser(note.author)) {
                    Route.EmojiPackView(note.dTag())
                } else {
                    Route.Note(note.idHex)
                }
            nav.nav(route)
        },
        editEmojiPack = { pack -> nav.nav(Route.EmojiPackMetadataEdit(pack.identifier)) },
        deleteEmojiPack = { pack ->
            accountViewModel.launchSigner {
                accountViewModel.account.deleteOwnedEmojiPack(pack.identifier)
            }
        },
        accountViewModel = accountViewModel,
        nav = nav,
    )
}

@Composable
fun ListOfEmojiPacksFeed(
    listSource: StateFlow<List<OwnedEmojiPack>>,
    selectedPackIdsFlow: StateFlow<Set<String>>,
    addEmojiPack: () -> Unit,
    findMorePacks: () -> Unit,
    openPack: (AddressableNote) -> Unit,
    editEmojiPack: (OwnedEmojiPack) -> Unit,
    deleteEmojiPack: (OwnedEmojiPack) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopBarWithBackButton(caption = stringRes(Res.string.emoji_packs_title), nav)
        },
        bottomBar = {
            AppBottomBar(Route.EmojiPacks, nav, accountViewModel) { route ->
                if (route == Route.EmojiPacks) {
                    coroutineScope.launch { listState.animateScrollToItem(0) }
                } else {
                    nav.navBottomBar(route)
                }
            }
        },
        floatingActionButton = {
            EmojiPackFab(
                onAddPack = addEmojiPack,
                modifier = Modifier.fabBottomBarPadding(nav),
            )
        },
    ) { paddingValues ->
        Column(
            Modifier
                .padding(
                    top = paddingValues.calculateTopPadding(),
                    bottom = paddingValues.calculateBottomPadding(),
                ).fillMaxHeight(),
        ) {
            ListOfEmojiPacksFeedView(
                listSource = listSource,
                selectedPackIdsFlow = selectedPackIdsFlow,
                findMorePacks = findMorePacks,
                openPack = openPack,
                editItem = editEmojiPack,
                deleteItem = deleteEmojiPack,
                accountViewModel = accountViewModel,
                listState = listState,
            )
        }
    }
}

/**
 * One row per pack, in two sections. "In use" is the kind 10030 emoji list in its order, which
 * is the order of the reaction picker and the one that settles a shortcode two packs share: the
 * handle drags a row, and letting go publishes the new order. "Not in use" holds the user's own
 * packs the list doesn't name, plus anyone's pack switched off on this visit, so a mis-tap is
 * undone with the same switch.
 */
@Composable
fun ListOfEmojiPacksFeedView(
    listSource: StateFlow<List<OwnedEmojiPack>>,
    selectedPackIdsFlow: StateFlow<Set<String>>,
    findMorePacks: () -> Unit,
    openPack: (AddressableNote) -> Unit,
    editItem: (OwnedEmojiPack) -> Unit,
    deleteItem: (OwnedEmojiPack) -> Unit,
    accountViewModel: AccountViewModel,
    listState: LazyListState = rememberLazyListState(),
) {
    val ownedPacks by listSource.collectAsStateWithLifecycle()
    val selectedPackIds by selectedPackIdsFlow.collectAsStateWithLifecycle()

    val myPubKey = accountViewModel.account.signer.pubKey
    val ownedById =
        remember(ownedPacks, myPubKey) {
            ownedPacks.associateBy { Address(EmojiPackEvent.KIND, myPubKey, it.identifier).toValue() }
        }

    // The rows' order while a drag moves them; it follows the published list between drags.
    val order = remember { mutableStateListOf<String>() }
    val dragState =
        rememberRelayDragState(
            onMove = remember { { from: Int, to: Int -> order.add(to, order.removeAt(from)) } },
            itemCount = remember { { order.size } },
        )
    LaunchedEffect(selectedPackIds) {
        if (!dragState.isDragging) {
            order.clear()
            order.addAll(selectedPackIds)
        }
    }
    val latestSelected by rememberUpdatedState(selectedPackIds)
    LaunchedEffect(dragState) {
        snapshotFlow { dragState.isDragging }
            .drop(1)
            .filter { !it }
            .collect {
                val newOrder = order.toList()
                if (newOrder != latestSelected.toList()) accountViewModel.reorderEmojiPacks(newOrder)
            }
    }

    val switchedOff = remember { mutableStateListOf<String>() }
    val notInUse =
        remember(ownedById, selectedPackIds, switchedOff.toList()) {
            (ownedById.keys + switchedOff).filter { it !in selectedPackIds }.distinct()
        }

    val toggle: (AddressableNote, Boolean) -> Unit = { note, use ->
        if (use) {
            accountViewModel.addEmojiPack(note)
        } else {
            accountViewModel.removeEmojiPack(note)
            val id = note.address.toValue()
            if (id !in switchedOff) switchedOff.add(id)
        }
    }

    if (order.isEmpty() && notInUse.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = stringRes(Res.string.no_emoji_packs), textAlign = TextAlign.Center)
            Spacer(Modifier.size(12.dp))
            OutlinedButton(onClick = findMorePacks) { Text(stringRes(Res.string.emoji_packs_find_more)) }
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().keyboardScrollable(listState),
        userScrollEnabled = !dragState.isDragging,
    ) {
        item(key = "h-in-use") {
            EmojiPackSectionHeader(Res.string.emoji_packs_in_use, Res.string.emoji_packs_in_use_explainer)
        }
        if (order.isEmpty()) {
            item(key = "e-in-use") {
                Text(
                    text = stringRes(Res.string.my_emoji_list_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        itemsIndexed(order, key = { _, id -> "u-$id" }) { index, id ->
            EmojiPackRow(
                packId = id,
                owned = ownedById[id],
                inUse = true,
                dragIndex = index,
                dragState = dragState,
                onOpen = openPack,
                onToggle = toggle,
                onEdit = editItem,
                onDelete = deleteItem,
                accountViewModel = accountViewModel,
            )
        }

        if (notInUse.isNotEmpty()) {
            item(key = "h-not-in-use") {
                EmojiPackSectionHeader(Res.string.emoji_packs_not_in_use, Res.string.emoji_packs_not_in_use_explainer)
            }
            items(notInUse, key = { "n-$it" }) { id ->
                EmojiPackRow(
                    packId = id,
                    owned = ownedById[id],
                    inUse = false,
                    dragIndex = null,
                    dragState = null,
                    onOpen = openPack,
                    onToggle = toggle,
                    onEdit = editItem,
                    onDelete = deleteItem,
                    accountViewModel = accountViewModel,
                )
            }
        }

        item(key = "find-more") {
            Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 96.dp), contentAlignment = Alignment.Center) {
                OutlinedButton(onClick = findMorePacks) { Text(stringRes(Res.string.emoji_packs_find_more)) }
            }
        }
    }
}

@Composable
private fun EmojiPackSectionHeader(
    title: StringResource,
    explainer: StringResource,
) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp)) {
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
}

@Composable
private fun EmojiPackRow(
    packId: String,
    owned: OwnedEmojiPack?,
    inUse: Boolean,
    dragIndex: Int?,
    dragState: RelayDragState?,
    onOpen: (AddressableNote) -> Unit,
    onToggle: (AddressableNote, Boolean) -> Unit,
    onEdit: (OwnedEmojiPack) -> Unit,
    onDelete: (OwnedEmojiPack) -> Unit,
    accountViewModel: AccountViewModel,
) {
    val address = remember(packId) { Address.parse(packId) } ?: return
    LoadAddressableNote(address) { packNote ->
        if (packNote == null) return@LoadAddressableNote
        val packEvent by observeNoteEvent<EmojiPackEvent>(packNote, accountViewModel)

        // An own pack reads from the decrypted copy, so its private emojis count and show too.
        val title = owned?.title ?: packEvent?.titleOrName()?.takeIf { it.isNotBlank() } ?: packNote.dTag()
        val emojiUrls =
            remember(owned, packEvent) {
                owned?.let { (it.publicEmojis + it.privateEmojis).map { e -> e.url } }
                    ?: packEvent?.taggedEmojis()?.map { it.url }.orEmpty()
            }

        val rowModifier =
            if (dragState != null && dragIndex != null) {
                Modifier.draggableRelayItem(dragIndex, dragState)
            } else {
                Modifier
            }

        Row(
            modifier =
                rowModifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .clickable { onOpen(packNote) }
                    .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                if (dragState != null && dragIndex != null) {
                    Icon(
                        symbol = MaterialSymbols.DragIndicator,
                        contentDescription = stringRes(Res.string.reactions_settings_reorder),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp).relayDragHandle(dragIndex, dragState),
                    )
                }
            }

            Column(Modifier.weight(1f).alpha(if (inUse) 1f else 0.6f)) {
                EmojiStrip(emojiUrls)
                Spacer(Modifier.size(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                PackSubtitle(packNote, owned != null, emojiUrls.size, accountViewModel)
            }

            Spacer(Modifier.width(8.dp))
            Switch(checked = inUse, onCheckedChange = { onToggle(packNote, it) })
            // Every row keeps the menu's slot, so the switches line up whether or not it has one.
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (owned != null) {
                    EmojiPackOptionsButton(onEdit = { onEdit(owned) }, onDelete = { onDelete(owned) })
                }
            }
        }
    }
}

/**
 * As many of the pack's emojis as the row's width holds, at a size that shows what each one is
 * (the GIF and meme packs are unreadable at icon size); the last slot turns into "+N" when the
 * pack has more. Fit, not crop, so a wide meme stays whole.
 */
@Composable
private fun EmojiStrip(urls: List<String>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val slots = ((maxWidth + EmojiPreviewSpacing) / (EmojiPreviewSize + EmojiPreviewSpacing)).toInt().coerceAtLeast(1)
        val shown = if (urls.size > slots) slots - 1 else urls.size
        Row(horizontalArrangement = Arrangement.spacedBy(EmojiPreviewSpacing)) {
            urls.take(shown).forEach { url ->
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    modifier = Modifier.size(EmojiPreviewSize).clip(EmojiPreviewShape),
                    contentScale = ContentScale.Fit,
                )
            }
            if (urls.size > shown) {
                Box(Modifier.size(EmojiPreviewSize), contentAlignment = Alignment.Center) {
                    Text(
                        text = "+${urls.size - shown}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PackSubtitle(
    packNote: AddressableNote,
    isMine: Boolean,
    emojiCount: Int,
    accountViewModel: AccountViewModel,
) {
    val count = pluralStringRes(Res.plurals.emoji_pack_emoji_count, emojiCount, emojiCount)
    val who =
        if (isMine) {
            stringRes(Res.string.emoji_pack_yours)
        } else {
            val author = packNote.author
            if (author != null) {
                val name by observeUserName(author, accountViewModel)
                stringRes(Res.string.my_emoji_list_by_author, name)
            } else {
                null
            }
        }
    Text(
        text = if (who != null) "$who · $count" else count,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun EmojiPackOptionsButton(
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val isMenuOpen = remember { mutableStateOf(false) }

    ClickableBox(
        onClick = { isMenuOpen.value = true },
    ) {
        VerticalDotsIcon()
    }

    if (isMenuOpen.value) {
        M3ActionDialog(
            title = stringRes(Res.string.emoji_pack_actions_dialog_title),
            onDismiss = { isMenuOpen.value = false },
        ) {
            M3ActionSection {
                M3ActionRow(icon = MaterialSymbols.Edit, text = stringRes(Res.string.edit_emoji_pack)) {
                    onEdit()
                    isMenuOpen.value = false
                }
            }
            M3ActionSection {
                M3ActionRow(icon = MaterialSymbols.Delete, text = stringRes(Res.string.quick_action_delete), isDestructive = true) {
                    onDelete()
                    isMenuOpen.value = false
                }
            }
        }
    }
}

@Composable
fun EmojiPackFab(
    onAddPack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExtendedFloatingActionButton(
        text = {
            Text(text = stringRes(Res.string.new_emoji_pack))
        },
        icon = {
            Icon(
                symbol = MaterialSymbols.EmojiEmotions,
                contentDescription = null,
            )
        },
        onClick = onAddPack,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}
