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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.parseBigDecimalOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What one bitcoin costs in [currency], who said so and when it was read. The buyer sees all three. */
@Immutable
class ExchangeRate(
    val currency: String,
    val pricePerBtc: BigDecimal,
    val source: String,
    val time: Long,
)

sealed interface ExchangeRateLookup {
    class Found(
        val rate: ExchangeRate,
    ) : ExchangeRateLookup

    /** The source has no price in this currency: only the seller can say what it is in sats. */
    data object Unsupported : ExchangeRateLookup

    /** The source did not answer. Worth another try. */
    data object Unavailable : ExchangeRateLookup
}

/** Asked only for a currency that is not bitcoin itself, in [MarketMoney]'s spelling. */
fun interface ExchangeRates {
    suspend fun rateOf(currency: String): ExchangeRateLookup
}

/**
 * mempool.space's bitcoin price. [transport] is the app's HTTP for money, so its Tor setting
 * applies. One answer serves for five minutes: a checkout asks for nothing it already knows.
 */
class MempoolExchangeRates(
    private val transport: LnurlHttpTransport,
    private val now: () -> Long = TimeUtils::now,
) : ExchangeRates {
    private class Prices(
        val byCurrency: Map<String, BigDecimal>,
        val readAt: Long,
    )

    private val mutex = Mutex()
    private var latest: Prices? = null

    override suspend fun rateOf(currency: String): ExchangeRateLookup {
        val prices =
            mutex.withLock {
                val held = latest?.takeIf { now() - it.readAt in 0 until KEEP_SECONDS }
                held ?: fetch()?.also { latest = it }
            } ?: return ExchangeRateLookup.Unavailable
        val price = prices.byCurrency[currency] ?: return ExchangeRateLookup.Unsupported
        return ExchangeRateLookup.Found(ExchangeRate(currency, price, SOURCE, prices.readAt))
    }

    private suspend fun fetch(): Prices? =
        try {
            val answer = transport.get(URL)
            if (answer.isSuccessful) parse(answer.body) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ExchangeRates", "No bitcoin price from $SOURCE", e)
            null
        }

    private fun parse(body: String): Prices? {
        val json = Json.parseToJsonElement(body) as? JsonObject ?: return null
        // The source writes -1 for a price it doesn't have.
        val prices =
            json.entries
                .mapNotNull { (code, value) ->
                    if (code.length != 3) return@mapNotNull null
                    val price = (value as? JsonPrimitive)?.content?.let { parseBigDecimalOrNull(it) }?.takeIf { it.signum() > 0 }
                    price?.let { code to it }
                }.toMap()
        return if (prices.isEmpty()) null else Prices(prices, now())
    }

    companion object {
        const val SOURCE = "mempool.space"
        private const val URL = "https://mempool.space/api/v1/prices"
        private const val KEEP_SECONDS = 5 * 60L
    }
}
