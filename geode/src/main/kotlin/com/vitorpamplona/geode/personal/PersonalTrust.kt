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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkIndex
import kotlin.concurrent.Volatile

/**
 * Who may write to the owner's inbox besides the owner: the people they follow, and everyone
 * their NIP-85 trust provider ranks at [minRank] or above. Read on every write from someone else,
 * so both sets are swapped whole and read without a lock.
 *
 * Only a complete provider set counts ([network] is null until one has arrived): a half-downloaded
 * network would turn away people it simply hasn't reached yet.
 */
class PersonalTrust(
    val owner: HexKey,
    val minRank: Int,
) {
    @Volatile
    var follows: Set<HexKey> = emptySet()

    @Volatile
    var network: TrustNetworkIndex? = null

    fun isTrusted(pubkey: HexKey): Boolean = pubkey == owner || pubkey in follows || network?.passes(pubkey, minRank) == true
}
