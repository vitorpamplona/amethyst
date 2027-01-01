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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PayWith
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.pay.PayOrderContent
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test

/** A payment opened in another wallet, and then the order is cancelled. */
@OptIn(ExperimentalCoroutinesApi::class)
class PayElsewhereUiTest {
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val kit = CheckoutUiKit()

    @Test
    fun aCancelledOrderShowsNothingToPayWith() {
        kit.askForPayment()
        val payment = kit.payment()
        payment.selectWallet(PayWith.AnotherWallet)
        payment.pay()
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                val state by payment.state.collectAsState()
                Column { PayOrderContent(state, payment, mockAccountViewModel(), mockk<INav>(relaxed = true), {}) }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("QR code of the payment").assertExists()
        compose.onNodeWithText("Open in a wallet app").assertExists()

        kit.book.add(RumorAssembler.assembleRumor(kit.merchant.pubKey, OrderTemplates.status(kit.key, kit.merchant.pubKey, OrderStatus.CANCELLED, "", TimeUtils.now())))
        compose.waitForIdle()
        compose.onNodeWithText("The order was cancelled.").assertExists()
        compose.onNodeWithContentDescription("QR code of the payment").assertDoesNotExist()
        compose.onNodeWithText("Open in a wallet app").assertDoesNotExist()
        compose.onNodeWithText("Copy to clipboard").assertDoesNotExist()
        compose.onNodeWithText("I paid").assertExists()
        compose.onNodeWithText("I didn't pay").assertExists()
    }
}
