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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.RepeatedPost
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.toImmutableListOfLists
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.observeAccountIsBlockingUser
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_view_list
import com.vitorpamplona.amethyst.commons.resources.spam_flagged_explainer
import com.vitorpamplona.amethyst.commons.resources.spam_flagged_title
import com.vitorpamplona.amethyst.commons.resources.spam_repeated_times
import com.vitorpamplona.amethyst.commons.resources.unblock_user
import com.vitorpamplona.amethyst.commons.resources.user_is_blocked_hidden
import com.vitorpamplona.amethyst.commons.ui.components.TranslatableRichTextViewer
import com.vitorpamplona.amethyst.commons.ui.feeds.UserBlockedFeed
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets.muteSetTitle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/**
 * What a hidden user's profile shows instead of their notes: the posts that got them flagged when
 * the spam filter hid them, or just that they are blocked when the account did.
 */
@Composable
fun HiddenUserFeed(
    user: User,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val isBlocking by observeAccountIsBlockingUser(accountViewModel.account, user)
    if (!isBlocking) {
        UserHiddenByListFeed(user, accountViewModel, nav)
        return
    }

    val repeated by observeRepeatedPosts(user, accountViewModel)

    if (repeated.isEmpty()) {
        UserBlockedFeed { accountViewModel.show(user) }
    } else {
        SpamFlaggedFeed(repeated, onUnblock = { accountViewModel.show(user) }) { post ->
            val background = MaterialTheme.colorScheme.surfaceContainer
            TranslatableRichTextViewer(
                content = post.sample.content,
                // A flagged stranger's links stay links: opening this page must not load their media.
                canPreview = false,
                quotesLeft = 0,
                modifier = Modifier.fillMaxWidth(),
                tags = remember(post.sample.id) { post.sample.tags.toImmutableListOfLists() },
                backgroundColor = remember(background) { mutableStateOf(background) },
                id = post.sample.id,
                authorPubKey = post.sample.pubKey,
                accountViewModel = accountViewModel,
                nav = nav,
            )
        }
    }
}

/** Someone only subscribed mute sets hide: there is no block to undo, so it leads to the first set that names them. */
@Composable
private fun UserHiddenByListFeed(
    user: User,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val sets by accountViewModel.account.subscribedMuteSets.flow
        .collectAsStateWithLifecycle()
    val set = remember(sets, user) { sets.firstOrNull { user.pubkeyHex in it.appliedEntries.users } }

    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Text(stringRes(Res.string.user_is_blocked_hidden))
        set?.let {
            Text(muteSetTitle(it.title), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            OutlinedButton(onClick = { nav.nav(Route.MuteSetView(it.curator, it.address.dTag)) }) {
                Text(stringRes(Res.string.hidden_words_lists_view_list))
            }
        }
    }
}

@Composable
private fun observeRepeatedPosts(
    user: User,
    accountViewModel: AccountViewModel,
) = remember(user, accountViewModel) {
    combine(accountViewModel.account.hiddenUsers.flow, LocalCache.antiSpam.flowSpam) { hidden, spam ->
        if (user.pubkeyHex in hidden.spammers) spam.cache.repeatedPosts(user.pubkeyHex) else emptyList()
    }.distinctUntilChanged().flowOn(Dispatchers.Default)
}.collectAsStateWithLifecycle(emptyList())

/** Why the spam filter hid a user, the [posts] they repeated, and the way to undo it. */
@Composable
fun SpamFlaggedFeed(
    posts: List<RepeatedPost>,
    onUnblock: () -> Unit,
    modifier: Modifier = Modifier,
    postContent: @Composable (RepeatedPost) -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "why", contentType = "why") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringRes(Res.string.spam_flagged_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringRes(Res.string.spam_flagged_explainer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(onClick = onUnblock) { Text(text = stringRes(Res.string.unblock_user)) }
            }
        }
        items(posts, key = { it.sample.id }, contentType = { "post" }) { post ->
            RepeatedPostCard(post, postContent)
        }
    }
}

@Composable
private fun RepeatedPostCard(
    post: RepeatedPost,
    postContent: @Composable (RepeatedPost) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = pluralStringRes(Res.plurals.spam_repeated_times, post.postedAt.size, post.postedAt.size),
                style = MaterialTheme.typography.labelLarge,
            )
            postContent(post)
            Column {
                post.postedAt.forEach {
                    Text(
                        text = dateAndTimeOfDay(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
