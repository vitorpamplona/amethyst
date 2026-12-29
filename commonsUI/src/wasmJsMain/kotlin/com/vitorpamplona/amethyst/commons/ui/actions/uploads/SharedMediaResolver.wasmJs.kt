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
package com.vitorpamplona.amethyst.commons.ui.actions.uploads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.StringMediaUri
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

// Any other address is a plain path or URL, and nothing reports a MIME type for it.
private object BrowserSharedMedia : SharedMediaResolver {
    override suspend fun resolve(uriString: String?): SelectedMedia? =
        when {
            uriString.isNullOrBlank() -> null
            SharedFiles.isShared(uriString) -> SharedFiles.read(uriString)
            else -> SelectedMedia(StringMediaUri(uriString), null)
        }

    override suspend fun resolve(uriStrings: List<String>): ImmutableList<SelectedMedia> = uriStrings.mapNotNull { resolve(it) }.toImmutableList()
}

@Composable
actual fun rememberSharedMediaResolver(): SharedMediaResolver = BrowserSharedMedia

/** Shares reach the installed web app through its manifest's `share_target`: see [ShareInbox]. */
@Composable
actual fun OnIncomingShare(
    onText: (String) -> Unit,
    onMedia: (ImmutableList<SelectedMedia>) -> Unit,
) {
    val currentOnText by rememberUpdatedState(onText)
    val currentOnMedia by rememberUpdatedState(onMedia)

    LaunchedEffect(Unit) {
        SharedFiles.inPlace.collect { share ->
            share.text?.let { currentOnText(it) }
            val media = share.files.mapNotNull { it.copyToTemp() }
            if (media.isNotEmpty()) currentOnMedia(media.toImmutableList())
        }
    }
}
