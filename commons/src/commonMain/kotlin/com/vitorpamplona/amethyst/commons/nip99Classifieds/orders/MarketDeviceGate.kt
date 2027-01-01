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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.WeakReference
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex

/**
 * What every [MarketDeviceStore] of one account shares in this process: one payment at a time, one
 * write at a time, and what the others know. An account logged out in the middle of a payment and
 * logged in again has a second store while the first still pays.
 */
internal class MarketDeviceGate {
    val paying = Mutex()
    val writing = Mutex()

    /** The order a payment, a receipt or a check is under way for. */
    val running = MutableStateFlow<OrderKey?>(null)

    /** Ecash taken back while the app is open: a failed chat bubble may still hold its receipt. Guarded by [writing]. */
    var returned = emptySet<String>()

    /** How each order's payment stood when a store was last done with it. Guarded by [paying]. */
    val last = HashMap<OrderKey, Seen>()

    class Seen(
        val by: MutableStateFlow<MarketDeviceState>,
        val record: OrderPaymentRecord?,
    )

    companion object {
        private val lock = KmpLock()
        private val byAccount = HashMap<HexKey, MarketDeviceGate>()
        private var byState = emptyList<Pair<WeakReference<MutableStateFlow<MarketDeviceState>>, MarketDeviceGate>>()

        /** The gate of [state]; one [account] has one for all its states. */
        fun of(
            state: MutableStateFlow<MarketDeviceState>,
            account: HexKey?,
        ): MarketDeviceGate =
            lock.withLock {
                byState = byState.filter { it.first.get() != null }
                val known = byState.firstOrNull { it.first.get() === state }?.second
                val gate = known ?: account?.let { byAccount.getOrPut(it) { MarketDeviceGate() } } ?: MarketDeviceGate()
                if (known == null) {
                    byState = byState + (WeakReference(state) to gate)
                }
                gate
            }
    }
}
