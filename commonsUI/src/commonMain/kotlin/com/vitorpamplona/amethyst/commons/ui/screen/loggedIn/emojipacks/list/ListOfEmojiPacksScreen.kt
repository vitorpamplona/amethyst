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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiPackState
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.OwnedEmojiPack
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserName
import com.vitorpamplona.amethyst.commons.relays.ui.RelayDragState
import com.vitorpamplona.amethyst.commons.relays.ui.draggableRelayItem
import com.vitorpamplona.amethyst.commons.relays.ui.relayDragHandle
import com.vitorpamplona.amethyst.commons.relays.ui.rememberRelayDragState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.edit_emoji_pack
import com.vitorpamplona.amethyst.commons.resources.emoji_import_done
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_actions_dialog_title
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_add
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
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.reactions_settings_reorder
import com.vitorpamplona.amethyst.commons.resources.remove_from_emoji_list
import com.vitorpamplona.amethyst.commons.ui.components.ClickableBox
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.keyboardScrollable
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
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

private val ContentMaxWidth = 960.dp
private val CardShape = RoundedCornerShape(24.dp)
private val SheetShape = RoundedCornerShape(18.dp)
private val EmojiShape = RoundedCornerShape(8.dp)
private val SheetHeight = 116.dp
private val SmallEmoji = 40.dp
private val BigEmoji = 64.dp
private val MidEmoji = 52.dp
private val EmojiGap = 8.dp

@Composable
fun ListOfEmojiPacksScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val listState = rememberLazyGridState()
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
    ) { paddingValues ->
        Box(
            Modifier
                .padding(top = paddingValues.calculateTopPadding(), bottom = paddingValues.calculateBottomPadding())
                .fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            ListOfEmojiPacksFeedView(
                listSource = accountViewModel.account.ownedEmojiPacks.listFeedFlow,
                selectedPackIdsFlow = accountViewModel.account.emoji.selectedPackIds,
                createPack = { nav.nav(Route.EmojiPackMetadataEdit()) },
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
                editItem = { pack -> nav.nav(Route.EmojiPackMetadataEdit(pack.identifier)) },
                deleteItem = { pack ->
                    accountViewModel.launchSigner { accountViewModel.account.deleteOwnedEmojiPack(pack.identifier) }
                },
                accountViewModel = accountViewModel,
                nav = nav,
                listState = listState,
            )
        }
    }
}

/**
 * The packs as cards that show what is in them, under a banner of every emoji the user can react
 * with. "In use" is the kind 10030 emoji list in its order: the reaction picker's order, and the
 * one that settles a shortcode two packs share. "Reorder" swaps its cards for compact rows that
 * drag, and letting go publishes the new order. "Not in use" holds the user's own packs the list
 * doesn't name, plus anyone's pack removed on this visit, so a mis-tap is one tap to undo.
 */
