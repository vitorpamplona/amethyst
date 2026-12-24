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
package com.vitorpamplona.amethyst.commons.favorites

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.browser.DefaultWebClients
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A local-only run must not even try the web apps' remote icons: opening the browser fired 47 favicon
 * requests to public hosts, which the HTTP gate refused one by one (interop lab, A3's app.log).
 */
class FavoriteAppIconModelTest {
    private val lab = RelayUrlNormalizer.normalize("ws://relay.interop-lab.test:7777")

    @AfterTest
    fun liftGate() = LocalOnlyNetwork.lift()

    @Test
    fun aLocalOnlyRunLoadsNoRemoteWebAppIcon() {
        LocalOnlyNetwork.restrictTo(listOf(lab))
        DefaultWebClients.list.forEach { assertNull(favoriteAppIconModel(it.app), it.app.url) }
    }

    @Test
    fun aLocalOnlyRunStillLoadsAReachableIconAndACapturedOne() {
        LocalOnlyNetwork.restrictTo(listOf(lab))
        val local = FavoriteApp.WebApp("http://relay.interop-lab.test:7777", "Lab", 0L, "http://relay.interop-lab.test:7777/icon.png")
        assertEquals(local.iconUrl, favoriteAppIconModel(local))
        val captured = "file:///tmp/browser_icons/primal.net.png"
        assertEquals(captured, favoriteAppIconModel(DefaultWebClients.list.first().app, captured))
    }

    @Test
    fun withoutTheGateEveryWebAppIconLoads() {
        val withIcons = DefaultWebClients.list.filter { it.app.iconUrl != null }
        assertTrue(withIcons.isNotEmpty())
        withIcons.forEach { assertEquals(it.app.iconUrl, favoriteAppIconModel(it.app)) }
    }
}
