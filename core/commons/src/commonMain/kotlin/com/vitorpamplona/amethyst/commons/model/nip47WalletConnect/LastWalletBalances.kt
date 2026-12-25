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
package com.vitorpamplona.amethyst.commons.model.nip47WalletConnect

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The last balance each NWC wallet reported, by wallet id, for as long as the account is loaded.
 * Every wallet screen opens on it instead of an empty balance while the wallet is asked again, and
 * a payment comes off it as soon as the wallet says it went through.
 */
class LastWalletBalances {
    private val _sats = MutableStateFlow<Map<String, Long>>(emptyMap())
    val sats: StateFlow<Map<String, Long>> = _sats.asStateFlow()

    fun get(walletId: String): Long? = _sats.value[walletId]

    /** What the wallet itself reported. */
    fun reported(
        walletId: String,
        sats: Long,
    ) = _sats.update { it + (walletId to sats) }

    /** A payment of [sats] the wallet confirmed, before it is asked for the new balance. */
    fun spent(
        walletId: String,
        sats: Long,
    ) = _sats.update { current ->
        val before = current[walletId] ?: return@update current
        current + (walletId to (before - sats).coerceAtLeast(0))
    }
}