@Composable
fun ListOfEmojiPacksFeedView(
    listSource: StateFlow<List<OwnedEmojiPack>>,
    selectedPackIdsFlow: StateFlow<Set<String>>,
    createPack: () -> Unit,
    findMorePacks: () -> Unit,
    openPack: (AddressableNote) -> Unit,
    editItem: (OwnedEmojiPack) -> Unit,
    deleteItem: (OwnedEmojiPack) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
    listState: LazyGridState = rememberLazyGridState(),
) {
    val ownedPacks by listSource.collectAsStateWithLifecycle()
    val selectedPackIds by selectedPackIdsFlow.collectAsStateWithLifecycle()
    val myPacks by accountViewModel.account.emoji.myPacks
        .collectAsStateWithLifecycle()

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
    var reordering by remember { mutableStateOf(false) }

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

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 300.dp),
        state = listState,
        modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxHeight().keyboardScrollable(listState),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = !dragState.isDragging,
    ) {
        item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
            EmojiKeyboardBanner(myPacks, createPack, findMorePacks)
        }

        item(key = "h-in-use", span = { GridItemSpan(maxLineSpan) }) {
            EmojiPackSectionHeader(Res.string.emoji_packs_in_use, null) {
                if (order.size > 1) {
                    TextButton(onClick = { reordering = !reordering }) {
                        if (!reordering) {
                            Icon(MaterialSymbols.DragIndicator, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(stringRes(if (reordering) Res.string.emoji_import_done else Res.string.reactions_settings_reorder))
                    }
                }
            }
        }
        if (order.isEmpty()) {
            item(key = "e-in-use", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringRes(Res.string.my_emoji_list_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        }
        if (reordering) {
            itemsIndexed(order, key = { _, id -> "r-$id" }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, id ->
                ReorderRow(id, ownedById[id], index, dragState, accountViewModel)
            }
        } else {
            items(order, key = { "u-$it" }) { id ->
                EmojiPackCard(
                    packId = id,
                    owned = ownedById[id],
                    inUse = true,
                    modifier = Modifier.animateItem(),
                    onOpen = openPack,
                    onToggle = toggle,
                    onEdit = editItem,
                    onDelete = deleteItem,
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            }
        }

        if (notInUse.isNotEmpty() && !reordering) {
            item(key = "h-not-in-use", span = { GridItemSpan(maxLineSpan) }) {
                EmojiPackSectionHeader(Res.string.emoji_packs_not_in_use, Res.string.emoji_packs_not_in_use_explainer)
            }
            items(notInUse, key = { "n-$it" }) { id ->
                EmojiPackCard(
                    packId = id,
                    owned = ownedById[id],
                    inUse = false,
                    modifier = Modifier.animateItem(),
                    onOpen = openPack,
                    onToggle = toggle,
                    onEdit = editItem,
                    onDelete = deleteItem,
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            }
        }
    }
}

/**
 * What the user can react with: a mosaic that mixes every in-use pack's emojis, how many there
 * are, and the two ways to get more.
 */
@Composable
private fun EmojiKeyboardBanner(
    packs: List<EmojiPackState.EmojiPackGroup>,
    createPack: () -> Unit,
    findMorePacks: () -> Unit,
) {
    // Round-robin over the packs, so the banner shows the mix instead of the first pack's rows.
    val mixed =
        remember(packs) {
            val distinct = EmojiPackState.firstByCode(packs).map { it.link }.toSet()
            val iterators = packs.map { it.emojis.iterator() }
            buildList {
                var added = true
                while (added && size < 80) {
                    added = false
                    iterators.forEach { iterator ->
                        if (iterator.hasNext()) {
                            val link = iterator.next().link
                            if (link in distinct && link !in this) add(link)
                            added = true
                        }
                    }
                }
            }
        }
    val total = remember(packs) { EmojiPackState.firstByCode(packs).size }

    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.tertiaryContainer))),
    ) {
        Column(Modifier.padding(20.dp)) {
            if (mixed.isNotEmpty()) {
                EmojiMosaic(mixed, rows = 2, size = SmallEmoji, showMore = false)
                Spacer(Modifier.height(16.dp))
            }
            Text(
                text = pluralStringRes(Res.plurals.emoji_pack_emoji_count, total, total),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onPrimaryContainer,
            )
            Text(
                text = stringRes(Res.string.emoji_packs_in_use_explainer),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = createPack) {
                    Icon(MaterialSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringRes(Res.string.new_emoji_pack))
                }
                OutlinedButton(onClick = findMorePacks) {
                    Icon(MaterialSymbols.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringRes(Res.string.emoji_packs_find_more))
                }
            }
        }
    }
}

@Composable
private fun EmojiPackSectionHeader(
    title: StringResource,
    explainer: StringResource?,
    action: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringRes(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (explainer != null) {
                Text(
                    stringRes(explainer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        action()
    }
}

/** A pack's note, event, title and emoji urls, the own pack's from its decrypted copy. */
@Composable
private fun LoadPack(
    packId: String,
    owned: OwnedEmojiPack?,
    accountViewModel: AccountViewModel,
    content: @Composable (packNote: AddressableNote, title: String, emojiUrls: List<String>) -> Unit,
) {
    val address = remember(packId) { Address.parse(packId) } ?: return
    LoadAddressableNote(address) { packNote ->
        if (packNote == null) return@LoadAddressableNote
        val packEvent by observeNoteEvent<EmojiPackEvent>(packNote, accountViewModel)
        val title = owned?.title ?: packEvent?.titleOrName()?.takeIf { it.isNotBlank() } ?: packNote.dTag()
        val emojiUrls =
            remember(owned, packEvent) {
                owned?.let { (it.publicEmojis + it.privateEmojis).map { e -> e.url } }
                    ?: packEvent?.taggedEmojis()?.map { it.url }.orEmpty()
            }
        content(packNote, title, emojiUrls)
    }
}

@Composable
private fun EmojiPackCard(
    packId: String,
    owned: OwnedEmojiPack?,
    inUse: Boolean,
    modifier: Modifier,
    onOpen: (AddressableNote) -> Unit,
    onToggle: (AddressableNote, Boolean) -> Unit,
    onEdit: (OwnedEmojiPack) -> Unit,
    onDelete: (OwnedEmojiPack) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    LoadPack(packId, owned, accountViewModel) { packNote, title, emojiUrls ->
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = CardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            onClick = { onOpen(packNote) },
        ) {
            Column(Modifier.padding(8.dp)) {
                // The pack's sheet: a few emojis large, or two rows of a big pack, at one height.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(SheetHeight)
                        .clip(SheetShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .alpha(if (inUse) 1f else 0.45f)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    EmojiSheet(emojiUrls)
                }

                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    packNote.author?.let {
                        UserPicture(it, 32.dp, accountViewModel = accountViewModel, nav = nav)
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        PackSubtitle(packNote, owned != null, emojiUrls.size, accountViewModel)
                    }
                    EmojiPackOptionsButton(
                        onRemove = if (inUse) ({ onToggle(packNote, false) }) else null,
                        onEdit = owned?.let { { onEdit(it) } },
                        onDelete = owned?.let { { onDelete(it) } },
                    )
                }

                // Only a pack that is not in use asks for a tap; the section says the rest are.
                if (!inUse) {
                    Button(
                        onClick = { onToggle(packNote, true) },
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp, top = 4.dp),
                    ) {
                        Icon(MaterialSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringRes(Res.string.emoji_pack_add))
                    }
                }
            }
        }
    }
}

