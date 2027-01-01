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

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ExchangeRate
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ExchangeRateLookup
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.SellerInfo
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceStore
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentRecord
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPayments
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderWallet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PayOrderViewModel
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow

/** A shop, its buyer and a wallet that never touches the network. */
class CheckoutUiKit {
    val merchant = NostrSignerInternal(KeyPair())
    val buyer = NostrSignerInternal(KeyPair())
    val sent = ArrayList<NIP17Factory.Result>()
    val paid = ArrayList<String>()

    /** Whether a relay says it has what it is sent. */
    var takes = true

    /** Holds the wallet's answer back while it is there. */
    var gate: CompletableDeferred<Unit>? = null
    var answer: InvoiceOutcome = InvoiceOutcome.Paid(PREIMAGE.toHexKey())
    var seller = SellerInfo(merchant.pubKey, statesPreference = true, hasMessageRelays = true)

    private val port =
        object : Nip17SendPort {
            override val signer: NostrSigner = buyer

            override suspend fun isAccepted(result: NIP17Factory.Result) = takes

            override suspend fun deliver(result: NIP17Factory.Result) {
                sent += result
            }
        }

    private val wallet =
        object : OrderWallet {
            override fun canPayInvoices() = true

            override suspend fun payInvoice(
                bolt11: String,
                payer: String?,
                onTry: suspend (payer: String) -> Unit,
            ): InvoiceOutcome {
                onTry(payer ?: SAVINGS.id)
                paid += bolt11
                gate?.await()
                return answer
            }

            override suspend fun checkInvoice(
                bolt11: String,
                payer: String,
                mayPay: () -> Boolean,
            ): InvoiceOutcome? = null

            override suspend fun invoiceFor(
                lightningAddress: String,
                sats: Long,
            ) = invoice(sats)

            override suspend fun ecashMint(
                mints: List<String>,
                sats: Long,
            ) = mints.first()

            override suspend fun takeEcash(
                mint: String,
                sats: Long,
                keep: suspend (String) -> Unit,
            ): String {
                keep("cashuBtoken")
                return "cashuBtoken"
            }

            override suspend fun returnEcash(token: String) {}
        }

    val book = OrderBook(buyer.pubKey)
    private val actions = OrderActions(buyer.pubKey, book, Nip17DmSender(port))
    val disk = MutableStateFlow(MarketDeviceState())
    private val store = MarketDeviceStore(disk)
    private val payments = OrderPayments(book, actions, store, wallet)

    fun listing(
        d: String,
        title: String,
        price: Array<String>,
        vararg tags: Array<String>,
    ) = ClassifiedsEvent(sha256("$d$title".encodeToByteArray()).toHexKey(), merchant.pubKey, 1_790_000_000, arrayOf(arrayOf("d", d), arrayOf("title", title), price, *tags), "", "0".repeat(128))

    val mug = listing("mug", "Stoneware mug, hand thrown", USD, arrayOf("type", "simple", "physical"), arrayOf("stock", "3"), arrayOf("shipping_option", "30406:${merchant.pubKey}:mail"))
    val shirt = listing("shirt", "Bitcoin conference t-shirt", USD, arrayOf("type", "variable", "physical"))

    private fun shirtIn(
        size: String,
        color: String,
        stock: Int,
    ) = listing(
        "shirt-$size-$color",
        "Bitcoin conference t-shirt, $size, $color",
        USD,
        arrayOf("type", "variation", "physical"),
        arrayOf("a", shirt.address().toValue()),
        arrayOf("spec", "Size", size),
        arrayOf("spec", "Color", color),
        arrayOf("stock", stock.toString()),
        arrayOf("shipping_option", "30406:${merchant.pubKey}:mail"),
    )

    val shirts = listOf(shirtIn("S", "Black", 4), shirtIn("M", "Black", 0), shirtIn("L", "Black", 2), shirtIn("S", "Orange", 1))

    private val options =
        listOf(
            option("mail", "Tracked mail", "7.25", "ES", "PT", "US"),
            option("express", "Express", "19.90", "ES", "PT"),
        )

