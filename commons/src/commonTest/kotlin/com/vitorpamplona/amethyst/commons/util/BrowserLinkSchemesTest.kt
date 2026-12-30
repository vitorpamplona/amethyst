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
package com.vitorpamplona.amethyst.commons.util

import com.vitorpamplona.amethyst.commons.model.payments.PaymentTargetTypes
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserLinkSchemesTest {
    @Test
    fun linksTheAppMakesOpen() {
        for (scheme in listOf("https:", "http", "HTTPS:", "mailto:", "tel:", "geo:", "magnet:", "nostr:", "blossom:")) {
            assertTrue(BrowserLinkSchemes.isOpenable(scheme), scheme)
        }
    }

    @Test
    fun whateverCanRunOrReadInThePageDoesNot() {
        for (scheme in listOf("javascript:", "JavaScript:", "data:", "blob:", "filesystem:", "file:", "about:", "vbscript:", "view-source:", "", ":", " javascript:", "https::")) {
            assertFalse(BrowserLinkSchemes.isOpenable(scheme), "'$scheme'")
        }
    }

    @Test
    fun everyPaymentTargetOpens() {
        for (type in listOf("bitcoin", "lightning", "liquid", "eth", "xmr", "zec", "sol", "bip352", "cashme", "paypal", "iban", "something-new")) {
            val uri = PaymentTargetTypes.uriFor(type, "address")
            assertTrue(BrowserLinkSchemes.isOpenable(uri.substringBefore(':')), uri)
        }
    }

    /** The scheme of an unknown type is ours, whatever the event calls it. */
    @Test
    fun aPaymentTypeCannotNameAScheme() {
        assertTrue(PaymentTargetTypes.uriFor("javascript", "alert(1)").startsWith("payto://"))
    }
}
