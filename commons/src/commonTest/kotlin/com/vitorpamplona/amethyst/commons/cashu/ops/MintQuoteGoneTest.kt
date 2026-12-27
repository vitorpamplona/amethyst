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
package com.vitorpamplona.amethyst.commons.cashu.ops

import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Only a mint that says it doesn't know a quote lets the wallet drop it: it may hold paid sats. */
class MintQuoteGoneTest {
    private fun error(
        status: Int,
        detail: String?,
    ) = MintHttpException(status, detail, null, "HTTP $status")

    @Test
    fun aMissingQuoteIsGone() {
        assertTrue(error(404, null).isMintQuoteGone())
        assertTrue(error(400, "quote not found").isMintQuoteGone())
        assertTrue(error(400, "Quote does not exist").isMintQuoteGone())
        assertTrue(error(400, "Unknown quote").isMintQuoteGone())
    }

    @Test
    fun anyOtherFailureKeepsIt() {
        assertFalse(error(500, null).isMintQuoteGone())
        assertFalse(error(400, "quote is pending").isMintQuoteGone())
        assertFalse(error(400, "keyset not found").isMintQuoteGone())
        assertFalse(IllegalStateException("quote not found").isMintQuoteGone())
    }
}
