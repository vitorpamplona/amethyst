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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web.napplet

import com.vitorpamplona.amethyst.commons.napplet.HostProfile
import com.vitorpamplona.amethyst.commons.napplet.NappletSiteServer
import com.vitorpamplona.amethyst.commons.napplet.session.NappletGuard
import com.vitorpamplona.amethyst.commons.napplet.session.NappletLaunchPlan
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionCore
import com.vitorpamplona.amethyst.commons.napplet.session.NappletWebEngine
import com.vitorpamplona.amethyst.commons.napplet.toSandboxBytes
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_failed_fetch
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.ExperimentalWasmJsInterop

/**
 * [NappletWebEngine] on an `<iframe>` of this page ([SandboxFrame]). The browser gives a page no say in
 * what a frame loads, so what the other hosts do by answering a WebView's requests is done here before
 * the page starts: a napplet's shell carries its page as everywhere, and a site's or a webxdc app's
 * frame asks for its files one by one ([onFile]), verified as everywhere.
 */
internal class WebNappletEngine(
    private val plan: NappletLaunchPlan,
    private val title: String,
    private val inline: Boolean,
    private val scripts: suspend () -> SandboxPages.Scripts,
    private val jar: SandboxStorage.Jar?,
) : NappletWebEngine {
    lateinit var core: NappletSessionCore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loadedScripts: SandboxPages.Scripts? = null
    private var closed = false

    private val mutableFrame = MutableStateFlow<SandboxFrame?>(null)

    /** The app's frame, once it runs. */
    val frame: StateFlow<SandboxFrame?> = mutableFrame.asStateFlow()

    private val mutablePainted = MutableStateFlow(false)

    /** Whether the app's page is there to be seen. */
    val painted: StateFlow<Boolean> = mutablePainted.asStateFlow()

    private val mutableDepth = MutableStateFlow(0)

    /** How many steps back the app has in its own history. */
    val depth: StateFlow<Int> = mutableDepth.asStateFlow()

    /** A wheel turn the app had no use for, at a place in its frame. */
    var onWheel: (dx: Double, dy: Double, mode: Int, x: Double, y: Double) -> Unit = { _, _, _, _, _ -> }

    private val offline get() = plan.profile == HostProfile.NAPPLET || plan.profile == HostProfile.WEBXDC

    /** Read before the core asks for [bridgeHead], which can't wait for them. */
    suspend fun prepare() {
        loadedScripts = scripts()
    }

    // The guard is written into every page of an offline app, whose frames can make none of their own.
    override fun installGuard(guard: NappletGuard): Boolean =
        when (guard) {
            NappletGuard.WEBRTC -> offline
            // A frame without an origin has no cookies to share.
            NappletGuard.COOKIES -> true
        }

    override fun bridgeHead(): String = SandboxPages.nappletHead(requireNotNull(loadedScripts) { "The sandbox's scripts are not here" }, wheel = inline)

    override suspend fun loadShell(shellUrl: String): Boolean {
        val html = checkNotNull(shellFor(shellUrl)) { "The app's page is not here" }
        if (closed) return false
        var opened: SandboxFrame? = null
        val frame =
            openSandboxFrame(
                title = title,
                allow = allowed(),
                onReady = { opened?.open(html) },
                onBridge = { core.onShellMessageFromOrigin(it, isMainFrame = true, frameOrigin = plan.origins.origin) },
                onFile = ::onFile,
                onStore = { jar?.apply(it) },
                onDepth = {
                    // The others have no pages of their own: a depth from one would only take the user's Back.
                    if (plan.profile == HostProfile.WEBSITE || plan.profile == HostProfile.WEBXDC) {
                        mutableDepth.value = it
                        mutablePainted.value = true
                    }
                },
                onLink = { core.openLink(it) },
                onWheel = { dx, dy, mode, x, y -> onWheel(dx, dy, mode, x, y) },
            )
        opened = frame
        mutableFrame.value = frame
        // A site says when its page is written; the others are there at once.
        if (plan.profile == HostProfile.NAPPLET || plan.profile == HostProfile.PAPER) {
            scope.launch {
                delay(PAINT_MS)
                mutablePainted.value = true
            }
        }
        return true
    }

    private suspend fun shellFor(shellUrl: String): String? {
        val scripts = requireNotNull(loadedScripts)
        return when (plan.profile) {
            HostProfile.NAPPLET -> {
                val response = core.serve("GET", shellUrl, acceptsHtml = true, mainFrameNavigation = true)?.takeIf { it.status == 200 } ?: return null
                SandboxPages.nappletShell(response.readBody().decodeToString(), response.headers.getValue("Content-Security-Policy"))
            }

            HostProfile.PAPER -> {
                val response = core.serve("GET", plan.appOrigin + plan.entryPath, acceptsHtml = true, mainFrameNavigation = false)?.takeIf { it.status == 200 } ?: return null
                SandboxPages.paper(response.readBody().decodeToString(), scripts, RandomInstance.bytes(16).toHexKey(), wheel = inline)
            }

            HostProfile.WEBSITE, HostProfile.WEBXDC -> {
                SandboxPages.siteShell(
                    profile = plan.profile,
                    appOrigin = plan.appOrigin,
                    entryPath = plan.entryPath,
                    scripts = scripts,
                    local = jar?.content ?: JsonObject(emptyMap()),
                    wheel = inline,
                    allow = allowed(),
                    missing = loadStringRes(Res.string.napplet_desktop_failed_fetch, title),
                )
            }
        }
    }

    private fun allowed(): String =
        when {
            inline || plan.profile == HostProfile.PAPER -> ""
            plan.profile == HostProfile.WEBSITE -> "autoplay; fullscreen; clipboard-write"
            plan.profile == HostProfile.WEBXDC -> "autoplay; fullscreen; gamepad"
            else -> ""
        }

    private fun onFile(
        id: Int,
        path: String,
        isPage: Boolean,
    ) {
        scope.launch {
            val response =
                if (path.startsWith("/")) {
                    core.serve("GET", plan.appOrigin + path, acceptsHtml = isPage, mainFrameNavigation = false)
                } else {
                    null
                } ?: NappletSiteServer.notFound()
            val body =
                try {
                    if (response.status == 200) response.readBody().toSandboxBytes() else null
                } catch (e: Exception) {
                    Log.w(TAG, "Could not read $path", e)
                    null
                }
            if (!closed) mutableFrame.value?.answerFile(id, if (body == null) 404 else response.status, response.contentType, body)
        }
    }

    /** The core's answers for the page: the frame's shell takes them as messages, never as a script. */
    fun deliver(batch: List<String>) {
        mutableFrame.value?.deliver(JsonArray(batch.map(::JsonPrimitive)).toString())
    }

    // Nothing here runs a script in the frame: the answers go through [deliver].
    override fun evaluateInShell(js: String) = Unit

    override fun close() {
        closed = true
        mutableFrame.value?.remove()
        mutableFrame.value = null
        jar?.save()
        scope.cancel()
    }

    private companion object {
        const val TAG = "WebNappletEngine"
        const val PAINT_MS = 150L
    }
}
