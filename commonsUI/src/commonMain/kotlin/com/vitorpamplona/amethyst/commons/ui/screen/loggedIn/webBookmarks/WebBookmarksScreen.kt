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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.webBookmarks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_add_title
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_delete
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_delete_confirm
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_description_label
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_edit_title
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_open_url
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_save
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_tags_label
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_tags_placeholder
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_title_label
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_url_label
import com.vitorpamplona.amethyst.commons.resources.web_bookmark_url_placeholder
import com.vitorpamplona.amethyst.commons.resources.web_bookmarks
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.UrlPreviewState
import com.vitorpamplona.amethyst.commons.ui.components.formDangerButtonColors
import com.vitorpamplona.amethyst.commons.ui.components.keyboardScrollable
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.feeds.RefresheableBox
import com.vitorpamplona.amethyst.commons.ui.feeds.RenderFeedContentState
import com.vitorpamplona.amethyst.commons.ui.feeds.ScrollStateKeys
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.layouts.DisappearingScaffold
import com.vitorpamplona.amethyst.commons.ui.layouts.rememberFeedContentPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.FabBottomBarPadded
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ShorterTopAppBar
import com.vitorpamplona.amethyst.commons.ui.note.ArrowBackIcon
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocalNotePlatform
import com.vitorpamplona.amethyst.commons.ui.note.platform.rememberUrlPreviewState
import com.vitorpamplona.amethyst.commons.ui.platform.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.screen.SaveableFeedState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.FeedPadding
import com.vitorpamplona.amethyst.commons.ui.theme.QuoteBorder
import com.vitorpamplona.amethyst.commons.ui.theme.Size55Modifier
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipB0WebBookmarks.WebBookmarkEvent
import kotlinx.coroutines.launch

@Composable
fun WebBookmarksScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    RenderWebBookmarksScreen(accountViewModel.feedStates.webBookmarks, accountViewModel, nav)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RenderWebBookmarksScreen(
    feedState: FeedContentState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    WatchLifecycleAndUpdateModel(feedState)

    var showAddDialog by remember { mutableStateOf(false) }

    if (showAddDialog) {
        WebBookmarkEditDialog(
            accountViewModel = accountViewModel,
            onDismiss = { showAddDialog = false },
            onSave = { url, title, description, tags ->
                accountViewModel.launchSigner {
                    accountViewModel.account.sendWebBookmark(url, title, description, tags)
                }
                showAddDialog = false
            },
        )
    }

    DisappearingScaffold(
        isInvertedLayout = false,
        topBar = {
            ShorterTopAppBar(
                title = {
                    Text(text = stringRes(id = Res.string.web_bookmarks))
                },
                navigationIcon = {
                    if (nav.canPop()) {
                        IconButton(onClick = nav::popBack) {
                            ArrowBackIcon()
                        }
                    }
                },
            )
        },
        bottomBar = {
            AppBottomBar(Route.WebBookmarks, nav, accountViewModel) { route ->
                if (route == Route.WebBookmarks) {
                    feedState.sendToTop()
                } else {
                    nav.navBottomBar(route)
                }
            }
        },
        floatingButton = {
            FabBottomBarPadded(nav) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    modifier = Size55Modifier,
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                ) {
                    Icon(
                        symbol = MaterialSymbols.Add,
                        contentDescription = stringRes(Res.string.web_bookmark_add_title),
                    )
                }
            }
        },
        accountViewModel = accountViewModel,
    ) {
        RefresheableBox(feedState) {
            SaveableFeedState(feedState, ScrollStateKeys.WEB_BOOKMARKS) { listState ->
                RenderFeedContentState(
                    feedContentState = feedState,
                    accountViewModel = accountViewModel,
                    listState = listState,
                    nav = nav,
                    routeForLastRead = null,
                    onLoaded = { WebBookmarksFeedLoaded(it, listState, accountViewModel, nav) },
                )
            }
        }
    }
}

@Composable
private fun WebBookmarksFeedLoaded(
    loaded: FeedState.Loaded,
    listState: LazyListState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val items by loaded.feed.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.keyboardScrollable(listState),
        contentPadding = rememberFeedContentPadding(FeedPadding),
        state = listState,
    ) {
        itemsIndexed(items.list, key = { _, item -> item.idHex }) { _, item ->
            WebBookmarkCard(item, accountViewModel, nav)

            HorizontalDivider(thickness = DividerThickness)
        }
    }
}

