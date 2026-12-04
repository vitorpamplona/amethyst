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
package com.vitorpamplona.amethyst.commons.model.navigation.uri

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Security review 2026-12-04: `?account=` switches accounts only for the app's own intents. */
class DeepLinkAccountSwitchTest {
    private val current = "npub1current"

    @Test
    fun anExternalLinkNeverSwitchesTheAccount() {
        assertNull(DeepLinkAccountSwitch.accountToSwitchTo("nostr:nevent1abc?account=npub1other", current, fromInternalIntent = false))
    }

    @Test
    fun theAppsOwnNotificationSwitchesToItsAccount() {
        assertEquals("npub1other", DeepLinkAccountSwitch.accountToSwitchTo("nostr:nevent1abc?account=npub1other", current, fromInternalIntent = true))
        assertEquals("npub1other", DeepLinkAccountSwitch.accountToSwitchTo("marmot:0011?account=npub1other", current, fromInternalIntent = true))
    }

    @Test
    fun noParameterOrTheSameAccountDoesNotSwitch() {
        assertNull(DeepLinkAccountSwitch.accountToSwitchTo("nostr:nevent1abc", current, fromInternalIntent = true))
        assertNull(DeepLinkAccountSwitch.accountToSwitchTo("nostr:nevent1abc?account=$current", current, fromInternalIntent = true))
    }
}
