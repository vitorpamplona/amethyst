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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.mediaWaitsForTap
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * True inside a post whose media must wait for a tap ([mediaWaitsForTap]). Provided per post by
 * [ProvideMediaFromFollowsGate], so a quoted post decides for its own author.
 */
val LocalMediaWaitsForTap = compositionLocalOf { false }

/** Decides [LocalMediaWaitsForTap] for [note]'s author, following the setting and the follow list as they change. */
@Composable
fun ProvideMediaFromFollowsGate(
    note: Note,
    accountViewModel: AccountViewModel,
    content: @Composable () -> Unit,
) {
    val onlyFromFollows by accountViewModel.settings.uiSettingsFlow.mediaOnlyFromFollows
        .collectAsStateWithLifecycle()
    val waits =
        if (onlyFromFollows) {
            val follows by accountViewModel.account.kind3FollowList.flow
                .collectAsStateWithLifecycle()
            mediaWaitsForTap(true, note.author?.pubkeyHex, accountViewModel.account.signer.pubKey, follows.authors)
        } else {
            false
        }
    CompositionLocalProvider(LocalMediaWaitsForTap provides waits, content = content)
}

/** Whether images in the post being drawn load on their own: the data-saver setting, and [LocalMediaWaitsForTap]. */
@Composable
@ReadOnlyComposable
fun AccountViewModel.autoShowImages(): Boolean = settings.showImages() && !LocalMediaWaitsForTap.current

/** Whether link previews in the post being drawn load on their own. */
@Composable
@ReadOnlyComposable
fun AccountViewModel.autoShowUrlPreview(): Boolean = settings.showUrlPreview() && !LocalMediaWaitsForTap.current

/** Whether videos and audio in the post being drawn start loading on their own. */
@Composable
@ReadOnlyComposable
fun AccountViewModel.autoStartVideoPlayback(): Boolean = settings.startVideoPlayback() && !LocalMediaWaitsForTap.current
