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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerAddresses
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Step
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/** Each of the server's three relays opens its own NIP-86 management from the addresses. */
class PersonalServerManageUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val host = "203.0.113.42"
    private val deployment = Deployment("digitalocean", "1234", "s-1vcpu-1gb", "nyc1", "geode-personal", "1", 600, "USD", 0, host)

    @Test
    fun eachRelayAddressOpensItsManagement() {
        val opened = mutableListOf<String>()
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Running(
                        Step.Running(deployment, null),
                        diskAdvice = DiskAdvice.MOVE,
                        onAddStorage = {},
                        onMove = {},
                        onDestroyOld = {},
                        onKeepOld = {},
                        billingUrl = null,
                        canUpdate = false,
                        destroying = false,
                        joined = null,
                        listed = false,
                        onUndoJoin = {},
                        onDismissJoin = {},
                        onUpdate = {},
                        onRefresh = {},
                        onDestroy = {},
                        onForget = {},
                        lists = {},
                        maintenanceSections = {},
                        onManage = { opened += it },
                    )
                }
            }
        }

        val addresses = PersonalServerAddresses(host)
        val relays = listOf(addresses.inbox.url, addresses.dm.url, addresses.private.url)
        relays.forEach { url ->
            compose.onNodeWithContentDescription("Manage $url").performScrollTo().performClick()
        }
        assertEquals(relays, opened)
    }
}
