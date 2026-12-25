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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.badges.award

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.badges.award.AwardBadgeViewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.award_badge
import com.vitorpamplona.amethyst.commons.resources.award_badge_action
import com.vitorpamplona.amethyst.commons.resources.award_badge_loading
import com.vitorpamplona.amethyst.commons.resources.award_badge_remove_recipient
import com.vitorpamplona.amethyst.commons.resources.award_badge_search_placeholder
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.MyAsyncImage
import com.vitorpamplona.amethyst.commons.ui.components.Nip05OrPubkeyLine
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightPage
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey

private val BadgeThumbShape = RoundedCornerShape(12.dp)

/**
 * Awards a badge: the badge on top, then the recipients picked so far in a card, then a search
 * field whose live matches (name, npub, NIP-05) add a recipient when tapped.
 */
@Composable
fun AwardBadgeScreen(
    kind: Int,
    pubKeyHex: HexKey,
    dTag: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val vm: AwardBadgeViewModel = rememberViewModel { AwardBadgeViewModel() }

    LaunchedEffect(accountViewModel, kind, pubKeyHex, dTag) {
        vm.init(accountViewModel.account, kind, pubKeyHex, dTag)
    }

    var searchInput by remember { mutableStateOf("") }
    val selectedUsers = remember { mutableStateListOf<User>() }

    val userSuggestions =
        remember {
            UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder())
        }

    DisposableEffect(Unit) {
        onDispose { userSuggestions.reset() }
    }

    PlatformBackHandler {
        nav.popBack()
    }

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = Res.string.award_badge_action,
                titleRes = Res.string.award_badge,
                isActive = { vm.definition != null && selectedUsers.isNotEmpty() },
                onCancel = { nav.popBack() },
                onPost = {
                    val toAward = selectedUsers.toList()
                    accountViewModel.launchSigner {
                        vm.sendPost(toAward)
                        nav.popBack()
                    }
                },
            )
        },
    ) { padding ->
        Surface(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe(),
        ) {
            FormScreenColumn {
                BadgeSummary(vm, accountViewModel)

                FormSection {
                    if (selectedUsers.isNotEmpty()) {
                        FormCard {
                            selectedUsers.toList().forEachIndexed { index, user ->
                                if (index > 0) FormDivider(startIndent = 72.dp)
                                SelectedUserRow(
                                    user = user,
                                    accountViewModel = accountViewModel,
                                    nav = nav,
                                    onClear = { selectedUsers.remove(user) },
                                )
                            }
                        }
                    }

                    FormTextField(
                        value = searchInput,
                        onValueChange = { newValue ->
                            searchInput = newValue
                            if (newValue.length > 2) {
                                userSuggestions.processCurrentWord(newValue)
                            } else {
                                userSuggestions.reset()
                            }
                        },
                        placeholder = stringRes(Res.string.award_badge_search_placeholder),
                        leadingIcon = MaterialSymbols.Search,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    )

                    if (searchInput.length > 2) {
                        ShowUserSuggestionList(
                            userSuggestions = userSuggestions,
                            onSelect = { user ->
                                if (selectedUsers.none { it.pubkeyHex == user.pubkeyHex }) {
                                    selectedUsers.add(user)
                                }
                                searchInput = ""
                                userSuggestions.reset()
                            },
                            accountViewModel = accountViewModel,
                            modifier = SuggestionListDefaultHeightPage,
                            itemColors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            showDividers = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeSummary(
    vm: AwardBadgeViewModel,
    accountViewModel: AccountViewModel,
) {
    val def = vm.definition
    FormCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val imageUrl = def?.thumb()?.ifBlank { null } ?: def?.image()?.ifBlank { null }
            if (imageUrl != null) {
                // The slot stays 56dp while it loads or fails, so the text beside it doesn't jump.
                MyAsyncImage(
                    imageUrl = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    mainImageModifier = Modifier.size(56.dp).clip(BadgeThumbShape),
                    loadedImageModifier = Modifier.size(56.dp),
                    accountViewModel = accountViewModel,
                    onLoadingBackground = { BadgeTile() },
                    onError = { BadgeTile() },
                )
            } else {
                BadgeTile()
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (def == null) {
                    Text(
                        text = stringRes(Res.string.award_badge_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.grayText,
                    )
                } else {
                    Text(
                        text = def.name() ?: def.dTag(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    def.description()?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeTile() {
    Box(
        modifier =
            Modifier
                .size(56.dp)
                .clip(BadgeThumbShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol = MaterialSymbols.MilitaryTech,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun SelectedUserRow(
    user: User,
    accountViewModel: AccountViewModel,
    nav: INav,
    onClear: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        UserPicture(
            userHex = user.pubkeyHex,
            size = 40.dp,
            accountViewModel = accountViewModel,
            nav = nav,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.toBestDisplayName(),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Nip05OrPubkeyLine(user)
        }
        IconButton(onClick = onClear) {
            Icon(
                symbol = MaterialSymbols.Close,
                contentDescription = stringRes(Res.string.award_badge_remove_recipient),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
