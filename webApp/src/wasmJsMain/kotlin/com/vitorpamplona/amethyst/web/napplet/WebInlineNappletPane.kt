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
package com.vitorpamplona.amethyst.web.napplet

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.vitorpamplona.amethyst.commons.napplet.NappletInlineDownloads
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionState
import com.vitorpamplona.amethyst.commons.napplet.ui.inlineStatusOf
import com.vitorpamplona.amethyst.commons.ui.platform.InlineNappletStatus

/**
 * An app running inside a note in a browser (a napplet, a webxdc app): the session's frame in the note,
 * as on iOS and the desktop. It takes the pointer once the user points at it or taps it; the feed keeps
 * the wheel turns the app has no use for. Leaving the composition closes it.
 */
@Composable
internal fun WebInlineNappletPane(
    host: WebNappletHost,
    instanceId: String,
    onStatus: (InlineNappletStatus) -> Unit,
    modifier: Modifier,
    open: () -> Result<WebNappletSession>,
) {
    val status by rememberUpdatedState(onStatus)
    var session by remember { mutableStateOf<WebNappletSession?>(null) }

    DisposableEffect(host, instanceId) {
        val opened = open().getOrNull()
        session = opened
        if (opened == null) status(InlineNappletStatus.FAILED)
        onDispose {
            if (opened != null) host.closeInline(opened)
            session = null
        }
    }

    val current = session
    if (current == null) {
        Box(modifier)
        return
    }
    // Each session's own: a new one (Retry) must not inherit the last one's state.
    key(current) { SessionPane(current, instanceId, onStatus, modifier, alwaysUp = false) }
}

/** The same for a session its screen's back-stack entry holds ([WebHeldPaperSession]): leaving hides it. */
@Composable
internal fun WebHeldNappletPane(
    session: Result<WebNappletSession>,
    instanceId: String,
    onStatus: (InlineNappletStatus) -> Unit,
    modifier: Modifier,
    fillsScreen: Boolean,
) {
    val status by rememberUpdatedState(onStatus)
    val current = session.getOrNull()
    if (current == null) {
        LaunchedEffect(session) { status(InlineNappletStatus.FAILED) }
        Box(modifier)
        return
    }
    key(current) { SessionPane(current, instanceId, onStatus, modifier, alwaysUp = fillsScreen) }
}

@Composable
private fun SessionPane(
    session: WebNappletSession,
    instanceId: String,
    onStatus: (InlineNappletStatus) -> Unit,
    modifier: Modifier,
    alwaysUp: Boolean,
) {
    val status by rememberUpdatedState(onStatus)
    val state by session.state.collectAsState()
    val painted by session.engine.painted.collectAsState()

    // The note's stage draws the bar; the run is known to it by its instance id.
    LaunchedEffect(instanceId) { session.download.collect { NappletInlineDownloads.shared.report(instanceId, it) } }
    LaunchedEffect(state, painted) { status(inlineStatusOf(state, painted)) }
    AttendWhileShown(session)

    if (state is NappletSessionState.Showing) SandboxSurface(session.engine, alwaysUp, modifier) else Box(modifier)
}

/**
 * Attended while it is in the composition and the page is in sight. Typing in the app's frame takes the
 * window's focus from this page, which reads as "paused", so only a hidden page counts as away.
 */
@Composable
internal fun AttendWhileShown(session: WebNappletSession) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle
        .currentStateAsState()
    val inSight = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    DisposableEffect(session, inSight) {
        session.setAttended(inSight)
        onDispose { session.setAttended(false) }
    }
}

/**
 * The front page's session, held by its screen's back-stack entry rather than by the composition: a tab
 * the reader leaves keeps the page, scrolled where they were. Closed when the entry goes, when another
 * edition or a Retry replaces it, or by the host when the account leaves.
 */
internal class WebHeldPaperSession(
    private val host: WebNappletHost,
) : ViewModel() {
    private class Held(
        val key: String,
        val session: WebNappletSession,
    )

    private var held: Held? = null

    fun open(
        instanceId: String,
        html: String,
        title: String,
    ): Result<WebNappletSession> {
        val key = "$instanceId|$title|${html.length}|${html.hashCode()}"
        held?.let {
            if (it.key == key && !it.session.isClosed) return Result.success(it.session)
            host.closeInline(it.session)
        }
        held = null
        return host.openInlinePaper(html, title, instanceId).onSuccess { held = Held(key, it) }
    }

    override fun onCleared() {
        held?.let { host.closeInline(it.session) }
        held = null
    }
}
