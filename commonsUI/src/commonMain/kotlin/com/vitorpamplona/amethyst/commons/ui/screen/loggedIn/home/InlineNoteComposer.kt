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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.BooleanType
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.audience_send_privately
import com.vitorpamplona.amethyst.commons.resources.expand
import com.vitorpamplona.amethyst.commons.resources.post
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.blockInteractions
import com.vitorpamplona.amethyst.commons.ui.components.refuseFocus
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.submitOnCtrlEnter
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.creators.emojiSuggestions.WatchAndLoadMyEmojiList
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.LocalComposerOptionsInSheet
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Whether Home writes its posts in the [InlineNoteComposer] at the top of the feed instead of
 * with a floating New Post button: true beside the docked sidebar (the shell's wide tier).
 */
val LocalHomeInlineComposer = staticCompositionLocalOf { false }

/**
 * The note composer as the first item of Home's feed, where a wide window has the room for it:
 * the full composer's body ([NewPostScreenBody]: text, media, polls, option cards, suggestions and
 * tools), as tall as what is written, with Post at the end of the tools. A sent post clears it for
 * the next one. Expand moves what is written, files and options included, to the full composer
 * through its draft. What is typed is saved as a draft as it is typed, as there.
 */
@Composable
fun InlineNoteComposer(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    // Keyed apart from a full composer that could share this store.
    val postViewModel: ShortNotePostViewModel = rememberViewModel(key = "homeInlineComposer") { ShortNotePostViewModel() }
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
            // The account's scope, so leaving Home doesn't cancel a post on its way.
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

    Column(Modifier.fillMaxWidth().submitOnCtrlEnter(isActive = postViewModel::canPost, onSubmit = onPost)) {
        // Read-only while posting: what is shown is what is being sent.
        Box(Modifier.padding(top = 4.dp).then(if (postViewModel.isPosting) Modifier.blockInteractions().refuseFocus() else Modifier)) {
            // The options stay behind their button: the feed's composer keeps to one short row of tools.
            CompositionLocalProvider(LocalComposerOptionsInSheet provides true) {
                NewPostScreenBody(
                    postViewModel = postViewModel,
                    accountViewModel = accountViewModel,
                    nav = nav,
                    inline = true,
                    trailing = { InlineComposerActions(postViewModel, onExpand, onPost) },
                )
            }
        }
        HorizontalDivider(thickness = DividerThickness)
    }
}

@Composable
private fun RowScope.InlineComposerActions(
    postViewModel: ShortNotePostViewModel,
    onExpand: () -> Unit,
    onPost: () -> Unit,
) {
    val expand = stringRes(Res.string.expand)
    HoverTooltip(expand) {
        IconButton(onClick = onExpand, enabled = !postViewModel.isPosting) {
            Icon(MaterialSymbols.OpenInFull, contentDescription = expand, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val busy = postViewModel.isPosting
    Button(enabled = postViewModel.canPost() && !busy, onClick = onPost) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Text(stringRes(if (postViewModel.wantsPrivateNote) Res.string.audience_send_privately else Res.string.post))
        }
    }
}
