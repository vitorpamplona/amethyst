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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetDetail
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetDetailViewModel
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator_updated
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_not_found
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_subscribe_explainer
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_subscribed_hiding
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_subscribed_hiding_entries
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_subscribed_over_limit
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_too_long
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_word_count
import com.vitorpamplona.amethyst.commons.ui.components.EmptyState
import com.vitorpamplona.amethyst.commons.ui.components.UserAvatar
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.Size25dp
import com.vitorpamplona.amethyst.commons.ui.theme.StdPadding
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The detail of the mute set at [pubKeyHex] and [dTag]: who curates it, Subscribe or Unsubscribe,
 * and its words, read-only. One of the account's own sets opens in the editor instead, so a card
 * or link to it never shows a Subscribe it does not need.
 */
@Composable
fun MuteSetViewScreen(
    pubKeyHex: HexKey,
    dTag: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (accountViewModel.isLoggedUser(pubKeyHex)) {
        MuteSetEditorScreen(dTag, accountViewModel, nav)
        return
    }

    val viewModel: MuteSetDetailViewModel = rememberViewModel { MuteSetDetailViewModel(accountViewModel, pubKeyHex, dTag) }
    val note by viewModel.note.collectAsStateWithLifecycle()
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val title = muteSetTitle(detail?.set?.title)

    // A set the account does not subscribe to is not kept current by the account: ask relays for
    // it while the screen is open, as a quoted note is.
    EventFinderFilterAssemblerSubscription(note)

    MuteSetDetailView(
        detail = detail,
        curatorName = { observeUserNameByHex(pubKeyHex, accountViewModel) },
        curatorPicture = { UserPicture(pubKeyHex, Size25dp, accountViewModel = accountViewModel, nav = nav) },
        isSwitching = viewModel.isSwitching,
        canSign = accountViewModel.isWriteable(),
        onReadOnly = accountViewModel::toastReadOnly,
        onSubscribedChange = viewModel::setSubscribed,
        share = rememberMuteSetShareActions(note, title, nav),
        nav = nav,
        userLabel = { MuteSetUserLabel(it, accountViewModel, nav) },
    )
}

/**
 * The detail screen, from plain data. A null [detail] is a set that has not loaded, or that its
 * curator deleted: the screen says so, and leaves out Subscribe and [share]. When [canSign] is
 * false, Subscribe and Unsubscribe call [onReadOnly] instead.
 */
