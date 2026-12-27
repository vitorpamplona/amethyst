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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.napplet.HostProfile
import com.vitorpamplona.amethyst.commons.napplet.NappletBroker
import com.vitorpamplona.amethyst.commons.napplet.NappletDownloadProgress
import com.vitorpamplona.amethyst.commons.napplet.NappletLaunch
import com.vitorpamplona.amethyst.commons.napplet.NappletThemeColors
import com.vitorpamplona.amethyst.commons.napplet.NappletWebContract
import com.vitorpamplona.amethyst.commons.napplet.NappletWebResources
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletBlobCache
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletBlobStore
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletFiles
import com.vitorpamplona.amethyst.commons.napplet.blobs.PaperFiles
import com.vitorpamplona.amethyst.commons.napplet.fs.BrowserNappletFilePort
import com.vitorpamplona.amethyst.commons.napplet.session.NappletLaunchPlan
import com.vitorpamplona.amethyst.commons.napplet.session.NappletLinkOpener
import com.vitorpamplona.amethyst.commons.napplet.session.NappletRoutePort
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionCore
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionState
import com.vitorpamplona.amethyst.commons.napplet.webxdc.WebxdcFiles
import com.vitorpamplona.amethyst.commons.napplet.webxdc.WebxdcRuntime
import com.vitorpamplona.amethyst.web.openInNewTab
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * One open napplet, nSite, webxdc app or front page in the browser version: the shared
 * [NappletSessionCore] driven through [WebNappletEngine], as `IosNappletSession` is on iOS.
 *
 * A page has no Tor, so neither the app's files nor an nSite's own traffic go through it. Requests that
 * act for the user wait while it isn't on screen: the screen says when it is ([setAttended]).
 */
internal class WebNappletSession(
    val launch: NappletLaunch,
    /** The account that opened it: it keeps signing as this account, whoever is active later. */
    val accountPubKey: HexKey,
    account: Account,
    broker: NappletBroker,
    private val host: WebNappletHost,
    /** The [com.vitorpamplona.amethyst.commons.model.navigation.Route.NostrApp] coordinate this is the screen of. */
    val routeId: String,
) {
    private val plan =
        NappletLaunchPlan.of(
            launch,
            accountPubKey,
            useTor = false,
            appletBlobsUseTor = false,
            sharedStorageJar = false,
            origins = NappletWebContract.NAPPLET_SCHEME,
        )

    /** Whether it runs inside a note: it never asks the user anything, and gets no file picker (as on Android). */
    val inline: Boolean get() = launch.identity.inline

    val engine =
        WebNappletEngine(
            plan = plan,
            title = launch.title,
            inline = inline,
            scripts = host::sandboxScripts,
            jar =
                if (launch.profile == HostProfile.WEBSITE || launch.profile == HostProfile.WEBXDC) {
                    host.storage.jarOf(accountPubKey, launch.identity.authorPubKey, launch.identity.identifier, launch.profile)
                } else {
                    null
                },
        )

    /** Where a front page's nostr: link opens in the app. */
    var onNostrLink: (String) -> Unit = {}

    private val core: NappletSessionCore =
        NappletSessionCore
            .inProcess(
                owner = this,
                launch = launch,
                accountPubKey = accountPubKey,
                plan = plan,
                account = account,
                broker = broker,
                services = host.services,
                route = NoTorRoute,
                files = ::filesFor,
                shellHtml = { NappletWebResources.shellHtml() },
                shimJs = { NappletWebResources.shimJs().decodeToString() },
                links = Links(),
                filePort = if (inline) null else BrowserNappletFilePort(host.scope),
                attendedWhenShown = false,
                toPage = engine::deliver,
                onClosed = host::trimBlobCache,
            ).also { engine.core = it }
            .also { it.engine = engine }

    val state: StateFlow<NappletSessionState> get() = core.state

    /** The download the page waits on while [NappletSessionState.Loading]. */
    val download: StateFlow<NappletDownloadProgress?> get() = core.download

    val isClosed: Boolean get() = core.isClosed

    fun start() {
        host.scope.launch {
            // Without them the core fails the launch, and Retry asks again.
            runCatchingCancellable { engine.prepare() }.onFailure { Log.w(TAG, "The sandbox's scripts did not load", it) }
            if (!core.isClosed) core.start()
        }
    }

    /** Whether the user is looking at it. */
    fun setAttended(attended: Boolean) = core.setAttended(attended)

    /** A step back in the app's own history, when it has one ([WebNappletEngine.depth]). */
    fun goBack() {
        engine.frame.value?.back()
    }

    fun pushTheme(colors: NappletThemeColors) = core.pushTheme(colors)

    fun close() = core.close()

    private fun filesFor(plan: NappletLaunchPlan): NappletFiles {
        launch.paper?.let { return PaperFiles(it) }
        launch.webxdc?.let { app ->
            return WebxdcFiles(host.webxdcBundles, app.url, app.hash, launch.servers, WebxdcRuntime.script(app.selfAddr, app.selfName, app.isAppSender))
        }
        return NappletBlobStore(
            host.blobCache.forSite(NappletBlobCache.partitionOf(accountPubKey, launch.identity.authorPubKey, launch.identity.identifier)),
            host.http,
            launch.paths,
            launch.servers,
            viaTor = plan.blobsUseTor,
        )
    }

    /** There is only the browser's own connection. */
    private object NoTorRoute : NappletRoutePort {
        override val torRunning: Boolean get() = false

        override suspend fun claim(useTor: Boolean): Boolean = !useTor

        override suspend fun awaitTor(): Boolean = false

        override fun release() = Unit
    }

    private inner class Links : NappletLinkOpener {
        // The click was in the app's frame: the browser lets it open a tab here for a moment after.
        override fun openExternal(url: String) {
            if (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) openInNewTab(url)
        }

        override fun openNostr(uri: String) = onNostrLink(uri)
    }

    private companion object {
        const val TAG = "WebNappletSession"
    }
}
