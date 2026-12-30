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
package com.vitorpamplona.amethyst.commons.ui.note.nip22Comments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalFocusManager
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.creators.emojiSuggestions.WatchAndLoadMyEmojiList
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.InlineComposerActions
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.InlineComposerFrame
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * A comment composer (NIP-22) for the top of the feed it posts to: a hashtag, a place, a link or
 * a community. The same body as the full comment composer ([GenericCommentPostBody]), as tall as
 * what is written, with Post at the end of the tools; a sent comment clears it for the next.
 * Expand moves what is written to the full composer, through its draft when one was saved.
 *
 * [scopeTo] points the composer at what the feed is about (`newPostFor`, or `reply` for a
 * community). It runs when [scopeKey] is new to this composer, keeping what is written, and again
 * whenever a post or an Expand has cleared it. [fullComposer] is the route of the full composer
 * for the same place, given the text or the draft to open. [key] keeps each feed's composer apart.
 *
 * Called by the screen, outside its feed: the view model and its dialogs stay put while the item
 * the returned composable draws in scrolls away, changes state or page.
 */
@Composable
fun rememberInlineCommentComposer(
    key: String,
    scopeKey: Any,
    accountViewModel: AccountViewModel,
    nav: INav,
    scopeTo: (CommentPostViewModel) -> Unit,
    fullComposer: (message: String?, draft: HexKey?) -> Route,
): @Composable () -> Unit {
    val postViewModel: CommentPostViewModel = rememberViewModel(key = key) { CommentPostViewModel() }
    remember(postViewModel, accountViewModel) { postViewModel.init(accountViewModel) }

    val scope by rememberUpdatedState(scopeTo)
    val full by rememberUpdatedState(fullComposer)

    // Pointing it again for the same feed would reset the audience picked since (a community's
    // reply), and signing it twice would bring back a signature the user took out.
    LaunchedEffect(postViewModel, scopeKey) {
        val first = postViewModel.inline.setUpFor == null
        if (postViewModel.inline.setUpFor != scopeKey) {
            scope(postViewModel)
            postViewModel.inline.setUpFor = scopeKey
        }
        if (first) postViewModel.applySignature()
    }

    WatchAndLoadMyEmojiList(accountViewModel)
    StrippingFailureDialog(postViewModel.strippingFailureConfirmation)

    return remember(postViewModel, accountViewModel, nav) {
        {
            InlineCommentComposer(
                postViewModel = postViewModel,
                accountViewModel = accountViewModel,
                nav = nav,
                rescope = { scope(postViewModel) },
                fullComposer = { message, draft -> full(message, draft) },
            )
        }
    }
}

@Composable
private fun InlineCommentComposer(
    postViewModel: CommentPostViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
    rescope: () -> Unit,
    fullComposer: (message: String?, draft: HexKey?) -> Route,
) {
    val session = postViewModel.inline
    // A draft carries no local file, so what is attached can't move to the full composer.
    val hasLocalFiles = postViewModel.media.inOrder().isNotEmpty()

    val focusManager = LocalFocusManager.current
    val onPost: () -> Unit = {
        if (!session.isBusy && postViewModel.canPost()) {
            val press = session.tryStartPosting()
            if (press != null) {
                focusManager.clearFocus()
                // The account's scope, so leaving the feed doesn't cancel a comment on its way.
                accountViewModel
                    .launchSigner {
                        try {
                            // Sent, the composer was cleared, scope included: point it back at the feed.
                            if (postViewModel.sendPostSync()) {
                                onUiThread {
                                    rescope()
                                    postViewModel.applySignature()
                                }
                            }
                        } finally {
                            // Cleared and then failed: still pointed at the feed for the next try.
                            withContext(NonCancellable) {
                                onUiThread {
                                    if (postViewModel.externalIdentity == null && postViewModel.replyingTo == null) rescope()
                                }
                            }
                        }
                    }.invokeOnCompletion { session.postingFinished(press) }
            }
        }
    }
    val onExpand: () -> Unit = {
        if (!hasLocalFiles && session.tryStartExpanding()) {
            accountViewModel
                .launchSigner {
                    // Saved first, so the full composer opens the draft with everything in it.
                    postViewModel.sendDraftSync()
                    // Only a draft that was signed and stored opens there (a read-only account signs none).
                    val draft = postViewModel.draftNote?.takeIf { it.event != null }?.idHex
                    onUiThread {
                        val text = postViewModel.message.text.toString()
                        // A fresh draft here: the full composer now owns that one, or the text.
                        postViewModel.cancel()
                        rescope()
                        postViewModel.applySignature()
                        val route =
                            if (draft != null && text.isNotBlank()) {
                                fullComposer(null, draft)
                            } else {
                                fullComposer(text.ifBlank { null }, null)
                            }
                        nav.nav(route)
                    }
                }.invokeOnCompletion { session.expandingFinished() }
        }
    }

    InlineComposerFrame(isBusy = session.isBusy, canPost = postViewModel::canPost, onPost = onPost) {
        GenericCommentPostBody(
            postViewModel = postViewModel,
            accountViewModel = accountViewModel,
            nav = nav,
            inline = true,
            trailing = {
                InlineComposerActions(
                    isPosting = session.isPosting,
                    isBusy = session.isBusy,
                    canPost = postViewModel.canPost(),
                    canExpand = !hasLocalFiles,
                    onExpand = onExpand,
                    onPost = onPost,
                )
            },
        )
    }
}
