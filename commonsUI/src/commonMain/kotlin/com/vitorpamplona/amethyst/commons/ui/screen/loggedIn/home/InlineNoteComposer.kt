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
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geohash.rememberInlineGeohashComposer
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.hashtag.rememberInlineHashtagComposer
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

// Home keeps one comment composer for every topic and place it is pointed at, as its feed changes.
private const val HOME_COMMENT_COMPOSER = "homeInlineCommentComposer"

/**
 * Home's inline composer writes what its floating button would ([HomeScreenFloatingButton]): a
 * comment to the place for Around Me and a geohash feed, a comment to the topic for a hashtag
 * feed, a note for every other feed. Null for Around Me without a location, as it has no button.
 * A new place or topic keeps what is written and points it there.
 */
@Composable
fun rememberHomeInlineComposer(
    accountViewModel: AccountViewModel,
    nav: INav,
): (@Composable () -> Unit)? {
    val list by accountViewModel.account.settings.defaultHomeFollowList
        .collectAsStateWithLifecycle()

    return when (val filter = list) {
        TopFilter.AroundMe -> {
            val location by LocalAppServices.current.deviceLocation.geohashStateFlow
                .collectAsStateWithLifecycle()
            (location as? LocationResult.Success)?.let {
                rememberInlineGeohashComposer(it.geoHash.toString(), accountViewModel, nav, key = HOME_COMMENT_COMPOSER)
            }
        }

        is TopFilter.Geohash -> {
            rememberInlineGeohashComposer(filter.tag, accountViewModel, nav, key = HOME_COMMENT_COMPOSER)
        }

        is TopFilter.Hashtag -> {
            rememberInlineHashtagComposer(filter.tag, accountViewModel, nav, key = HOME_COMMENT_COMPOSER)
        }

        else -> {
            rememberInlineNoteComposer(accountViewModel, nav)
        }
    }
}

/**
 * The note composer for the top of a feed, where a wide window has the room for it: the full
 * composer's body ([NewPostScreenBody]: text, media, polls, option cards, suggestions and tools),
 * as tall as what is written, with Post at the end of the tools. A sent post clears it for the
 * next one. Expand moves what is written, options included, to the full composer through its
 * draft. What is typed is saved as a draft as it is typed, as there.
 *
 * Called by the screen, outside its feed: the view model and its dialogs stay put while the item
 * the returned composable draws in scrolls away, changes state or page. [key] keeps each feed's
 * composer apart, and apart from a full composer sharing the store.
 */
@Composable
fun rememberInlineNoteComposer(
    accountViewModel: AccountViewModel,
    nav: INav,
    key: String = "homeInlineComposer",
    relay: NormalizedRelayUrl? = null,
): @Composable () -> Unit {
    val postViewModel: ShortNotePostViewModel = rememberViewModel(key = key) { ShortNotePostViewModel() }
    remember(postViewModel, accountViewModel) { postViewModel.init(accountViewModel) }
    LaunchedEffect(postViewModel, relay) { postViewModel.setRelayTarget(relay?.url) }
    // Once per composer: a signature the user took out stays out when the feed comes back.
    LaunchedEffect(postViewModel) {
        if (postViewModel.inline.setUpFor == null) {
            postViewModel.applySignature()
            postViewModel.inline.setUpFor = Unit
        }
    }

    WatchAndLoadMyEmojiList(accountViewModel)
    StrippingFailureDialog(postViewModel.strippingFailureConfirmation)

    return remember(postViewModel, accountViewModel, nav) {
        { InlineNoteComposer(postViewModel, accountViewModel, nav) }
    }
}

@Composable
private fun InlineNoteComposer(
    postViewModel: ShortNotePostViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val session = postViewModel.inline
    val isBusy = postViewModel.isPosting || session.isExpanding
    // A draft carries no local file, so what is attached can't move to the full composer.
    val hasLocalFiles = postViewModel.media.inOrder().isNotEmpty() || postViewModel.voiceRecording != null

    val focusManager = LocalFocusManager.current
    val onPost: () -> Unit = {
        // Checked again here: a poll's closing time can pass while Post still shows enabled.
        if (!session.isExpanding && postViewModel.canPost() && postViewModel.tryStartPosting()) {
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
        if (!postViewModel.isPosting && !hasLocalFiles && session.tryStartExpanding()) {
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
                        postViewModel.applySignature()
                        val route =
                            if (draft != null && text.isNotBlank()) {
                                Route.NewShortNote(draft = draft, relay = postViewModel.relayTarget?.relay?.url, relayOnly = postViewModel.relayTarget?.exclusive)
                            } else {
                                Route.NewShortNote(message = text.ifBlank { null }, relay = postViewModel.relayTarget?.relay?.url, relayOnly = postViewModel.relayTarget?.exclusive)
                            }
                        nav.nav(route)
                    }
                }.invokeOnCompletion { session.expandingFinished() }
        }
    }

    InlineComposerFrame(
        isBusy = isBusy,
        canPost = postViewModel::canPost,
        onPost = onPost,
        // The writing assistant starts with the writing, not with the feed.
        onFocused = {
            val ai = accountViewModel.settings.uiSettingsFlow.automaticallyProposeAiImprovements.value
            if (ai == BooleanType.ALWAYS) postViewModel.initWritingAssistant()
        },
    ) {
        NewPostScreenBody(
            postViewModel = postViewModel,
            accountViewModel = accountViewModel,
            nav = nav,
            inline = true,
            trailing = {
                InlineComposerActions(
                    isPosting = postViewModel.isPosting,
                    isBusy = isBusy,
                    canPost = postViewModel.canPost(),
                    canExpand = !hasLocalFiles,
                    onExpand = onExpand,
                    onPost = onPost,
                    postLabel = if (postViewModel.wantsPrivateNote) Res.string.audience_send_privately else Res.string.post,
                )
            },
        )
    }
}
