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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.customFeeds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.feeds.custom.FeedBuilderState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_authors
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_authors_explainer
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_edit_title
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_emoji
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_exclude_authors
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_exclude_keywords
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_hashtags
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_hashtags_explainer
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_invalid
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kind_comments
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kind_highlights
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kind_long_form
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kind_notes
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kind_pictures
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kind_reposts
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kind_videos
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kinds
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_kinds_explainer
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_name
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_new_title
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_relays
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_relays_explainer
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_remove
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_search_people
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightPage
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip68Picture.PictureEvent
import com.vitorpamplona.quartz.nip71Video.AddressableNormalVideoEvent
import com.vitorpamplona.quartz.nip71Video.AddressableShortVideoEvent
import com.vitorpamplona.quartz.nip71Video.VideoNormalEvent
import com.vitorpamplona.quartz.nip71Video.VideoShortEvent
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent
import org.jetbrains.compose.resources.StringResource

private val ChipShape = RoundedCornerShape(50)

// Room for a family or flag emoji (several code points joined), never half of a surrogate pair.
private const val MAX_EMOJI_CODE_POINTS = 8

private fun String.takeCodePoints(max: Int): String {
    var end = 0
    var count = 0
    while (end < length && count < max) {
        end += if (this[end].isHighSurrogate() && end + 1 < length && this[end + 1].isLowSurrogate()) 2 else 1
        count++
    }
    return substring(0, end)
}

/** The kinds a feed can be narrowed to; each chip stands for one or more event kinds. */
private val kindPresets: List<Pair<StringResource, List<Int>>> =
    listOf(
        Res.string.custom_feeds_kind_notes to listOf(TextNoteEvent.KIND),
        Res.string.custom_feeds_kind_reposts to listOf(RepostEvent.KIND, GenericRepostEvent.KIND),
        Res.string.custom_feeds_kind_comments to listOf(CommentEvent.KIND),
        Res.string.custom_feeds_kind_long_form to listOf(LongFormContentEvent.KIND),
        Res.string.custom_feeds_kind_pictures to listOf(PictureEvent.KIND),
        Res.string.custom_feeds_kind_videos to listOf(VideoNormalEvent.KIND, VideoShortEvent.KIND, AddressableNormalVideoEvent.KIND, AddressableShortVideoEvent.KIND),
        Res.string.custom_feeds_kind_highlights to listOf(HighlightEvent.KIND),
    )