@Composable
private fun WebBookmarkCard(
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = note.event as? WebBookmarkEvent ?: return
    val uriHandler = LocalUriHandler.current

    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    if (showEditDialog) {
        WebBookmarkEditDialog(
            accountViewModel = accountViewModel,
            initialUrl = event.url(),
            initialTitle = event.title() ?: "",
            initialDescription = event.description(),
            initialTags = event.hashtags().joinToString(", "),
            onDismiss = { showEditDialog = false },
            onSave = { url, title, description, tags ->
                accountViewModel.launchSigner {
                    accountViewModel.account.sendWebBookmark(url, title, description, tags, editing = event)
                }
                showEditDialog = false
            },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            icon = { Icon(symbol = MaterialSymbols.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringRes(Res.string.web_bookmark_delete)) },
            text = { Text(stringRes(Res.string.web_bookmark_delete_confirm)) },
            // The answer names the action and wears the danger color, instead of a bare Yes / No.
            confirmButton = {
                Button(
                    onClick = {
                        accountViewModel.launchSigner {
                            accountViewModel.account.deleteWebBookmark(event)
                        }
                        showDeleteDialog = false
                    },
                    colors = formDangerButtonColors(),
                ) {
                    Text(stringRes(Res.string.web_bookmark_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringRes(Res.string.cancel))
                }
            },
        )
    }

    val urlPreviewState = rememberUrlPreviewState(event.url(), accountViewModel)

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { uriHandler.openUri(event.url()) }
                .padding(16.dp),
    ) {
        val previewInfo = (urlPreviewState as? UrlPreviewState.Loaded)?.previewInfo

        if (previewInfo?.imageUrlFullPath?.isNotBlank() == true) {
            AsyncImage(
                model = previewInfo.imageUrlFullPath,
                contentDescription = event.title() ?: previewInfo.title,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(QuoteBorder),
            )

            Spacer(modifier = Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title() ?: previewInfo?.title?.ifBlank { null } ?: event.url(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = previewInfo?.verifiedHost ?: event.url(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row {
                IconButton(onClick = { uriHandler.openUri(event.url()) }) {
                    Icon(
                        symbol = MaterialSymbols.OpenInBrowser,
                        contentDescription = stringRes(Res.string.web_bookmark_open_url),
                    )
                }
                IconButton(onClick = { showEditDialog = true }) {
                    Icon(
                        symbol = MaterialSymbols.Edit,
                        contentDescription = stringRes(Res.string.web_bookmark_edit_title),
                    )
                }
                IconButton(onClick = { showDeleteDialog = true }) {
                    Icon(
                        symbol = MaterialSymbols.Delete,
                        contentDescription = stringRes(Res.string.web_bookmark_delete),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        val description = event.description().ifBlank { previewInfo?.description ?: "" }
        if (description.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val tags = event.hashtags()
        if (tags.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Row {
                tags.forEach { tag ->
                    Text(
                        text = "#$tag",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun WebBookmarkEditDialog(
    accountViewModel: AccountViewModel,
    initialUrl: String = "",
    initialTitle: String = "",
    initialDescription: String = "",
    initialTags: String = "",
    onDismiss: () -> Unit,
    onSave: (url: String, title: String?, description: String, tags: List<String>) -> Unit,
) {
    var url by remember { mutableStateOf(initialUrl) }
    var title by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription) }
    var tags by remember { mutableStateOf(initialTags) }
    var isLoadingPreview by remember { mutableStateOf(false) }
    var lastFetchedUrl by remember { mutableStateOf(initialUrl) }

    val isEditing = initialUrl.isNotEmpty()
    val scope = rememberCoroutineScope()
    val notePlatform = LocalNotePlatform.current

    fun fetchOpenGraphData(urlToFetch: String) {
        if (urlToFetch.isBlank() || urlToFetch == lastFetchedUrl) return

        val normalizedUrl = if (!urlToFetch.startsWith("http")) "https://$urlToFetch" else urlToFetch
        lastFetchedUrl = urlToFetch
        isLoadingPreview = true

        notePlatform.loadUrlPreview(normalizedUrl, accountViewModel) { state ->
            scope.launch {
                when (state) {
                    is UrlPreviewState.Loaded -> {
                        val info = state.previewInfo
                        if (title.isBlank() && info.title.isNotBlank()) {
                            title = info.title
                        }
                        if (description.isBlank() && info.description.isNotBlank()) {
                            description = info.description
                        }
                    }

                    else -> {}
                }
                isLoadingPreview = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        // A dialog's default surfaceContainerHigh is the fields' own fill; one step lower keeps them visible.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Text(
                stringRes(
                    if (isEditing) Res.string.web_bookmark_edit_title else Res.string.web_bookmark_add_title,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
            ) {
                // The title and description fill in from the page once the link loses focus.
                LabeledField(Res.string.web_bookmark_url_label) {
                    FormTextField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = stringRes(Res.string.web_bookmark_url_placeholder),
                        leadingIcon = MaterialSymbols.Link,
                        trailingIcon =
                            if (isLoadingPreview) {
                                {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            } else {
                                null
                            },
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next,
                            ),
                        modifier =
                            Modifier.onFocusChanged { focusState ->
                                if (!focusState.isFocused && url.isNotBlank()) {
                                    fetchOpenGraphData(url)
                                }
                            },
                    )
                }

                LabeledField(Res.string.web_bookmark_title_label) {
                    FormProseField(
                        value = title,
                        onValueChange = { title = it },
                        minLines = 1,
                        maxLines = 1,
                    )
                }

                LabeledField(Res.string.web_bookmark_description_label) {
                    FormProseField(
                        value = description,
                        onValueChange = { description = it },
                        minLines = 2,
                        maxLines = 3,
                    )
                }

                LabeledField(Res.string.web_bookmark_tags_label) {
                    FormTextField(
                        value = tags,
                        onValueChange = { tags = it },
                        placeholder = stringRes(Res.string.web_bookmark_tags_placeholder),
                        leadingIcon = MaterialSymbols.Tag,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (url.isNotBlank()) {
                        val normalizedUrl = if (!url.startsWith("http")) "https://$url" else url
                        val tagList = tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        onSave(normalizedUrl, title.ifBlank { null }, description, tagList)
                    }
                },
                enabled = url.isNotBlank(),
            ) {
                Text(stringRes(Res.string.web_bookmark_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}
