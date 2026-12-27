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
package com.vitorpamplona.amethyst.commons.service.lnurl

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalletSendTargetTest {
    // BOLT-11 spec vectors, all created at this time.
    private val created = 1496314658L

    /** 2500 uBTC for "1 cup coffee", valid for 60 seconds. */
    private val coffee = "lnbc2500u1pvjluezsp5zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zygspp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypqdq5xysxxatsyp3k7enxv4jsxqzpu9qrsgquk0rl77nj30yxdy8j9vdx85fkpmdla2087ne0xh8nhedh8w27kyke0lp53ut353s06fv3qfegext0eh0ymjpf39tuven09sam30g4vgpfna3rh"

    /** No amount, and the default hour of validity. */
    private val donation = "lnbc1pvjluezsp5zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zygspp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypqdpl2pkx2ctnv5sxxmmwwd5kgetjypeh2ursdae8g6twvus8g6rfwvs8qun0dfjkxaq9qrsgq357wnc5r2ueh7ck6q93dj32dlqnls087fxdwk8qakdyafkq3yap9us6v52vjjsrvywa6rt52cm9r9zqt8r2t7mlcwspyetp5h2tztugp9lfyql"

    /** 1000.05 sats. */
    private val fractional = "lnbc10000500p1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqnn04k5"

    private fun invoice(
        text: String,
        now: Long = created,
    ) = assertIs<WalletSendTarget.Invoice>(WalletSendTarget.parse(text, now))

    @Test
    fun anInvoiceSaysWhatItPays() {
        val target = invoice(coffee)

        assertEquals(coffee, target.bolt11)
        assertEquals(250_000L, target.amountSats)
        assertEquals("1 cup coffee", target.description)
        assertEquals(created + 60, target.expiresAt)
        assertFalse(target.isExpired)
        assertFalse(target.needsAmount)
        assertEquals(250_000L, target.satsToPay(null))
    }

    @Test
    fun aTypedAmountNeverReplacesTheInvoices() {
        assertEquals(250_000L, invoice(coffee).satsToPay(21))
    }

    @Test
    fun acceptsTheLightningPrefixUppercaseAndWhitespace() {
        assertEquals(coffee, invoice("lightning:$coffee").bolt11)
        assertEquals(coffee, invoice("  LIGHTNING:$coffee\n").bolt11)
        assertEquals(250_000L, invoice("LIGHTNING:${coffee.uppercase()}").amountSats)
    }

    @Test
    fun anExpiredInvoiceIsNotPayable() {
        assertFalse(invoice(coffee, now = created + 60).isExpired)

        val expired = invoice(coffee, now = created + 61)
        assertTrue(expired.isExpired)
        assertNull(expired.satsToPay(null))

        // Nor does it ask for an amount it would not pay.
        val expiredDonation = invoice(donation, now = created + 3601)
        assertFalse(expiredDonation.needsAmount)
        assertNull(expiredDonation.satsToPay(21))
    }

    @Test
    fun anInvoiceWithoutAnAmountNeedsOneTyped() {
        val target = invoice(donation)

        assertNull(target.amountSats)
        assertTrue(target.needsAmount)
        assertNull(target.satsToPay(null))
        assertNull(target.satsToPay(0))
        assertNull(target.satsToPay(MAX_SEND_SATS + 1))
        assertEquals(21L, target.satsToPay(21))
    }

    @Test
    fun aFractionOfASatIsRoundedUp() {
        assertEquals(1001L, invoice(fractional, now = 0).amountSats)
    }

    @Test
    fun aLightningAddressNeedsAnAmount() {
        val target = WalletSendTarget.parse("lightning:alice@getalby.com", created)

        assertEquals(WalletSendTarget.LightningAddress("alice@getalby.com"), target)
        assertTrue(target.needsAmount)
        assertNull(target.satsToPay(null))
        assertEquals(21L, target.satsToPay(21))
    }

    @Test
    fun anythingElseIsNotPayable() {
        assertEquals(WalletSendTarget.Empty, WalletSendTarget.parse(" \n", created))
        assertEquals(WalletSendTarget.Empty, WalletSendTarget.parse("lightning:", created))

        val unreadable =
            listOf(
                "hello",
                "alice@localhost",
                "lnbc1",
                // A cut or mistyped invoice fails its checksum.
                coffee.dropLast(1),
                coffee.replaceFirst("2500u", "2500m"),
                "pay me $coffee",
                "$coffee $donation",
            )
        unreadable.forEach {
            val target = WalletSendTarget.parse(it, created)
            assertEquals(WalletSendTarget.Unreadable, target, it)
            assertNull(target.satsToPay(21), it)
        }
    }
}
