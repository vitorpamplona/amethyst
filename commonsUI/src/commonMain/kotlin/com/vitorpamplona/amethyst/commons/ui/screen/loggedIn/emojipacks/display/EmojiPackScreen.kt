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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.emojipacks.display

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip30CustomEmojis.ui.EmojiPackUseButton
import com.vitorpamplona.amethyst.commons.nip30CustomEmojis.ui.EmojiPreviewDialog
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.event.EventFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserName
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_emoji_fab
import com.vitorpamplona.amethyst.commons.resources.copied_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.edit_emoji_pack
import com.vitorpamplona.amethyst.commons.resources.emoji_copy_shortcode
import com.vitorpamplona.amethyst.commons.resources.emoji_copy_url
import com.vitorpamplona.amethyst.commons.resources.emoji_import_cta
import com.vitorpamplona.amethyst.commons.resources.emoji_import_title
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_emoji_count
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_empty_body
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_empty_title
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_yours
import com.vitorpamplona.amethyst.commons.resources.emoji_private_badge
import com.vitorpamplona.amethyst.commons.resources.emoji_remove_dialog_title
import com.vitorpamplona.amethyst.commons.resources.kind_emoji_packs
import com.vitorpamplona.amethyst.commons.resources.my_emoji_list_by_author
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.rememberShortNotice
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalDisappearingScaffoldPadding
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalFeedSidePadding
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.FabBottomBarPadded
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.ReactionsRow
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.elements.MoreOptionsButton
import com.vitorpamplona.amethyst.commons.ui.note.types.lists.listTitle
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.richtext.CreateTextWithEmoji
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.ThreadFeedView
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.dal.ThreadFeedViewModel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.datasources.ThreadFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.launch
import kotlin.math.max

/** Wide windows keep the pack readable instead of stretching its header across the screen. */
private val MaxPackWidth = 960.dp

/** The narrowest an emoji card gets: room for a 64dp image and a short name under it. */
private val EmojiCardMinWidth = 112.dp
private val EmojiCardShape = RoundedCornerShape(16.dp)
private val EmojiImageSize = 64.dp
private val EmojiGap = 12.dp
private val PackPadding = 16.dp

private val CoverSize = 88.dp
private val CoverShape = RoundedCornerShape(20.dp)

/**
 * A kind 30030 pack's page, the same one for every pack: its cover, name, author and
 * description, the Use / In use toggle, its replies and Share, then every emoji with its
 * `:shortcode:`. The author's own pack adds Edit, Import and Add emoji, and its private emojis.
 * [authorHex] null means the logged-in account's own pack.
 */
@Composable
fun EmojiPackScreen(
    packIdentifier: String,
    authorHex: HexKey?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val me = accountViewModel.account.signer.pubKey
    val author = authorHex ?: me
    val address = remember(author, packIdentifier) { Address(EmojiPackEvent.KIND, author, packIdentifier) }

    LoadAddressableNote(address) { note ->
        if (author == me) {
            val viewModel: EmojiPackViewModel =
                rememberViewModel(
                    factory = EmojiPackViewModel.Initializer(accountViewModel.account, packIdentifier),
                )
            OwnEmojiPackView(viewModel, note, accountViewModel, nav)
        } else if (note != null) {
            ReaderEmojiPackView(note, accountViewModel, nav)
        } else {
            PackScaffold(caption = "", nav = nav) {}
        }
    }
}

/** One emoji on screen, with the bucket it lives in: a pack may hold the same shortcode in both. */
private data class PackEmoji(
    val emoji: EmojiUrlTag,
    val isPrivate: Boolean,
)

/** What the header shows, read from the owner's decrypted pack or from the event itself. */
private data class PackHeaderInfo(
    val title: String,
    val image: String?,
    val description: String?,
    val emojis: List<PackEmoji>,
)