/** One row of big emojis when the pack is small, else two rows of small ones and "+N". */
@Composable
private fun EmojiSheet(urls: List<String>) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        fun slots(size: Dp) = ((maxWidth + EmojiGap) / (size + EmojiGap)).toInt()
        if (urls.size <= slots(BigEmoji)) {
            EmojiMosaic(urls, rows = 1, size = BigEmoji, showMore = false, center = true)
        } else if (urls.size <= slots(MidEmoji)) {
            EmojiMosaic(urls, rows = 1, size = MidEmoji, showMore = false, center = true)
        } else {
            EmojiMosaic(urls, rows = 2, size = SmallEmoji, showMore = true, center = true)
        }
    }
}

/** [rows] rows of [size] emojis, as many per row as the width holds; "+N" in the last slot. */
@Composable
private fun EmojiMosaic(
    urls: List<String>,
    rows: Int,
    size: Dp,
    showMore: Boolean,
    center: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val perRow = ((maxWidth + EmojiGap) / (size + EmojiGap)).toInt().coerceAtLeast(1)
        val slots = perRow * rows
        val shown = if (showMore && urls.size > slots) slots - 1 else minOf(urls.size, slots)
        val cells: List<String?> = urls.take(shown) + if (showMore && urls.size > shown) listOf(null) else emptyList()
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(EmojiGap),
            horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            cells.chunked(perRow).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(EmojiGap)) {
                    row.forEach { url ->
                        if (url != null) {
                            AsyncImage(
                                model = url,
                                contentDescription = null,
                                modifier = Modifier.size(size).clip(EmojiShape),
                                contentScale = ContentScale.Fit,
                            )
                        } else {
                            Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "+${urls.size - shown}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A compact, draggable row of the reorder mode: handle, the pack's first emoji, its name. */
@Composable
private fun ReorderRow(
    packId: String,
    owned: OwnedEmojiPack?,
    index: Int,
    dragState: RelayDragState,
    accountViewModel: AccountViewModel,
) {
    LoadPack(packId, owned, accountViewModel) { packNote, title, emojiUrls ->
        Surface(
            modifier = Modifier.draggableRelayItem(index, dragState).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                Modifier.fillMaxWidth().relayDragHandle(index, dragState).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    symbol = MaterialSymbols.DragIndicator,
                    contentDescription = stringRes(Res.string.reactions_settings_reorder),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(20.dp),
                )
                emojiUrls.firstOrNull()?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp).clip(EmojiShape),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    PackSubtitle(packNote, owned != null, emojiUrls.size, accountViewModel)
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
    onRemove: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    if (onRemove == null && onEdit == null && onDelete == null) return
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
            if (onRemove != null || onEdit != null) {
                M3ActionSection {
                    onRemove?.let {
                        M3ActionRow(icon = MaterialSymbols.RemoveCircleOutline, text = stringRes(Res.string.remove_from_emoji_list)) {
                            it()
                            isMenuOpen.value = false
                        }
                    }
                    onEdit?.let {
                        M3ActionRow(icon = MaterialSymbols.Edit, text = stringRes(Res.string.edit_emoji_pack)) {
                            it()
                            isMenuOpen.value = false
                        }
                    }
                }
            }
            onDelete?.let {
                M3ActionSection {
                    M3ActionRow(icon = MaterialSymbols.Delete, text = stringRes(Res.string.quick_action_delete), isDestructive = true) {
                        it()
                        isMenuOpen.value = false
                    }
                }
            }
        }
    }
}
