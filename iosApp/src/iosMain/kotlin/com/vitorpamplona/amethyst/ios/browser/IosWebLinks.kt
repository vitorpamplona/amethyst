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
package com.vitorpamplona.amethyst.ios.browser

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.UriHandler
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import kotlin.concurrent.Volatile

/**
 * Web links opened anywhere in the app go to the in-app browser, as a [Route.WebPage] screen: an iOS
 * app can't be the system's default browser without Apple's browser entitlement, so the app's own
 * links stay in the app (with Open in Safari in the page's menu). The window's [UriHandler] asks here
 * first; the screen layer that has the navigation ([Opener]) answers while someone is logged in.
 */
internal object IosWebLinks {
    @Volatile
    private var opener: ((url: String, preferTor: Boolean) -> Boolean)? = null

    /** Opens [url] in the in-app browser; false when it can't (nobody logged in, not a web page). */
    fun open(
        url: String,
        preferTor: Boolean = false,
    ): Boolean = opener?.invoke(url, preferTor) ?: false

    /** Lets the logged-in shell open web links on [nav] while it is composed. */
    @Composable
    fun Opener(
        nav: INav,
        browser: () -> IosBrowserHost,
    ) {
        DisposableEffect(nav) {
            val mine: (String, Boolean) -> Boolean = { url, preferTor ->
                if (browser().canBrowse(url)) {
                    nav.nav(Route.WebPage(url, preferTor, IosBrowserHost.newPageId()))
                    true
                } else {
                    false
                }
            }
            opener = mine
            onDispose { if (opener === mine) opener = null }
        }
    }
}

/**
 * The window's [UriHandler]: `http(s)` links to the in-app browser when it can take them, everything
 * else (and every link while logged out) to [system], which hands it to the app iOS has for it.
 */
internal class IosUriHandler(
    private val system: UriHandler,
) : UriHandler {
    override fun openUri(uri: String) {
        val scheme = uri.substringBefore(':', "").lowercase()
        if ((scheme == "http" || scheme == "https") && IosWebLinks.open(uri)) return
        system.openUri(uri)
    }
}
