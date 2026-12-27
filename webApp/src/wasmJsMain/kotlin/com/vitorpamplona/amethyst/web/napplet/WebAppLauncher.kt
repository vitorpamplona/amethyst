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

import com.vitorpamplona.amethyst.commons.favorites.FavoriteApp
import com.vitorpamplona.amethyst.commons.favorites.favoriteCoordinateOf
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.napplet.webxdc.WebxdcApp
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.platform.AppLauncher
import com.vitorpamplona.amethyst.commons.ui.platform.Toaster
import com.vitorpamplona.amethyst.web.openInNewTab
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5dNapplets.NappletManifest
import com.vitorpamplona.quartz.utils.Log

/**
 * Napplets, nSites and webxdc apps open as [Route.NostrApp] screens. A web page opens in a tab of its
 * own, with the browser's address bar: most sites refuse to be framed, and a frame would cost them their
 * login.
 */
internal class WebAppLauncher(
    private val napplets: () -> WebNappletHost,
    private val toaster: Toaster,
    private val nappletFailed: String,
    private val siteFailed: String,
    private val webxdcFailed: String,
    private val appNav: INav?,
) : AppLauncher {
    override fun launch(
        app: FavoriteApp,
        stillLoading: String,
        nav: INav?,
    ) {
        when (app) {
            is FavoriteApp.WebApp -> {
                launchUrl(app.url, preferTor = false, nav = nav)
            }

            is FavoriteApp.NostrApp -> {
                when (val event = LocalCache.getAddressableNoteIfExists(app.coordinate)?.event) {
                    null -> toaster.show(stillLoading, false)
                    is NappletManifest -> openNapplet(event, nav)
                    is RootSiteEvent, is NamedSiteEvent -> openSite(event, nav)
                    else -> Unit
                }
            }
        }
    }

    // A page meant for Tor never opens in a tab that would not use it.
    override fun launchUrl(
        url: String,
        preferTor: Boolean,
        nav: INav?,
    ) {
        if (!preferTor && (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))) openInNewTab(url)
    }

    override val opensNapplets: Boolean get() = true

    override val opensSites: Boolean get() = true

    override val opensWebxdc: Boolean get() = true

    override fun openNapplet(
        manifest: NappletManifest,
        nav: INav?,
    ) = openScreen(manifest as Event, nav, nappletFailed)

    override fun openSite(
        site: Event,
        nav: INav?,
    ) = openScreen(site, nav, siteFailed)

    private fun openScreen(
        event: Event,
        nav: INav?,
        failed: String,
    ) {
        val target = nav ?: appNav
        if (target == null || !napplets().canRunAsScreen(event)) {
            Log.w(TAG) { "Refusing to open the app ${event.id}" }
            toaster.show(failed, false)
            return
        }
        target.nav(Route.NostrApp(favoriteCoordinateOf(event)))
    }

    override fun openWebxdc(
        app: WebxdcApp,
        postId: HexKey,
        poster: HexKey,
    ) {
        // A webxdc card sits deep in a note, with no screen's nav at hand: its app opens on the window's.
        val routeId = if (appNav != null) napplets().prepareWebxdc(app, postId, poster).getOrNull() else null
        if (appNav == null || routeId == null) {
            Log.w(TAG) { "Refusing to open webxdc app ${app.url}" }
            toaster.show(webxdcFailed, false)
            return
        }
        appNav.nav(Route.NostrApp(routeId))
    }

    private companion object {
        const val TAG = "WebAppLauncher"
    }
}
