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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * What the app already knows and writes into the server's `[personal]` section: whose server it
 * is, and the web of trust that lets others into the inbox. Checked here because each value goes
 * into a file on the machine: only hex keys, a plain relay address and a number get through.
 */
data class PersonalServerSettings(
    val owner: HexKey,
    val trustProvider: HexKey? = null,
    val trustRelay: String? = null,
    val minRank: Int = 5,
) {
    init {
        require(HEX.matches(owner)) { "owner must be a 64-character hex key" }
        require(trustProvider == null || HEX.matches(trustProvider)) { "trust provider must be a 64-character hex key" }
        require(trustRelay == null || RELAY.matches(trustRelay)) { "trust relay must be a plain ws:// or wss:// address" }
        require((trustProvider == null) == (trustRelay == null)) { "trust provider and relay go together" }
        require(minRank in 0..100) { "minimum rank is 0 to 100" }
    }

    companion object {
        private val HEX = Regex("^[0-9a-f]{64}$")
        private val RELAY = Regex("^wss?://[A-Za-z0-9.\\-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~\\-/]*)?$")
    }
}
