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
package com.vitorpamplona.amethyst.commons.ui.note.types.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetSubscriptionToggle
import com.vitorpamplona.amethyst.commons.muteSets.signerLauncher
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_by_curator
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_card_label
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_not_found
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_word_count_updated
import com.vitorpamplona.amethyst.commons.ui.components.UserAvatar
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets.MuteSetSubscribeButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets.muteSetTitle
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets.toastReadOnly
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size25dp
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * A mute set ([MuteSetEvent.KIND]) wherever its note is drawn: a quoted or opened `naddr`, or a
 * feed. Tapping the note opens the set (the note row routes it); Subscribe is one tap, and the
 * card of one of the account's own sets has no button, since tapping it opens the editor.
 */
@Composable
fun RenderMuteSet(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val noteEvent = baseNote.event as? MuteSetEvent ?: return
    val set = remember(noteEvent) { OwnedMuteSet.of(noteEvent) }
    // The account's own set has no button: the card opens its editor.
    val toggle =
        if (accountViewModel.isLoggedUser(noteEvent.pubKey)) {
            null
        } else {
            remember(set.address) { MuteSetSubscriptionToggle(accountViewModel.account, set.address, accountViewModel.signerLauncher()) }
        }

    MuteSetCard(
        set = set,
        curatorName = { observeUserNameByHex(noteEvent.pubKey, accountViewModel) },
        curatorPicture = { UserPicture(noteEvent.pubKey, Size25dp, accountViewModel = accountViewModel, nav = nav) },
        isSubscribed = toggle?.let { observeIsSubscribed(it, accountViewModel) },
        isSwitching = toggle?.isSwitching == true,
        canSign = accountViewModel.isWriteable(),
        onReadOnly = accountViewModel::toastReadOnly,
        onSubscribedChange = { subscribed -> toggle?.setSubscribed(subscribed) { baseNote.relayHintUrl() } },
    )
}

/** Whether the subscription list holds [toggle]'s set; recomposes only when that answer changes. */
@Composable
private fun observeIsSubscribed(
    toggle: MuteSetSubscriptionToggle,
    accountViewModel: AccountViewModel,
): Boolean {
    val subscriptions = accountViewModel.account.subscribedMuteSetsList.flow
    val isSubscribed by remember(toggle) { subscriptions.map(toggle::holds).distinctUntilChanged() }
        .collectAsStateWithLifecycle(toggle.holds(subscriptions.value))
    return isSubscribed
}

/**
 * The card, from plain data. It shows **no words**, so a spam list does not replay its links into
 * a feed. A null [set] has not loaded: the card says so and offers nothing. A null [isSubscribed]
 * draws no button. When [canSign] is false, the button calls [onReadOnly] instead.
 */
@Composable
fun MuteSetCard(
    set: OwnedMuteSet?,
    curatorName: @Composable () -> String,
    curatorPicture: @Composable () -> Unit,
    isSubscribed: Boolean?,
    isSwitching: Boolean,
    canSign: Boolean,
    onReadOnly: () -> Unit,
    onSubscribedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringRes(Res.string.hidden_words_lists_card_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )

        if (set == null) {
            Text(stringRes(Res.string.hidden_words_lists_not_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }

        Text(
            text = muteSetTitle(set.title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            curatorPicture()
            Text(
                text = stringRes(Res.string.hidden_words_lists_by_curator, curatorName()),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        set.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            val count = set.distinctWords.size
            Text(
                text = pluralStringRes(Res.plurals.hidden_words_lists_word_count_updated, count, count, timeAgo(set.createdAt, prefix = "")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (isSubscribed != null) {
                MuteSetSubscribeButton(
                    isSubscribed = isSubscribed,
                    isSwitching = isSwitching,
                    onSubscribedChange = { subscribed -> if (canSign) onSubscribedChange(subscribed) else onReadOnly() },
                )
            }
        }
    }
}

private const val PREVIEW_CURATOR = "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194"

private val previewSet =
    OwnedMuteSet(
        address = MuteSetEvent.createAddress(PREVIEW_CURATOR, "phishing"),
        title = "Phishing domains",
        description = "Domains used in wallet-drainer and fake airdrop posts. Checked daily.",
        words = listOf("nostr-rewards.example", "claim-airdrop.example", "wallet-verify.example"),
        createdAt = TimeUtils.now() - 3 * TimeUtils.ONE_HOUR,
    )

@Composable
private fun MuteSetCardPreview(
    set: OwnedMuteSet? = previewSet,
    isSubscribed: Boolean? = false,
) {
    ThemeComparisonColumn {
        MuteSetCard(
            set = set,
            curatorName = { "nostr.watch" },
            curatorPicture = { UserAvatar(userHex = PREVIEW_CURATOR, pictureUrl = null, size = Size25dp) },
            isSubscribed = isSubscribed,
            isSwitching = false,
            canSign = true,
            onReadOnly = {},
            onSubscribedChange = {},
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

@Preview
@Composable
fun MuteSetCardNotSubscribedPreview() {
    MuteSetCardPreview()
}

@Preview
@Composable
fun MuteSetCardSubscribedPreview() {
    MuteSetCardPreview(isSubscribed = true)
}

@Preview
@Composable
fun MuteSetCardNotLoadedPreview() {
    MuteSetCardPreview(set = null, isSubscribed = null)
}

@Preview
@Composable
fun MuteSetCardOwnListPreview() {
    MuteSetCardPreview(isSubscribed = null)
}
