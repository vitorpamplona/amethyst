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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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

/**
 * A comment composer (NIP-22) as the first item of the feed it posts to: a hashtag, a place, a
 * link or a community. The same body as the full comment composer ([GenericCommentPostBody]), as
 * tall as what is written, with Post at the end of the tools; a sent comment clears it for the
 * next. Expand moves what is written to the full composer, through its draft when one was saved.
 *
 * [scopeTo] points a fresh composer at what the feed is about (`newPostFor`, or `reply` for a
 * community); it runs again after each post, which clears the composer. [fullComposer] is the
 * route of the full composer for the same place, given the text or the draft to open.
 * [key] keeps each feed's composer apart.
 */
@Composable
fun InlineCommentComposer(
    key: String,
    accountViewModel: AccountViewModel,
    nav: INav,
    scopeTo: (CommentPostViewModel) -> Unit,
    fullComposer: (message: String?, draft: HexKey?) -> Route,
) {
    val postViewModel: CommentPostViewModel = rememberViewModel(key = key) { CommentPostViewModel() }
    remember(postViewModel, accountViewModel) { postViewModel.init(accountViewModel) }

    val scope by rememberUpdatedState(scopeTo)
    // Once per composer: the item leaves the feed's composition as it scrolls away, and
    // pointing it again (a community's reply) would reset the audience picked since.
    LaunchedEffect(postViewModel) {
        if (postViewModel.externalIdentity == null && postViewModel.replyingTo == null) scope(postViewModel)
        postViewModel.applySignature()
    }

    WatchAndLoadMyEmojiList(accountViewModel)
    StrippingFailureDialog(postViewModel.strippingFailureConfirmation)

    // Held here, not in the view model: one press of Post is one comment, and a second press
    // while the first is on its way would send the same text twice.
    var isPosting by remember(postViewModel) { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val onPost: () -> Unit = {
        if (!isPosting && postViewModel.canPost()) {
            isPosting = true
            focusManager.clearFocus()
            // The account's scope, so leaving the feed doesn't cancel a comment on its way. The end
            // clears isPosting from whichever thread finishes it: it is snapshot state.
            accountViewModel
                .launchSigner {
                    // Sent, the composer was cleared (scope included): point it back at the feed.
                    if (postViewModel.sendPostSync()) {
                        onUiThread {
                            scope(postViewModel)
                            postViewModel.applySignature()
                        }
                    }
                }.invokeOnCompletion { isPosting = false }
        }
    }
    val onExpand: () -> Unit = {
        if (!isPosting) {
            accountViewModel.launchSigner {
                // Saved first, so the full composer opens the draft with everything in it.
                postViewModel.sendDraftSync()
                // Only a draft that was signed and stored opens there (a read-only account signs none).
                val draft = postViewModel.draftNote?.takeIf { it.event != null }?.idHex
                onUiThread {
                    val text = postViewModel.message.text.toString()
                    val hasFiles = postViewModel.media.inOrder().isNotEmpty()
                    when {
                        draft != null && (text.isNotBlank() || hasFiles) -> {
                            // A fresh draft here: the full composer now owns that one.
                            postViewModel.cancel()
                            scope(postViewModel)
                            postViewModel.applySignature()
                            nav.nav(fullComposer(null, draft))
                        }

                        // Without a draft only the text can move: files stay here rather than be dropped.
                        hasFiles -> {
                            nav.nav(fullComposer(text, null))
                        }

                        else -> {
                            postViewModel.cancel()
                            scope(postViewModel)
                            postViewModel.applySignature()
                            nav.nav(fullComposer(text.ifBlank { null }, null))
                        }
                    }
                }
            }
        }
    }

    InlineComposerFrame(isPosting = isPosting, canPost = postViewModel::canPost, onPost = onPost) {
        GenericCommentPostBody(
            postViewModel = postViewModel,
            accountViewModel = accountViewModel,
            nav = nav,
            inline = true,
            trailing = {
                InlineComposerActions(
                    isPosting = isPosting,
                    canPost = postViewModel.canPost(),
                    onExpand = onExpand,
                    onPost = onPost,
                )
            },
        )
    }
}
