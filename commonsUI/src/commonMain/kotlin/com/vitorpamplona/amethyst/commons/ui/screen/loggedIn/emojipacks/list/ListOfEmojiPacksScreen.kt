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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.OwnedEmojiPack
import com.vitorpamplona.amethyst.commons.nip30CustomEmojis.ui.EmojiPackCard
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteAndMap
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_to_emoji_list
import com.vitorpamplona.amethyst.commons.resources.edit_emoji_pack
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_actions_dialog_title
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_in_use
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_in_use_explainer
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_not_in_use
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_not_in_use_explainer
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_title
import com.vitorpamplona.amethyst.commons.resources.my_emoji_list_empty
import com.vitorpamplona.amethyst.commons.resources.new_emoji_pack
import com.vitorpamplona.amethyst.commons.resources.no_emoji_packs
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.remove_from_emoji_list
import com.vitorpamplona.amethyst.commons.ui.components.ClickableBox
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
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
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.emojipacks.membershipManagement.SelectedEmojiPackCard
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

@Composable
fun ListOfEmojiPacksScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    ListOfEmojiPacksFeed(
        listSource = accountViewModel.account.ownedEmojiPacks.listFeedFlow,
        selectedPackIdsFlow = accountViewModel.account.emoji.selectedPackIds,
        openOtherPack = { note -> nav.nav(Route.Note(note.idHex)) },
        addEmojiPack = { nav.nav(Route.EmojiPackMetadataEdit()) },
        openEmojiPack = { pack -> nav.nav(Route.EmojiPackView(pack.identifier)) },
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
    openOtherPack: (AddressableNote) -> Unit,
    addEmojiPack: () -> Unit,
    openEmojiPack: (OwnedEmojiPack) -> Unit,
    editEmojiPack: (OwnedEmojiPack) -> Unit,
    deleteEmojiPack: (OwnedEmojiPack) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopBarWithBackButton(caption = stringRes(Res.string.emoji_packs_title), nav)
        },
        bottomBar = {
            AppBottomBar(Route.EmojiPacks, nav, accountViewModel) { route ->
                if (route == Route.EmojiPacks) {
                    coroutineScope.launch { gridState.animateScrollToItem(0) }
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
                openItem = openEmojiPack,
                openOtherPack = openOtherPack,
                editItem = editEmojiPack,
                deleteItem = deleteEmojiPack,
                accountViewModel = accountViewModel,
                gridState = gridState,
            )
        }
    }
}

