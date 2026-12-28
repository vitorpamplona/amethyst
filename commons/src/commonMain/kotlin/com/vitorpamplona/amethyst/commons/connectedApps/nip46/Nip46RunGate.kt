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
package com.vitorpamplona.amethyst.commons.connectedApps.nip46

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest

/**
 * What this run of the signer lets its clients do, over what the ledger remembers of them.
 *
 * The ledger outlives a run: a client trusted once keeps that trust, and a front end whose user
 * narrows one run (`amy bunker --perms`) can't express that there. The gate is asked for every
 * operation, and its answer replaces the ledger's ALLOW or ASK; a ledger DENY stays final.
 */
fun interface Nip46RunGate {
    /** May [clientPubKey] do [request] in this run? Null leaves it to the ledger. */
    suspend fun allows(
        clientPubKey: HexKey,
        request: BunkerRequest,
    ): Boolean?

    companion object {
        /** Refuses every operation: the gate of a signer that is shutting down. */
        val DENY_ALL = Nip46RunGate { _, _ -> false }
    }
}
