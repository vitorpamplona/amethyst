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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings

import androidx.compose.ui.platform.UriHandler
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.backup_keys
import com.vitorpamplona.amethyst.commons.resources.request_to_vanish
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.settings.SettingsEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which danger rows each kind of login gets. */
class SettingsCatalogBuilderTest {
    private val opened = mutableListOf<Route>()

    private val nav =
        object : INav by EmptyNav() {
            override fun nav(route: Route) {
                opened += route
            }
        }

    private val noUris =
        object : UriHandler {
            override fun openUri(uri: String) = Unit
        }

    private fun rows(
        hasPrivateKey: Boolean,
        canSign: Boolean,
    ): List<SettingsEntry> =
        buildSettingsCatalog(
            nav = nav,
            uriHandler = noUris,
            hasPrivateKey = hasPrivateKey,
            canSign = canSign,
            legal = null,
            onResetMarmot = null,
        ).flatMap { it.entries }

    private fun List<SettingsEntry>.titles() = map { it.titleRes }

    @Test
    fun aLocalKeyCanBackItUpAndVanish() {
        val titles = rows(hasPrivateKey = true, canSign = true).titles()
        assertTrue(Res.string.backup_keys in titles)
        assertTrue(Res.string.request_to_vanish in titles)
    }

    /** A NIP-46 bunker or a NIP-55 signer app signs the request, but there is no key here to back up. */
    @Test
    fun aRemoteSignerCanVanishButHasNoKeyToBackUp() {
        val rows = rows(hasPrivateKey = false, canSign = true)
        assertFalse(Res.string.backup_keys in rows.titles())

        rows.single { it.titleRes == Res.string.request_to_vanish }.onClick()
        assertEquals(listOf<Route>(Route.RequestToVanish), opened)
    }

    @Test
    fun aReadOnlyAccountCanDoNeither() {
        val titles = rows(hasPrivateKey = false, canSign = false).titles()
        assertFalse(Res.string.backup_keys in titles)
        assertFalse(Res.string.request_to_vanish in titles)
    }
}
