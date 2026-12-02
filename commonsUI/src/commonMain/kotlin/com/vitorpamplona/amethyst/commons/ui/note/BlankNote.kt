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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.HiddenWordSource
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.hiddenWordSource
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_hidden_by_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_matched
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_view_list
import com.vitorpamplona.amethyst.commons.resources.post_not_found
import com.vitorpamplona.amethyst.commons.resources.post_not_found_short
import com.vitorpamplona.amethyst.commons.resources.post_was_flagged_as_inappropriate_by
import com.vitorpamplona.amethyst.commons.resources.post_was_hidden
import com.vitorpamplona.amethyst.commons.resources.post_was_hidden_due_to_too_many_hashtags
import com.vitorpamplona.amethyst.commons.resources.reply_was_hidden_for_being_too_fast
import com.vitorpamplona.amethyst.commons.resources.show_anyway
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.NoteAuthorPicture
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets.muteSetTitle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ButtonBorder
import com.vitorpamplona.amethyst.commons.ui.theme.ButtonPadding
import com.vitorpamplona.amethyst.commons.ui.theme.Size35dp
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
@Preview
fun BlankNotePreview() {
    ThemeComparisonColumn { BlankNote() }
}

@Composable
fun BlankNote(
    modifier: Modifier = Modifier,
    shortPreview: Boolean = false,
) {
    Column(modifier = modifier) {
        Row {
            Column {
                Row(
                    modifier =
                        Modifier.padding(
                            start = 20.dp,
                            end = 20.dp,
                            bottom = 8.dp,
                            top = 8.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text =
                            if (shortPreview) {
                                stringRes(Res.string.post_not_found_short)
                            } else {
                                stringRes(Res.string.post_not_found)
                            },
                        modifier = Modifier.padding(30.dp),
                        color = Color.Gray,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
@Preview
fun HiddenNotePreview() {
    ThemeComparisonColumn(
        toPreview = {
            HiddenNote(
                reports = persistentSetOf(),
                isHiddenAuthor = true,
                accountViewModel = mockAccountViewModel(),
                nav = EmptyNav(),
            ) {}
        },
    )
}

@Composable
@Preview
fun HiddenNoteExcessiveHashtagsPreview() {
    ThemeComparisonColumn(
        toPreview = {
            HiddenNote(
                reports = persistentSetOf(),
                isHiddenAuthor = false,
                hasExcessiveHashtags = true,
                hashtagLimit = 8,
                accountViewModel = mockAccountViewModel(),
                nav = EmptyNav(),
            ) {}
        },
    )
}

@Composable
@Preview
fun HiddenNoteTooFastReplyPreview() {
    ThemeComparisonColumn(
        toPreview = {
            HiddenNote(
                reports = persistentSetOf(),
                isHiddenAuthor = false,
                isTooFastReply = true,
                tooFastReplySeconds = 5,
                accountViewModel = mockAccountViewModel(),
                nav = EmptyNav(),
            ) {}
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HiddenNote(
    reports: ImmutableSet<Note>,
    isHiddenAuthor: Boolean,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
    nav: INav,
    hasExcessiveHashtags: Boolean = false,
    hashtagLimit: Int = 0,
    isTooFastReply: Boolean = false,
    tooFastReplySeconds: Int = 0,
    onClick: () -> Unit,
) {
    val hasReporters = isHiddenAuthor || reports.isNotEmpty()
    val hasOwnReason = hasExcessiveHashtags || isTooFastReply
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(30.dp),
            ) {
                if (hasExcessiveHashtags) {
                    Text(
                        text = pluralStringRes(Res.plurals.post_was_hidden_due_to_too_many_hashtags, hashtagLimit, hashtagLimit),
                        color = Color.Gray,
                        textAlign = TextAlign.Center,
                    )
                }

                if (isTooFastReply) {
                    Text(
                        text = pluralStringRes(Res.plurals.reply_was_hidden_for_being_too_fast, tooFastReplySeconds, tooFastReplySeconds),
                        color = Color.Gray,
                        textAlign = TextAlign.Center,
                        modifier = if (hasExcessiveHashtags) Modifier.padding(top = 10.dp) else Modifier,
                    )
                }

                if (hasReporters || !hasOwnReason) {
                    Text(
                        text = stringRes(Res.string.post_was_flagged_as_inappropriate_by),
                        color = Color.Gray,
                        modifier =
                            if (hasOwnReason) {
                                Modifier.padding(top = 10.dp)
                            } else {
                                Modifier
                            },
                    )
                    FlowRow(modifier = Modifier.padding(top = 10.dp)) {
                        if (isHiddenAuthor) {
                            UserPicture(
                                user = accountViewModel.userProfile(),
                                size = Size35dp,
                                nav = nav,
                                accountViewModel = accountViewModel,
                            )
                        }
                        reports.forEach {
                            NoteAuthorPicture(
                                baseNote = it,
                                size = Size35dp,
                                accountViewModel = accountViewModel,
                                nav = nav,
                            )
                        }
                    }
                }

                FilledTonalButton(
                    modifier = Modifier.padding(top = 10.dp),
                    onClick = onClick,
                    shape = ButtonBorder,
                    contentPadding = ButtonPadding,
                ) {
                    Text(text = stringRes(Res.string.show_anyway))
                }
            }
        }
    }
}

@Preview
@Composable
fun HiddenNoteByMePreview() {
    ThemeComparisonColumn(
        toPreview = { HiddenNoteByMe {} },
    )
}

@Preview
@Composable
fun HiddenNoteByListPreview() {
    ThemeComparisonColumn(
        toPreview = { HiddenNoteByMe(hiddenBy = previewHiddenWordSource("Phishing domains", "hwl-phish-word")) {} },
    )
}

@Preview
@Composable
fun HiddenNoteByListLongWordPreview() {
    ThemeComparisonColumn(
        toPreview = {
            HiddenNoteByMe(
                hiddenBy =
                    previewHiddenWordSource(
                        title = "Wallet drainers, fake airdrops, phishing domains and every other scam link seen on relays this year",
                        word = "https://claim-airdrop.example/" + "verify-wallet-".repeat(12) + "now",
                    ),
            ) {}
        },
    )
}

@Preview
@Composable
fun HiddenNoteByListNarrowPreview() {
    ThemeComparisonColumn(
        toPreview = {
            HiddenNoteByMe(
                modifier = Modifier.width(220.dp),
                hiddenBy = previewHiddenWordSource("Phishing domains", "hwl-phish-word"),
            ) {}
        },
    )
}

private fun previewHiddenWordSource(
    title: String?,
    word: String,
) = HiddenWordSource(
    set =
        SubscribedMuteSet(
            address = Address(MuteSetEvent.KIND, "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194", "preview"),
            relayHint = null,
            title = title,
            description = null,
            words = listOf(word),
            rawWordCount = 1,
            createdAt = null,
            state = SubscribedMuteSet.State.Loaded,
        ),
    word = word,
)

/**
 * The placeholder of a quoted, boosted or replying [note] the account hides. When one subscribed
 * list's word alone hides it, it names the list and the word and offers the list's screen; for
 * every other reason it reads as it always has.
 */
@Composable
fun HiddenNoteByMe(
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
    onShowAnyway: () -> Unit,
) {
    HiddenNoteByMe(
        modifier = modifier,
        hiddenBy = rememberHiddenWordSource(note, accountViewModel),
        onViewList = { nav.nav(Route.MuteSetView(it.curator, it.address.dTag)) },
        onClick = onShowAnyway,
    )
}

/**
 * The subscribed list and word that alone hide [note], or null. Collects the account's hidden
 * words and subscribed sets only while a placeholder is drawn, and looks for the word off the main
 * thread, once per change of the note or of either input.
 */
@Composable
fun rememberHiddenWordSource(
    note: Note,
    accountViewModel: AccountViewModel,
): HiddenWordSource? {
    val choices by accountViewModel.account.hiddenUsers.flow
        .collectAsStateWithLifecycle()
    val subscribedSets by accountViewModel.account.subscribedMuteSets.flow
        .collectAsStateWithLifecycle()
    return rememberHiddenWordSource(note, choices, subscribedSets)
}

/**
 * [find] runs on a background thread, once for each change of [note], [choices] or
 * [subscribedSets]; until it answers, the placeholder keeps its general wording (or the answer
 * for the inputs before).
 */
@Composable
internal fun rememberHiddenWordSource(
    note: Note,
    choices: LiveHiddenUsers,
    subscribedSets: List<SubscribedMuteSet>,
    find: (Note, LiveHiddenUsers, List<SubscribedMuteSet>) -> HiddenWordSource? = { n, c, s -> n.hiddenWordSource(c, s) },
): HiddenWordSource? {
    val source = remember(note) { mutableStateOf<HiddenWordSource?>(null) }
    LaunchedEffect(note, choices, subscribedSets) {
        // With no list subscribed, no list can be named: no trip to a background thread.
        source.value = if (choices.listWords.isEmpty()) null else withContext(Dispatchers.Default) { find(note, choices, subscribedSets) }
    }
    return source.value
}

/**
 * The placeholder of a note the account hides. With [hiddenBy], it names the list and the matched
 * word, both as plain text with capped lines (a word is often a long spam link, and must not become
 * tappable), and adds View list beside Show Anyway.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HiddenNoteByMe(
    modifier: Modifier = Modifier,
    hiddenBy: HiddenWordSource? = null,
    onViewList: (SubscribedMuteSet) -> Unit = {},
    onClick: () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(30.dp),
            ) {
                if (hiddenBy == null) {
                    Text(
                        text = stringRes(Res.string.post_was_hidden),
                        color = Color.Gray,
                        textAlign = TextAlign.Center,
                    )

                    ShowAnywayButton(onClick, Modifier.padding(top = 10.dp))
                } else {
                    Text(
                        text = stringRes(Res.string.hidden_words_lists_hidden_by_list, muteSetTitle(hiddenBy.set.title)),
                        color = Color.Gray,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringRes(Res.string.hidden_words_lists_matched, hiddenBy.word),
                        color = Color.Gray,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )

                    // Wraps rather than clips on a reply several levels deep.
                    FlowRow(
                        modifier = Modifier.padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ShowAnywayButton(onClick)
                        FilledTonalButton(
                            onClick = { onViewList(hiddenBy.set) },
                            shape = ButtonBorder,
                            contentPadding = ButtonPadding,
                        ) {
                            Text(text = stringRes(Res.string.hidden_words_lists_view_list))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowAnywayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilledTonalButton(
        modifier = modifier,
        onClick = onClick,
        shape = ButtonBorder,
        contentPadding = ButtonPadding,
    ) {
        Text(text = stringRes(Res.string.show_anyway))
    }
}
