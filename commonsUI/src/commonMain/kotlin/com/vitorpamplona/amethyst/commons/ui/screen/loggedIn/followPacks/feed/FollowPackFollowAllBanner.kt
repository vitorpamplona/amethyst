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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.followPacks.feed

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.followPacks.membersToFollow
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.follow_pack_banner_button
import com.vitorpamplona.amethyst.commons.resources.follow_pack_banner_progress
import com.vitorpamplona.amethyst.commons.resources.follow_pack_banner_title
import com.vitorpamplona.amethyst.commons.resources.follow_pack_confirm_button
import com.vitorpamplona.amethyst.commons.resources.follow_pack_confirm_text
import com.vitorpamplona.amethyst.commons.resources.follow_pack_confirm_title
import com.vitorpamplona.amethyst.commons.ui.components.visual.AvatarStack
import com.vitorpamplona.amethyst.commons.ui.note.BaseUserPicture
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent

/**
 * "Follow this pack": pinned over a pack's members, offering to follow everyone in it the account
 * doesn't follow yet, in one kind 3 update. It cannot be dismissed: it leaves once the whole pack is
 * followed, and a read-only account never sees it. A confirmation dialog sits in between, since the
 * button changes the follow list by dozens of entries at once.
 *
 */
@Composable
fun FollowPackFollowAllBanner(
    membersToFollow: List<HexKey>,
    memberCount: Int,
    accountViewModel: AccountViewModel,
) {
    var confirm by remember { mutableStateOf(false) }
    var signing by remember { mutableStateOf(false) }

    FollowPackBannerCard(
        membersToFollow = membersToFollow,
        accountViewModel = accountViewModel,
        followed = memberCount - membersToFollow.size,
        total = memberCount,
        enabled = !signing,
        onFollow = { confirm = true },
    )

    if (confirm) {
        FollowPackConfirmDialog(
            count = membersToFollow.size,
            onDismiss = { confirm = false },
            onConfirm = {
                confirm = false
                signing = true
                accountViewModel
                    .follow(membersToFollow.map { LocalCache.getOrCreateUser(it) })
                    .invokeOnCompletion { signing = false }
            },
        )
    }
}

@Immutable
class PackMembersToFollow(
    /** The members the account doesn't follow yet, in pack order. Empty when there is nothing to offer. */
    val toFollow: List<HexKey>,
    /** How many members the pack lists, 0 until it is loaded. */
    val memberCount: Int,
)

/**
 * What "follow this pack" would add for [baseNote]: empty when there is nothing to offer, i.e. the
 * pack isn't loaded, the account is read-only, or the whole pack is followed already.
 */
@Composable
fun rememberPackMembersToFollow(
    baseNote: AddressableNote,
    accountViewModel: AccountViewModel,
): PackMembersToFollow {
    if (!accountViewModel.isWriteable()) return PackMembersToFollow(emptyList(), 0)

    val noteEvent by observeNoteEvent<StarterPackEvent>(baseNote, accountViewModel)
    val pack = noteEvent ?: return PackMembersToFollow(emptyList(), 0)

    val follows by accountViewModel.account.kind3FollowList.flow
        .collectAsStateWithLifecycle()
    val self = accountViewModel.account.signer.pubKey
    return remember(pack, follows, self) {
        PackMembersToFollow(membersToFollow(pack.followIds(), follows.authors, self), pack.followIdSet().size)
    }
}

@Composable
private fun FollowPackBannerCard(
    membersToFollow: List<HexKey>,
    accountViewModel: AccountViewModel,
    followed: Int,
    total: Int,
    enabled: Boolean,
    onFollow: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = stringRes(Res.string.follow_pack_banner_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AvatarStack(
                        items = membersToFollow,
                        total = membersToFollow.size,
                        size = 28.dp,
                        max = 6,
                        ring = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) { hex ->
                        BaseUserPicture(baseUserHex = hex, size = 28.dp, accountViewModel = accountViewModel)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = pluralStringRes(Res.plurals.follow_pack_banner_progress, total, followed, total),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.padding(top = 8.dp))
                Button(
                    onClick = onFollow,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            symbol = MaterialSymbols.GroupAdd,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringRes(Res.string.follow_pack_banner_button, total - followed))
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowPackConfirmDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                symbol = MaterialSymbols.GroupAdd,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(text = pluralStringRes(Res.plurals.follow_pack_confirm_title, count, count)) },
        text = { Text(text = stringRes(Res.string.follow_pack_confirm_text)) },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text(text = stringRes(Res.string.follow_pack_confirm_button, count)) }
        },
    )
}