@Composable
fun ListOfEmojiPacksFeedView(
    listSource: StateFlow<List<OwnedEmojiPack>>,
    selectedPackIdsFlow: StateFlow<Set<String>>,
    openItem: (OwnedEmojiPack) -> Unit,
    openOtherPack: (AddressableNote) -> Unit,
    editItem: (OwnedEmojiPack) -> Unit,
    deleteItem: (OwnedEmojiPack) -> Unit,
    accountViewModel: AccountViewModel,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val ownedPacks by listSource.collectAsStateWithLifecycle()
    val selectedPackIds by selectedPackIdsFlow.collectAsStateWithLifecycle()

    // Every pack shows once: in "In use" when the kind 10030 list names it (anyone's pack), else,
    // for the packs this user made, in "Not in use". Moving between the two is one tap.
    val myPubKey = accountViewModel.account.signer.pubKey
    val ownedByAddress =
        remember(ownedPacks, myPubKey) {
            ownedPacks.associateBy { Address(EmojiPackEvent.KIND, myPubKey, it.identifier).toValue() }
        }
    val inUse = remember(selectedPackIds) { selectedPackIds.mapNotNull { Address.parse(it) } }
    val notInUse =
        remember(ownedByAddress, selectedPackIds) {
            ownedByAddress.filterKeys { it !in selectedPackIds }.values.toList()
        }

    if (inUse.isEmpty() && ownedPacks.isEmpty()) {
        Text(
            text = stringRes(Res.string.no_emoji_packs),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            textAlign = TextAlign.Center,
        )
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize().keyboardScrollable(gridState),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "h-in-use", span = { GridItemSpan(maxLineSpan) }) {
            EmojiPackSectionHeader(Res.string.emoji_packs_in_use, Res.string.emoji_packs_in_use_explainer)
        }
        if (inUse.isEmpty()) {
            item(key = "e-in-use", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringRes(Res.string.my_emoji_list_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
        items(inUse, key = { "u-" + it.toValue() }) { address ->
            val owned = ownedByAddress[address.toValue()]
            if (owned != null) {
                OwnedEmojiPackCard(
                    pack = owned,
                    isInUse = true,
                    modifier = Modifier.animateItem(),
                    onClick = { openItem(owned) },
                    onEdit = { editItem(owned) },
                    onDelete = { deleteItem(owned) },
                    accountViewModel = accountViewModel,
                )
            } else {
                LoadAddressableNote(address) { packNote ->
                    packNote?.let {
                        SelectedEmojiPackCard(
                            packNote = it,
                            modifier = Modifier.animateItem(),
                            accountViewModel = accountViewModel,
                            onOpen = { openOtherPack(it) },
                            onRemove = { accountViewModel.removeEmojiPack(it) },
                        )
                    }
                }
            }
        }

        if (notInUse.isNotEmpty()) {
            item(key = "h-not-in-use", span = { GridItemSpan(maxLineSpan) }) {
                EmojiPackSectionHeader(Res.string.emoji_packs_not_in_use, Res.string.emoji_packs_not_in_use_explainer)
            }
            items(notInUse, key = { "n-" + it.identifier }) { pack ->
                OwnedEmojiPackCard(
                    pack = pack,
                    isInUse = false,
                    modifier = Modifier.animateItem(),
                    onClick = { openItem(pack) },
                    onEdit = { editItem(pack) },
                    onDelete = { deleteItem(pack) },
                    accountViewModel = accountViewModel,
                )
            }
        }
    }
}

@Composable
private fun EmojiPackSectionHeader(
    title: StringResource,
    explainer: StringResource,
) {
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 2.dp)) {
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
private fun OwnedEmojiPackCard(
    pack: OwnedEmojiPack,
    isInUse: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    accountViewModel: AccountViewModel,
) {
    val emojiUrls =
        remember(pack) {
            (pack.publicEmojis + pack.privateEmojis).map { it.url }
        }

    // The edit/delete menu sits in the card's footer, beside the title: over the emoji sheet it
    // would cover the emojis, which fill the card's corners in a small pack.
    EmojiPackCard(
        title = pack.title,
        emojiUrls = emojiUrls,
        coverImage = null,
        onClick = onClick,
        modifier = modifier,
        action = {
            if (!isInUse) {
                AddToEmojiListButton(pack, accountViewModel)
            }
            EmojiPackOptionsButton(
                pack = pack,
                onEdit = onEdit,
                onDelete = onDelete,
                accountViewModel = accountViewModel,
            )
        },
    )
}

@Composable
private fun EmojiPackOptionsButton(
    pack: OwnedEmojiPack,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    accountViewModel: AccountViewModel,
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
                EmojiListToggleRow(
                    pack = pack,
                    accountViewModel = accountViewModel,
                    onDismiss = { isMenuOpen.value = false },
                )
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
private fun EmojiListToggleRow(
    pack: OwnedEmojiPack,
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
) {
    val packAddress =
        remember(pack, accountViewModel) {
            Address(EmojiPackEvent.KIND, accountViewModel.account.signer.pubKey, pack.identifier)
        }
    LoadAddressableNote(packAddress) {
        it?.let { packNote ->
            LoadAddressableNote(
                accountViewModel.account.emoji.getEmojiListAddress(),
            ) { selectionNote ->
                selectionNote?.let { usersEmojiList ->
                    val hasAddedThis by observeNoteAndMap(usersEmojiList, accountViewModel) {
                        (usersEmojiList.event as? EmojiListEvent)?.hasEmojiPack(packNote.idHex)
                    }
                    val isAdded = hasAddedThis == true
                    M3ActionRow(
                        icon = MaterialSymbols.EmojiEmotions,
                        text =
                            if (isAdded) {
                                stringRes(Res.string.remove_from_emoji_list)
                            } else {
                                stringRes(Res.string.add_to_emoji_list)
                            },
                    ) {
                        if (isAdded) {
                            accountViewModel.removeEmojiPack(packNote)
                        } else {
                            accountViewModel.addEmojiPack(packNote)
                        }
                        onDismiss()
                    }
                }
            }
        }
    }
}

/** One tap to put a pack the user made into their emoji list, where its emojis become usable. */
@Composable
private fun AddToEmojiListButton(
    pack: OwnedEmojiPack,
    accountViewModel: AccountViewModel,
) {
    val packAddress =
        remember(pack, accountViewModel) {
            Address(EmojiPackEvent.KIND, accountViewModel.account.signer.pubKey, pack.identifier)
        }
    LoadAddressableNote(packAddress) { packNote ->
        IconButton(
            onClick = { packNote?.let { accountViewModel.addEmojiPack(it) } },
            enabled = packNote != null,
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                symbol = MaterialSymbols.AddCircle,
                contentDescription = stringRes(Res.string.add_to_emoji_list),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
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