    private fun option(
        d: String,
        title: String,
        price: String,
        vararg countries: String,
    ) = ShippingOptionEvent("0".repeat(64), merchant.pubKey, 1, arrayOf(arrayOf("d", d), arrayOf("title", title), arrayOf("price", price, "USD"), arrayOf("country", *countries), arrayOf("location", "Lisbon")), "", "")

    /** False while the relays don't answer for the shipping options. */
    var hasShipping = true

    private val source =
        object : CheckoutSource {
            override suspend fun seller(product: ClassifiedsEvent) = seller

            override suspend fun variationsOf(product: ClassifiedsEvent) = if (product.dTag() == "shirt") shirts else emptyList()

            override suspend fun parentOf(product: ClassifiedsEvent) = shirt.takeIf { product.parentProduct() != null }

            override suspend fun shippingFor(products: List<ClassifiedsEvent>) = if (hasShipping) ShippingCatalog(options.associateBy { it.address() }) else ShippingCatalog()
        }

    fun page(
        listing: ClassifiedsEvent,
        me: String = buyer.pubKey,
        sellsDigitalGoods: Boolean = true,
    ) = ProductViewModel(listing, me, source, sellsDigitalGoods, Dispatchers.Unconfined)

    fun checkout(listing: ClassifiedsEvent) =
        CheckoutViewModel(
            listing,
            buyer.pubKey,
            source,
            { ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("95250.5"), "mempool.space", TimeUtils.now())) },
            book,
            actions,
            payments,
            store,
            Dispatchers.Unconfined,
        )

    val key = OrderKey(buyer.pubKey, merchant.pubKey, "o1")

    /** An order of [ordered] sats, and the seller asking for [asked]. */
    fun askForPayment(
        ordered: Long = 42_000,
        asked: Long = 42_000,
        note: String = "Thank you! It leaves on Monday.",
    ) {
        val draft = OrderDraft(merchant.pubKey, listOf(OrderItemTag(mug.address(), 2)), ordered, orderId = "o1")
        val now = TimeUtils.now()
        book.add(RumorAssembler.assembleRumor(buyer.pubKey, OrderTemplates.order(draft, now - 60)))
        val options = listOf(PaymentOptionTag(PaymentMedium.LIGHTNING, invoice(asked)), PaymentOptionTag(PaymentMedium.BITCOIN, "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"))
        book.add(RumorAssembler.assembleRumor(merchant.pubKey, OrderTemplates.paymentRequest(key, asked, options, null, note, now - 30)))
    }

    /** What a crash in the middle of an ecash payment leaves: with a [token], or without. */
    fun leaveEcash(
        token: String?,
        isReturning: Boolean = false,
    ) {
        val state = if (token == null) OrderPaymentState.PAYING else OrderPaymentState.PAID
        disk.value = MarketDeviceState(payments = listOf(OrderPaymentRecord(key.toValue(), null, PaymentMedium.ECASH.code, "https://mint.example", 42_000, state, token, TimeUtils.now(), returning = isReturning)))
    }

    fun payment(payers: List<PaymentSource> = listOf(SAVINGS)) = PayOrderViewModel(key, null, null, book, payments, actions, { payers }, Dispatchers.Unconfined)

    val mailOption = Address(ShippingOptionEvent.KIND, merchant.pubKey, "mail")

    companion object {
        private val USD = arrayOf("price", "18.50", "USD")
        val SAVINGS = PaymentSource.Nwc(NwcWalletEntryNorm("second", "Savings", Nip47WalletConnect.Nip47URINorm("b".repeat(64), NormalizedRelayUrl("wss://nwc.example/"), secret = "c".repeat(64))))
        private val PREIMAGE = ByteArray(32) { (it + 1).toByte() }

        /** Valid but for its signature of zeros. */
        fun invoice(sats: Long): String {
            val data = ArrayList<Byte>()
            val now = TimeUtils.now()
            for (i in 6 downTo 0) data.add(((now shr (5 * i)) and 31).toByte())
            data.addAll(listOf(1, 1, 20))
            data.addAll(Bech32.eight2five(sha256(PREIMAGE)))
            repeat(104) { data.add(0) }
            return Bech32.encode("lnbc${sats * 10}n", data, Bech32.Encoding.Bech32)
        }
    }
}