/**
 * Creates a custom feed, or edits the one with [id]: a name and emoji, the people, hashtags and
 * relays it reads (all that are set must match), the kinds it shows, and the people and words it
 * hides. Saving a new feed also shows it on Home.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditCustomFeedScreen(
    id: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val settings = accountViewModel.account.settings
    val state = remember(id) { FeedBuilderState(settings.customFeeds.value.firstOrNull { it.id == id }) }

    PlatformBackHandler { nav.popBack() }

    Scaffold(
        topBar = {
            SavingTopBar(
                titleRes = if (id == null) Res.string.custom_feeds_new_title else Res.string.custom_feeds_edit_title,
                isActive = { state.isValid },
                onCancel = { nav.popBack() },
                onPost = {
                    val feed = state.toDefinition()
                    settings.saveCustomFeed(feed)
                    if (id == null) settings.changeDefaultHomeFollowList(TopFilter.CustomFeed(feed.id))
                    nav.popBack()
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
                FormSection {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LabeledField(Res.string.custom_feeds_emoji, modifier = Modifier.width(88.dp)) {
                            FormTextField(
                                value = state.emoji,
                                onValueChange = { state.emoji = it.takeCodePoints(MAX_EMOJI_CODE_POINTS) },
                                textStyle = MaterialTheme.typography.bodyLarge.merge(TextStyle(textAlign = TextAlign.Center)),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            )
                        }
                        LabeledField(Res.string.custom_feeds_name, modifier = Modifier.weight(1f)) {
                            FormTextField(
                                value = state.name,
                                onValueChange = { state.name = it },
                                keyboardOptions =
                                    KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Sentences,
                                        imeAction = ImeAction.Next,
                                    ),
                            )
                        }
                    }

                    if (!state.isValid) {
                        Text(
                            stringRes(Res.string.custom_feeds_invalid),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.grayText,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }

                FormSection(Res.string.custom_feeds_authors, Res.string.custom_feeds_authors_explainer) {
                    PeoplePicker(state.authors, accountViewModel, nav)
                }

                FormSection(Res.string.custom_feeds_hashtags, Res.string.custom_feeds_hashtags_explainer) {
                    WordList(
                        items = state.hashtags,
                        leadingIcon = MaterialSymbols.Tag,
                        chipPrefix = "#",
                        placeholder = "nostr",
                        keyboardType = KeyboardType.Text,
                        normalize = {
                            it
                                .trim()
                                .removePrefix("#")
                                .lowercase()
                                .ifBlank { null }
                        },
                    )
                }

                FormSection(Res.string.custom_feeds_kinds, Res.string.custom_feeds_kinds_explainer) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        kindPresets.forEach { (label, kinds) ->
                            val selected = kinds.all { it in state.kinds }
                            FilterChip(
                                selected = selected,
                                onClick = { if (selected) state.kinds.removeAll(kinds) else state.kinds.addAll(kinds.filterNot { it in state.kinds }) },
                                label = { Text(stringRes(label)) },
                                leadingIcon =
                                    if (selected) {
                                        { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                    } else {
                                        null
                                    },
                                shape = ChipShape,
                            )
                        }
                    }
                }

                FormSection(Res.string.custom_feeds_relays, Res.string.custom_feeds_relays_explainer) {
                    WordList(
                        items = state.relays,
                        leadingIcon = MaterialSymbols.Dns,
                        placeholder = "wss://",
                        keyboardType = KeyboardType.Uri,
                        normalize = { it.trim().normalizeRelayUrlOrNull()?.url },
                    )
                }

                FormSection(Res.string.custom_feeds_exclude_authors) {
                    PeoplePicker(state.excludeAuthors, accountViewModel, nav)
                }

                FormSection(Res.string.custom_feeds_exclude_keywords) {
                    WordList(
                        items = state.excludeKeywords,
                        leadingIcon = MaterialSymbols.Block,
                        keyboardType = KeyboardType.Text,
                        normalize = { it.trim().ifBlank { null } },
                    )
                }
            }
        }
    }
}

/** Free-text entries shown as removable chips; [normalize] cleans an entry or rejects it with null. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordList(
    items: SnapshotStateList<String>,
    leadingIcon: MaterialSymbol,
    keyboardType: KeyboardType,
    normalize: (String) -> String?,
    chipPrefix: String = "",
    placeholder: String? = null,
) {
    var input by remember { mutableStateOf("") }
    val add = {
        normalize(input)?.let { if (it !in items) items.add(it) }
        input = ""
    }

    if (items.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.toList().forEach { item ->
                InputChip(
                    selected = false,
                    onClick = { items.remove(item) },
                    label = { Text(chipPrefix + item) },
                    trailingIcon = {
                        Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.custom_feeds_remove), modifier = Modifier.size(16.dp))
                    },
                    shape = ChipShape,
                )
            }
        }
    }

    val canAdd = normalize(input) != null
    FormTextField(
        value = input,
        onValueChange = { input = it },
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = {
            IconButton(onClick = add, enabled = canAdd) {
                Icon(
                    MaterialSymbols.Add,
                    contentDescription = stringRes(Res.string.add),
                    tint = if (canAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
                )
            }
        },
        keyboardOptions =
            KeyboardOptions(
                keyboardType = keyboardType,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
        keyboardActions = KeyboardActions(onDone = { add() }),
    )
}

/** People chosen by searching names, NIP-05 addresses or npubs, shown as removable chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeoplePicker(
    selected: SnapshotStateList<HexKey>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var input by remember { mutableStateOf("") }
    val suggestions = remember { UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder()) }
    DisposableEffect(Unit) { onDispose { suggestions.reset() } }

    if (selected.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            selected.toList().forEach { hex ->
                val user = remember(hex) { accountViewModel.checkGetOrCreateUser(hex) }
                InputChip(
                    selected = false,
                    onClick = { selected.remove(hex) },
                    label = { Text(user?.toBestDisplayName() ?: hex.take(8)) },
                    avatar = { UserPicture(userHex = hex, size = 24.dp, accountViewModel = accountViewModel, nav = nav) },
                    trailingIcon = {
                        Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.custom_feeds_remove), modifier = Modifier.size(16.dp))
                    },
                    shape = ChipShape,
                )
            }
        }
    }

    FormTextField(
        value = input,
        onValueChange = {
            input = it
            if (it.length > 2) suggestions.processCurrentWord(it) else suggestions.reset()
        },
        placeholder = stringRes(Res.string.custom_feeds_search_people),
        leadingIcon = MaterialSymbols.Search,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
    )

    if (input.length > 2) {
        ShowUserSuggestionList(
            userSuggestions = suggestions,
            onSelect = { user ->
                if (user.pubkeyHex !in selected) selected.add(user.pubkeyHex)
                input = ""
                suggestions.reset()
            },
            accountViewModel = accountViewModel,
            modifier = SuggestionListDefaultHeightPage,
        )
    }
}
