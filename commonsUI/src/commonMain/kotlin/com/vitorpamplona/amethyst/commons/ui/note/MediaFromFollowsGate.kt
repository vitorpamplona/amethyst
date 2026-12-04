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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.mediaWaitsForTap
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * True inside a post whose media must wait for a tap ([mediaWaitsForTap]). Provided per post by
 * [ProvideMediaFromFollowsGate], so a quoted post decides for its own author.
 */
val LocalMediaWaitsForTap = compositionLocalOf { false }

/**
 * What the media gate decides by, collected once for the whole app: the follow set while "media
 * only from people you follow" is on, null while it is off.
 */
@Immutable
class MediaGate(
    val follows: Set<HexKey>?,
) {
    override fun equals(other: Any?): Boolean = other is MediaGate && other.follows == follows

    override fun hashCode(): Int = follows?.hashCode() ?: 0
}

/**
 * Provided by the app's root ([rememberMediaGate]), so each post reads it instead of watching the
 * setting and the follow list itself. Null where no root provides it: the post then watches them.
 */
val LocalMediaGate = compositionLocalOf<MediaGate?> { null }

/** The setting and the follow list, watched once; provide it as [LocalMediaGate]. */
@Composable
fun rememberMediaGate(accountViewModel: AccountViewModel): MediaGate {
    val onlyFromFollows by accountViewModel.settings.uiSettingsFlow.mediaOnlyFromFollows
        .collectAsStateWithLifecycle()
    if (!onlyFromFollows) return OFF
    val follows by accountViewModel.account.kind3FollowList.flow
        .collectAsStateWithLifecycle()
    val authors = follows.authors
    return remember(authors) { MediaGate(authors) }
}

private val OFF = MediaGate(null)

/** Decides [LocalMediaWaitsForTap] for [note]'s author, following the setting and the follow list as they change. */
@Composable
fun ProvideMediaFromFollowsGate(
    note: Note,
    accountViewModel: AccountViewModel,
    content: @Composable () -> Unit,
) {
    val gate = LocalMediaGate.current ?: rememberMediaGate(accountViewModel)
    val follows = gate.follows
    val author = note.author?.pubkeyHex
    val me = accountViewModel.account.signer.pubKey
    val waits = follows != null && mediaWaitsForTap(true, author, me, follows)
    CompositionLocalProvider(LocalMediaWaitsForTap provides waits, content = content)
}

/**
 * A media slot's "show" state: [autoShow] at first, set by the user's tap, and turned on (never
 * off) once [autoShow] turns on, as when the follow list loads after the feed has drawn. Keyed by
 * [key], such as the media's URL, where the slot is reused for another file.
 */
@Composable
fun rememberShowMedia(
    autoShow: Boolean,
    key: Any? = Unit,
): MutableState<Boolean> {
    val state = remember(key) { mutableStateOf(autoShow) }
    if (autoShow && !state.value) SideEffect { state.value = true }
    return state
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
