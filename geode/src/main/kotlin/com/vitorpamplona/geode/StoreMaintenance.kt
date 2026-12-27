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
package com.vitorpamplona.geode

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration

/** What the relay does to its store besides serving it. */
internal object StoreMaintenance {
    /**
     * Opens [store] now. It opens at its first use, so an upgrade of the file, or a file that can't be
     * opened, was found by the first client instead of by the operator.
     */
    suspend fun open(store: IEventStore) {
        val _ = store.count(Filter(ids = listOf("0".repeat(64))))
    }

    /** Runs [task] every [interval], the first time after one. A failure is logged, and the next run tries again. */
    fun every(
        interval: Duration,
        name: String,
        scope: CoroutineScope,
        task: suspend () -> Unit,
    ) = scope.launch {
        while (true) {
            delay(interval)
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("StoreMaintenance", "$name failed", e)
            }
        }
    }
}
