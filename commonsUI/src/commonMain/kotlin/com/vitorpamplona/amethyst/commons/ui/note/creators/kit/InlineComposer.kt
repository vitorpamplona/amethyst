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
package com.vitorpamplona.amethyst.commons.ui.note.creators.kit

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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.expand
import com.vitorpamplona.amethyst.commons.resources.post
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.blockInteractions
import com.vitorpamplona.amethyst.commons.ui.components.refuseFocus
import com.vitorpamplona.amethyst.commons.ui.components.submitOnCtrlEnter
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import org.jetbrains.compose.resources.StringResource
import kotlin.concurrent.Volatile

/**
 * Whether the feeds write their posts in a composer at the top of the feed instead of with a
 * floating button: true beside the docked drawer (the shell's wide tier), where the column has
 * the room for it. A screen that reads it drops its floating compose button while it is true.
 */
val LocalInlineFeedComposer = staticCompositionLocalOf { false }

/**
 * What a composer in a feed keeps beside its view model, and lives as long as it: the feed item
 * that draws it comes and goes as the feed scrolls, swaps state or changes page, so nothing here
 * may sit in that item's composition.
 */
@Stable
class InlineComposerSession {
    /** A post started with [tryStartPosting] is on its way. */
    var isPosting by mutableStateOf(false)
        private set

    /** Expand is saving the draft before it opens the full composer. */
    var isExpanding by mutableStateOf(false)
        private set

    val isBusy: Boolean get() = isPosting || isExpanding

    // Which press of Post isPosting belongs to: a late end of an earlier press doesn't end this one.
    @Volatile private var generation = 0

    /**
     * What the composer was last pointed at (a topic, a place, a community), so a feed coming back
     * doesn't point it again, nor sign it twice; null before its first time. UI thread.
     */
    var setUpFor: Any? = null

    /** Starts a post: the press number for [postingFinished], or null while busy. UI thread. */
    fun tryStartPosting(): Int? {
        if (isBusy) return null
        isPosting = true
        return ++generation
    }

    /** Ends the post that [tryStartPosting] numbered [press]. Snapshot state: any thread. */
    fun postingFinished(press: Int) {
        if (isPosting && press == generation) isPosting = false
    }

    /** Starts an Expand; false while busy. UI thread. */
    fun tryStartExpanding(): Boolean {
        if (isBusy) return false
        isExpanding = true
        return true
    }

    /** Snapshot state: any thread. */
    fun expandingFinished() {
        isExpanding = false
    }
}

/**
 * The frame of a composer sitting in a feed: Ctrl/Cmd+Enter posts, everything is read-only while
 * [isBusy] (what is shown is what is being sent), the options stay behind their button so the
 * tools keep to one short row, and a divider parts it from the first note. [onFocused] runs when
 * the composer takes the focus: work only writing needs waits for it, not for the feed to open.
 */
@Composable
fun InlineComposerFrame(
    isBusy: Boolean,
    canPost: () -> Boolean,
    onPost: () -> Unit,
    onFocused: () -> Unit = {},
    body: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .submitOnCtrlEnter(isActive = canPost, onSubmit = onPost)
            .onFocusChanged { if (it.hasFocus) onFocused() },
    ) {
        Box(Modifier.padding(top = 4.dp).then(if (isBusy) Modifier.blockInteractions().refuseFocus() else Modifier)) {
            CompositionLocalProvider(LocalComposerOptionsInSheet provides true) { body() }
        }
        HorizontalDivider(thickness = DividerThickness)
    }
}

/**
 * Expand (to the full composer) and Post, at the end of an inline composer's tools. [canExpand]
 * is false while what is written can't move: a draft carries no local files, so attached ones
 * would be lost on the way.
 */
@Composable
fun RowScope.InlineComposerActions(
    isPosting: Boolean,
    isBusy: Boolean,
    canPost: Boolean,
    canExpand: Boolean,
    onExpand: () -> Unit,
    onPost: () -> Unit,
    postLabel: StringResource = Res.string.post,
) {
    val expand = stringRes(Res.string.expand)
    HoverTooltip(expand) {
        IconButton(onClick = onExpand, enabled = canExpand && !isBusy) {
            Icon(MaterialSymbols.OpenInFull, contentDescription = expand, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Button(enabled = canPost && !isBusy, onClick = onPost) {
        if (isPosting) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Text(stringRes(postLabel))
        }
    }
}