@Composable
private fun PackScaffold(
    caption: String,
    nav: INav,
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = { TopBarWithBackButton(caption = caption, nav = nav) },
        floatingActionButton = floatingActionButton,
    ) { padding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(
                        top = padding.calculateTopPadding(),
                        bottom = padding.calculateBottomPadding(),
                    ).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            content()
        }
    }
}

/** Someone else's pack: everything a reader needs to decide, the toggle to use it, and the talk. */
@Composable
private fun ReaderEmojiPackView(
    note: AddressableNote,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event by observeNoteEvent<EmojiPackEvent>(note, accountViewModel)
    var preview by remember { mutableStateOf<EmojiUrlTag?>(null) }
    val untitled = stringRes(Res.string.kind_emoji_packs)

    val info =
        remember(event, untitled) {
            event?.let {
                PackHeaderInfo(
                    title = it.titleOrName()?.ifBlank { null } ?: it.dTag().ifBlank { untitled },
                    image = it.image()?.takeIf { url -> url.isNotBlank() },
                    description = it.description()?.takeIf { text -> text.isNotBlank() },
                    emojis = it.publicEmojis().map { emoji -> PackEmoji(emoji, false) }.distinctBy { emoji -> emoji.emoji.code },
                )
            }
        }

    PackScaffold(caption = info?.title ?: "", nav = nav) {
        PackThread(
            note = note,
            info = info,
            header = { current ->
                EmojiPackHeader(
                    info = current,
                    note = note,
                    isOwner = false,
                    onEdit = null,
                    onImport = null,
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            },
            emptyBody = null,
            onOpen = { preview = it.emoji },
            accountViewModel = accountViewModel,
            nav = nav,
        )
    }

    preview?.let { emoji ->
        EmojiPreviewDialog(
            emoji = emoji,
            packNote = note,
            accountViewModel = accountViewModel,
            // The reader is already looking at this pack: the dialog does not offer to open it.
            nav = null,
            onDismiss = { preview = null },
        )
    }
}

/** The account's own pack: the reader's page plus the tools that change it. */
@Composable
private fun OwnEmojiPackView(
    viewModel: EmojiPackViewModel,
    note: AddressableNote?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val pack by viewModel.selectedPackFlow.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<PackEmoji?>(null) }
    var pendingDelete by remember { mutableStateOf<PackEmoji?>(null) }

    val caption = pack?.let { listTitle(it.title, it.identifier, Res.string.kind_emoji_packs) } ?: ""

    // Collapse to one cell per (shortcode, visibility). A pack can carry duplicate shortcodes:
    // NIP-30 puts no uniqueness constraint on emoji tags, so foreign packs and ones edited by older
    // versions of this app may repeat them. Two same-code cells in the same visibility bucket are
    // indistinguishable to the user and share one delete path (removeEmoji deletes by shortcode,
    // so it would drop both), and their identical keys would crash the list. distinctBy keeps the
    // first. Dedup on code + visibility so a legit public/private pair of the same shortcode (told
    // apart by the lock badge, deleted separately) survives.
    val info =
        remember(pack, caption) {
            pack?.let { currentPack ->
                PackHeaderInfo(
                    title = caption,
                    image = currentPack.image?.takeIf { it.isNotBlank() },
                    description = currentPack.description?.takeIf { it.isNotBlank() },
                    emojis =
                        (currentPack.publicEmojis.map { PackEmoji(it, false) } + currentPack.privateEmojis.map { PackEmoji(it, true) })
                            .distinctBy { it.emoji.code to it.isPrivate },
                )
            }
        }

    PackScaffold(
        caption = caption,
        nav = nav,
        floatingActionButton = {
            FabBottomBarPadded(nav) {
                ExtendedFloatingActionButton(
                    text = { Text(text = stringRes(Res.string.add_emoji_fab)) },
                    icon = {
                        Icon(
                            symbol = MaterialSymbols.Add,
                            contentDescription = null,
                        )
                    },
                    onClick = { showAddDialog = true },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                )
            }
        },
    ) {
        if (note != null) {
            val identifier = pack?.identifier
            PackThread(
                note = note,
                info = info,
                header = { current ->
                    EmojiPackHeader(
                        info = current,
                        note = note,
                        isOwner = true,
                        onEdit = identifier?.let { { nav.nav(Route.EmojiPackMetadataEdit(it)) } },
                        // An empty pack's body offers Import itself.
                        onImport = if (current.emojis.isEmpty()) null else ({ showImportDialog = true }),
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                },
                emptyBody = { EmptyEmojiPack(onImport = { showImportDialog = true }) },
                onOpen = { selected = it },
                accountViewModel = accountViewModel,
                nav = nav,
                // Keeps the last reply clear of the "Add emoji" FAB.
                bottomSpace = 96.dp,
            )
        }
    }

    if (showAddDialog) {
        AddEmojiDialog(
            viewModel = viewModel,
            accountViewModel = accountViewModel,
            onDismiss = { showAddDialog = false },
            onConfirm = { tag, isPrivate ->
                accountViewModel.launchSigner {
                    viewModel.addEmoji(tag, isPrivate)
                }
                showAddDialog = false
            },
        )
    }

    if (showImportDialog) {
        ImportEmojisDialog(
            viewModel = viewModel,
            accountViewModel = accountViewModel,
            onDismiss = { showImportDialog = false },
        )
    }

    selected?.let { target ->
        EmojiDetailDialog(
            target = target,
            onRemove = {
                selected = null
                pendingDelete = target
            },
            onDismiss = { selected = null },
        )
    }

    pendingDelete?.let { target ->
        M3ActionDialog(
            title = stringRes(Res.string.emoji_remove_dialog_title, target.emoji.code),
            onDismiss = { pendingDelete = null },
        ) {
            M3ActionSection {
                M3ActionRow(
                    icon = MaterialSymbols.Delete,
                    text = stringRes(Res.string.quick_action_delete),
                    isDestructive = true,
                ) {
                    accountViewModel.launchSigner {
                        // removeEmoji must be called with the matching isPrivate flag
                        // so we remove from the encrypted `.content` rather than the
                        // public tag array (or vice-versa).
                        viewModel.removeEmoji(target.emoji.code, target.isPrivate)
                    }
                    pendingDelete = null
                }
            }
        }
    }
}

/**
 * The pack as a thread: its header, every emoji, then the reactions row (likes, zaps, boosts,
 * replies, Share) and every reply under it, exactly as the thread screen draws them. The pack
 * takes the place of the thread's root card, so nothing about it shows twice.
 */
@Composable
private fun PackThread(
    note: AddressableNote,
    info: PackHeaderInfo?,
    header: @Composable (PackHeaderInfo) -> Unit,
    emptyBody: (@Composable () -> Unit)?,
    onOpen: (PackEmoji) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
    bottomSpace: Dp = 0.dp,
) {
    val noteId = note.idHex
    val feedViewModel: ThreadFeedViewModel =
        rememberViewModel(
            key = noteId + "NostrThreadFeedViewModel",
            factory = ThreadFeedViewModel.Factory(accountViewModel.account, noteId),
        )

    WatchLifecycleAndUpdateModel(feedViewModel)
    ThreadFilterAssemblerSubscription(noteId, accountViewModel)
    // Loads every post of this thread.
    EventFinderFilterAssemblerSubscription(note, accountViewModel)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sidePadding = LocalFeedSidePadding.current
        val usable = maxWidth - sidePadding * 2 - PackPadding * 2
        val columns = max(1, ((usable + EmojiGap) / (EmojiCardMinWidth + EmojiGap)).toInt())

        // The thread's list pads its bottom by this, so the last reply clears the owner's FAB.
        CompositionLocalProvider(LocalDisappearingScaffoldPadding provides PaddingValues(bottom = bottomSpace)) {
            // Rows of the grid, cut once per pack and width rather than on every recomposition.
            val rows = remember(info, columns) { info?.emojis?.chunked(columns).orEmpty() }
            ThreadFeedView(noteId, feedViewModel, accountViewModel, nav) {
                if (info != null) {
                    item(key = "pack-header") {
                        Box(Modifier.padding(start = PackPadding, end = PackPadding, top = PackPadding, bottom = 8.dp)) { header(info) }
                    }
                    if (info.emojis.isEmpty()) {
                        emptyBody?.let { body -> item(key = "pack-empty") { body() } }
                    } else {
                        items(rows.size, key = { "pack-row-$columns-$it" }) { index ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = PackPadding).padding(bottom = EmojiGap),
                                horizontalArrangement = Arrangement.spacedBy(EmojiGap),
                            ) {
                                val row = rows[index]
                                row.forEach { item ->
                                    Box(Modifier.weight(1f)) { EmojiCard(item = item, onClick = { onOpen(item) }) }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                item(key = "pack-reactions") {
                    Column(Modifier.padding(horizontal = 4.dp)) {
                        ReactionsRow(
                            baseNote = note,
                            showReactionDetail = true,
                            addPadding = true,
                            editState = null,
                            accountViewModel = accountViewModel,
                            nav = nav,
                        )
                    }
                    HorizontalDivider(thickness = DividerThickness)
                }
            }
        }
    }
}

/**
 * The top of the pack: its cover, title, author and size, its description, then the actions.
 * Everyone gets Use / In use; the owner also gets Edit and, unless the empty pack's body already
 * offers it ([onImport] null), Import. The reactions row and the replies follow the emojis.
 */
@Composable
private fun EmojiPackHeader(
    info: PackHeaderInfo,
    note: AddressableNote?,
    isOwner: Boolean,
    onEdit: (() -> Unit)?,
    onImport: (() -> Unit)?,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier.size(CoverSize).clip(CoverShape).background(colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (info.image != null) {
                    AsyncImage(
                        model = info.image,
                        contentDescription = info.title,
                        modifier = Modifier.size(CoverSize),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        symbol = MaterialSymbols.EmojiEmotions,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = info.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                PackByline(note, isOwner, info.emojis.size, accountViewModel, nav)
            }

            // The post's usual 3-dot menu: copy, share, bookmark, broadcast, report, delete, ...
            if (note != null) {
                Box(Modifier.align(Alignment.Top)) {
                    MoreOptionsButton(baseNote = note, accountViewModel = accountViewModel, nav = nav)
                }
            }
        }

        info.description?.let {
            // A pack's description often shows off its own emojis, so resolve them from the pack.
            val emojiMap = remember(info.emojis) { info.emojis.associate { e -> e.emoji.code to e.emoji.url }.toImmutableMap() }
            CreateTextWithEmoji(
                text = it,
                emojis = emojiMap,
                color = colors.onSurfaceVariant,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (note != null) {
                EmojiPackUseButton(note, accountViewModel)
            }
            // The owner's tools stay icons so the row fits a phone: Add emoji is the FAB, and an
            // empty pack offers Import in its body as well.
            if (onEdit != null) {
                PackIconButton(MaterialSymbols.Edit, stringRes(Res.string.edit_emoji_pack), onEdit)
            }
            if (onImport != null) {
                PackIconButton(MaterialSymbols.Upload, stringRes(Res.string.emoji_import_title), onImport)
            }
        }
    }
}

/** "Yours · 3 emojis", or the author's picture and "by Jay · 50 emojis", opening their profile. */
@Composable
private fun PackByline(
    note: AddressableNote?,
    isOwner: Boolean,
    emojiCount: Int,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val count = pluralStringRes(Res.plurals.emoji_pack_emoji_count, emojiCount, emojiCount)
    val author = note?.author
    val style = MaterialTheme.typography.bodyLarge
    val color = MaterialTheme.colorScheme.onSurfaceVariant

    if (isOwner || author == null) {
        val text = if (isOwner) stringRes(Res.string.emoji_pack_yours) + " · " + count else count
        Text(text = text, style = style, color = color, maxLines = 1)
    } else {
        val name by observeUserName(author, accountViewModel)
        Row(
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { nav.nav(Route.Profile(author.pubkeyHex)) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UserPicture(author, 24.dp, accountViewModel = accountViewModel, nav = nav)
            Text(
                text = stringRes(Res.string.my_emoji_list_by_author, name) + " · " + count,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PackIconButton(
    symbol: MaterialSymbol,
    label: String,
    onClick: () -> Unit,
) {
    HoverTooltip(label) {
        OutlinedIconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
            Icon(symbol, contentDescription = label, modifier = Modifier.size(18.dp))
        }
    }
}

/** A new pack's first screen: what it is for and the fastest way to fill it. */
@Composable
fun EmptyEmojiPack(onImport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // A soft halo around the badge.
        Box(
            modifier =
                Modifier
                    .size(136.dp)
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    symbol = MaterialSymbols.AddReaction,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                    modifier = Modifier.size(48.dp),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringRes(Res.string.emoji_pack_empty_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringRes(Res.string.emoji_pack_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onImport) {
            Icon(symbol = MaterialSymbols.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringRes(Res.string.emoji_import_cta))
        }
        // Keeps the content clear of the "Add emoji" FAB below it.
        Spacer(Modifier.height(72.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiCard(
    item: PackEmoji,
    onClick: () -> Unit,
) {
    val shortcode = remember(item.emoji.code) { ":${item.emoji.code}:" }
    val privateLabel = stringRes(Res.string.emoji_private_badge)
    val colors = MaterialTheme.colorScheme

    HoverTooltip(shortcode) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(EmojiCardShape)
                    .background(colors.surfaceContainer)
                    .combinedClickable(onClick = onClick, onLongClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(EmojiImageSize), contentAlignment = Alignment.Center) {
                // The clickable card merges its children for screen readers: the name under the
                // image and the lock badge already say what this is, so the image says nothing.
                EmojiImage(
                    url = item.emoji.url,
                    contentDescription = null,
                    modifier = Modifier.size(EmojiImageSize),
                )
                if (item.isPrivate) {
                    PrivateBadge(privateLabel, Modifier.align(Alignment.TopEnd))
                }
            }
            Text(
                text = shortcode,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The emoji, or a broken-image mark where its URL does not load, so no card is ever blank. */
@Composable
private fun EmojiImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier,
) {
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Icon(
                symbol = MaterialSymbols.BrokenImage,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
        }
    } else {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            modifier = modifier,
            // Fit, not Crop: a wide meme or a tall sticker keeps its whole shape.
            contentScale = ContentScale.Fit,
            onError = { failed = true },
        )
    }
}

@Composable
private fun PrivateBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol = MaterialSymbols.Lock,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(14.dp),
        )
    }
}

/** One emoji large: its shortcode, its full URL, and copying or removing it. */
@Composable
private fun EmojiDetailDialog(
    target: PackEmoji,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shortcode = remember(target.emoji.code) { ":${target.emoji.code}:" }
    val clipboard = LocalClipboard.current
    val notice = rememberShortNotice()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    fun copy(text: String) {
        scope.launch {
            clipboard.setText(text)
            notice.show(loadStringRes(Res.string.copied_to_clipboard))
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.6f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(colors.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    EmojiImage(
                        url = target.emoji.url,
                        contentDescription = shortcode,
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = shortcode,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (target.isPrivate) {
                            Icon(
                                symbol = MaterialSymbols.Lock,
                                contentDescription = stringRes(Res.string.emoji_private_badge),
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    SelectionContainer {
                        Text(
                            text = target.emoji.url,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { copy(shortcode) }) {
                        Icon(MaterialSymbols.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringRes(Res.string.emoji_copy_shortcode))
                    }
                    OutlinedButton(onClick = { copy(target.emoji.url) }) {
                        Icon(MaterialSymbols.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringRes(Res.string.emoji_copy_url))
                    }
                }

                TextButton(
                    onClick = onRemove,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) {
                    Icon(MaterialSymbols.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringRes(Res.string.remove))
                }
            }
        }
    }
}
