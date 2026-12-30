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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.BooleanType
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.audience_send_privately
import com.vitorpamplona.amethyst.commons.resources.post
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.creators.emojiSuggestions.WatchAndLoadMyEmojiList
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.InlineComposerActions
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.InlineComposerFrame
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geohash.InlineGeohashComposer
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.hashtag.InlineHashtagComposer
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Home's inline composer writes what its floating button would ([HomeScreenFloatingButton]): a
 * comment to the place for Around Me and a geohash feed, a comment to the topic for a hashtag
 * feed, a note for every other feed. Around Me without a location has none, as it has no button.
 */
@Composable
fun HomeInlineComposer(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val list by accountViewModel.account.settings.defaultHomeFollowList
        .collectAsStateWithLifecycle()

    when (val filter = list) {
        TopFilter.AroundMe -> {
            val location by LocalAppServices.current.deviceLocation.geohashStateFlow
                .collectAsStateWithLifecycle()
            (location as? LocationResult.Success)?.let {
                InlineGeohashComposer(it.geoHash.toString(), accountViewModel, nav)
            }
        }

        is TopFilter.Geohash -> {
            InlineGeohashComposer(filter.tag, accountViewModel, nav)
        }

        is TopFilter.Hashtag -> {
            InlineHashtagComposer(filter.tag, accountViewModel, nav)
        }

        else -> {
            InlineNoteComposer(accountViewModel, nav)
        }
    }
}

/**
 * The note composer as the first item of a feed, where a wide window has the room for it: the
 * full composer's body ([NewPostScreenBody]: text, media, polls, option cards, suggestions and
 * tools), as tall as what is written, with Post at the end of the tools. A sent post clears it for
 * the next one. Expand moves what is written, files and options included, to the full composer
 * through its draft. What is typed is saved as a draft as it is typed, as there.
 *
 * [key] keeps each feed's composer apart, and apart from a full composer sharing the store.
 */
@Composable
fun InlineNoteComposer(
    accountViewModel: AccountViewModel,
    nav: INav,
    key: String = "homeInlineComposer",
) {
    val postViewModel: ShortNotePostViewModel = rememberViewModel(key = key) { ShortNotePostViewModel() }
    remember(postViewModel, accountViewModel) { postViewModel.init(accountViewModel) }
    LaunchedEffect(postViewModel) { postViewModel.applySignature() }

    val proposeAiImprovements by accountViewModel.settings.uiSettingsFlow.automaticallyProposeAiImprovements
        .collectAsStateWithLifecycle()
    LaunchedEffect(proposeAiImprovements) {
        if (proposeAiImprovements == BooleanType.ALWAYS) postViewModel.initWritingAssistant()
    }

    WatchAndLoadMyEmojiList(accountViewModel)
    StrippingFailureDialog(postViewModel.strippingFailureConfirmation)

    val focusManager = LocalFocusManager.current
    val onPost: () -> Unit = {
        // Checked again here: a poll's closing time can pass while Post still shows enabled.
        if (postViewModel.canPost() && postViewModel.tryStartPosting()) {
            val generation = postViewModel.postingGeneration
            focusManager.clearFocus()
            // The account's scope, so leaving the feed doesn't cancel a post on its way.
            accountViewModel
                .launchSigner {
                    // Sent: the composer is cleared (sendPostSync), ready for the next post.
                    postViewModel.sendPostSync(onSent = { postViewModel.applySignature() })
                }.invokeOnCompletion { postViewModel.postingJobFinished(generation) }
        }
    }
    val onExpand: () -> Unit = {
        if (!postViewModel.isPosting) {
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
                            postViewModel.applySignature()
                            nav.nav(Route.NewShortNote(draft = draft))
                        }

                        // Without a draft only the text can move: files stay here rather than be dropped.
                        hasFiles -> {
                            nav.nav(Route.NewShortNote(message = text))
                        }

                        else -> {
                            postViewModel.cancel()
                            postViewModel.applySignature()
                            nav.nav(Route.NewShortNote(message = text.ifBlank { null }))
                        }
                    }
                }
            }
        }
    }

    InlineComposerFrame(isPosting = postViewModel.isPosting, canPost = postViewModel::canPost, onPost = onPost) {
        NewPostScreenBody(
            postViewModel = postViewModel,
            accountViewModel = accountViewModel,
            nav = nav,
            inline = true,
            trailing = {
                InlineComposerActions(
                    isPosting = postViewModel.isPosting,
                    canPost = postViewModel.canPost(),
                    onExpand = onExpand,
                    onPost = onPost,
                    postLabel = if (postViewModel.wantsPrivateNote) Res.string.audience_send_privately else Res.string.post,
                )
            },
        )
    }
}
