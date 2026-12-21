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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nipBCOnchainZaps.verify.OnchainZapVerifier
import com.vitorpamplona.quartz.nipBCOnchainZaps.verify.VerifiedOnchainZap
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * On-chain zaps (NIP-BC) from outside the owner's web of trust wait here until their transaction
 * is found paying the owner. [hold] keeps one in [pending], its own store, so a restart doesn't
 * lose it; every [everyMs] a sweep looks each up with [verifier] and:
 *
 *  - confirmed: hands it to [publish] (the inbox's ingest, so live subscribers get it), then drops it;
 *  - paying the owner but unconfirmed: keeps it, unless older than [maxAgeSeconds];
 *  - not paying the owner, or no such transaction: drops it;
 *  - the lookup failed: keeps it for the next sweep.
 */
class OnchainQuarantine(
    private val pending: IEventStore,
    private val verifier: OnchainZapVerifier,
    private val publish: suspend (Event) -> Boolean,
    private val everyMs: Long = 60_000,
    private val maxAgeSeconds: Long = 7 * 24 * 3600,
) {
    private lateinit var scope: CoroutineScope

    fun start(scope: CoroutineScope): Job {
        this.scope = scope
        return scope.launch {
            while (true) {
                try {
                    sweep()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "sweep failed", e)
                }
                delay(everyMs)
            }
        }
    }

    fun hold(event: Event) {
        scope.launch { pending.insert(event) }
    }

    suspend fun sweep() {
        val now = TimeUtils.now()
        for (zap in pending.query<OnchainZapEvent>(Filter(kinds = listOf(OnchainZapEvent.KIND)))) {
            val verdict =
                try {
                    verifier.verify(zap)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "could not look up ${zap.txid()}", e)
                    continue
                }
            val done =
                when (verdict) {
                    is VerifiedOnchainZap.Confirmed -> {
                        if (!publish(zap)) Log.w(TAG) { "inbox refused verified on-chain zap ${zap.id}" }
                        true
                    }

                    is VerifiedOnchainZap.Pending -> {
                        now - zap.createdAt > maxAgeSeconds
                    }

                    is VerifiedOnchainZap.Rejected -> {
                        true
                    }
                }
            if (done) pending.delete(Filter(ids = listOf(zap.id)))
        }
    }

    companion object {
        private const val TAG = "OnchainQuarantine"
    }
}