@Composable
fun MuteSetDetailView(
    detail: MuteSetDetail?,
    curatorName: @Composable () -> String,
    curatorPicture: @Composable () -> Unit,
    isSwitching: Boolean,
    canSign: Boolean,
    onReadOnly: () -> Unit,
    onSubscribedChange: (Boolean) -> Unit,
    share: MuteSetShareActions,
    nav: INav,
    userLabel: @Composable (HexKey) -> Unit = { Text(it, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
) {
    Scaffold(
        topBar = {
            TopBarWithBackButton(
                caption = muteSetTitle(detail?.set?.title),
                nav = nav,
                actions = {
                    if (detail != null) {
                        MuteSetShareButton(share)
                        MuteSetOverflowMenu { close -> MuteSetShareMenuItems(share, close) }
                    }
                },
            )
        },
    ) { padding ->
        if (detail == null) {
            EmptyState(title = stringRes(Res.string.hidden_words_lists_not_found), modifier = Modifier.padding(padding))
        } else {
            val words = detail.set.distinctWords
            LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
                item(key = "header") {
                    MuteSetDetailHeader(
                        detail = detail,
                        curatorName = curatorName(),
                        curatorPicture = curatorPicture,
                        isSwitching = isSwitching,
                        onSubscribedChange = { subscribed -> if (canSign) onSubscribedChange(subscribed) else onReadOnly() },
                    )
                    HorizontalDivider(thickness = DividerThickness)
                }
                item(key = "word-count") {
                    SectionHeader(pluralStringRes(Res.plurals.hidden_words_lists_word_count, words.size, words.size))
                }
                items(words, key = { "word:$it" }) { word ->
                    Text(word, modifier = Modifier.fillMaxWidth().then(StdPadding))
                    HorizontalDivider(thickness = DividerThickness)
                }
                muteSetEntries(detail.set.entries, userLabel)
            }
        }
    }
}

@Composable
private fun MuteSetDetailHeader(
    detail: MuteSetDetail,
    curatorName: String,
    curatorPicture: @Composable () -> Unit,
    isSwitching: Boolean,
    onSubscribedChange: (Boolean) -> Unit,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            curatorPicture()
            Text(
                text = stringRes(Res.string.hidden_words_lists_by_curator_updated, curatorName, timeAgo(detail.set.createdAt, prefix = "")),
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        detail.set.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = secondary)
        }

        MuteSetSubscribeButton(
            isSubscribed = detail.isSubscribed,
            isSwitching = isSwitching,
            onSubscribedChange = onSubscribedChange,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = stringRes(Res.string.hidden_words_lists_subscribe_explainer, curatorName),
            style = MaterialTheme.typography.bodySmall,
            color = secondary,
        )

        if (detail.isSubscribed) {
            if (detail.isOverLimit) {
                Text(stringRes(Res.string.hidden_words_lists_subscribed_over_limit), color = MaterialTheme.colorScheme.error)
            } else {
                val others = detail.set.entries.size
                val count = detail.wordsThatApply + others
                Text(
                    pluralStringRes(if (others == 0) Res.plurals.hidden_words_lists_subscribed_hiding else Res.plurals.hidden_words_lists_subscribed_hiding_entries, count, count),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (detail.isTooLong) {
            Text(
                text = pluralStringRes(Res.plurals.hidden_words_lists_too_long, detail.wordsThatApply, formatGrouped(detail.wordsThatApply.toLong())),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private const val PREVIEW_CURATOR = "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194"

private fun previewDetail(
    words: List<String> = listOf("nostr-rewards.example", "claim-airdrop.example", "wallet-verify.example"),
    isSubscribed: Boolean = false,
    isOverLimit: Boolean = false,
): MuteSetDetail {
    val set =
        OwnedMuteSet(
            address = MuteSetEvent.createAddress(PREVIEW_CURATOR, "phishing"),
            title = "Phishing domains",
            description = "Domains used in wallet-drainer posts.",
            words = words,
            createdAt = TimeUtils.now() - 3 * TimeUtils.ONE_HOUR,
        )
    return MuteSetDetail(set, isSubscribed, isOverLimit)
}

@Composable
private fun MuteSetDetailPreview(detail: MuteSetDetail?) {
    ThemeComparisonColumn {
        MuteSetDetailView(
            detail = detail,
            curatorName = { "hwl curator" },
            curatorPicture = { UserAvatar(userHex = PREVIEW_CURATOR, pictureUrl = null, size = Size25dp) },
            isSwitching = false,
            canSign = true,
            onReadOnly = {},
            onSubscribedChange = {},
            share = MuteSetShareActions({}, {}, {}),
            nav = EmptyNav(),
        )
    }
}

@Preview
@Composable
fun MuteSetDetailNotSubscribedPreview() {
    MuteSetDetailPreview(previewDetail())
}

@Preview
@Composable
fun MuteSetDetailSubscribedPreview() {
    MuteSetDetailPreview(previewDetail(isSubscribed = true))
}

@Preview
@Composable
fun MuteSetDetailOverLimitPreview() {
    MuteSetDetailPreview(previewDetail(isSubscribed = true, isOverLimit = true))
}

@Preview
@Composable
fun MuteSetDetailTooLongPreview() {
    MuteSetDetailPreview(previewDetail(words = List(MuteSetWordRules.MAX_WORDS_PER_SET + 200) { "spam-word-$it.example" }, isSubscribed = true))
}

@Preview
@Composable
fun MuteSetDetailNotLoadedPreview() {
    MuteSetDetailPreview(null)
}
