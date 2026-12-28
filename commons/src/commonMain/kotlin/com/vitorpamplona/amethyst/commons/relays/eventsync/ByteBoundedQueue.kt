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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.minusAssign
import kotlin.concurrent.atomics.plusAssign

/**
 * A queue between one sender and one receiver that is full at [maxItems] or at [maxBytes], whichever
 * comes first. A limit in items alone says nothing about memory when an event can be 300 bytes or
 * 300 KB. An item larger than [maxBytes] passes when the queue is empty.
 */
@OptIn(ExperimentalAtomicApi::class)
class ByteBoundedQueue<T : Any>(
    maxItems: Int,
    private val maxBytes: Long,
    /** Called each time an item is taken out. */
    private val onRoom: () -> Unit = {},
    private val bytesOf: (T) -> Long,
) {
    private val items = Channel<T>(maxItems)
    private val room = Channel<Unit>(Channel.CONFLATED)
    private val held = AtomicLong(0)

    /** False when there is no room for [item] now. */
    fun trySend(item: T): Boolean {
        val bytes = bytesOf(item)
        val before = held.load()
        // Only the one sender adds, so room seen here can't be taken by another.
        if (before > 0 && before + bytes > maxBytes) return false
        held += bytes
        if (items.trySend(item).isSuccess) return true
        held -= bytes
        return false
    }

    suspend fun send(item: T) {
        while (!trySend(item)) room.receive()
    }

    /** The next item, or null once the queue is closed and empty. */
    suspend fun receiveOrNull(): T? = items.receiveCatching().getOrNull()?.also(::taken)

    /** [receiveOrNull], or null as soon as [stop] completes. */
    suspend fun receiveOrNull(stop: Deferred<*>): T? {
        if (stop.isCompleted) return null
        return select {
            stop.onAwait { null }
            items.onReceiveCatching { it.getOrNull() }
        }?.also(::taken)
    }

    /** An item that is there already, or null. */
    fun tryReceive(): T? = items.tryReceive().getOrNull()?.also(::taken)

    private fun taken(item: T) {
        held -= bytesOf(item)
        room.trySend(Unit)
        onRoom()
    }

    /** No more is sent; what is in the queue can still be received. */
    fun close() {
        items.close()
    }

    /** Nobody receives any more: a waiting [send] is cancelled. */
    fun cancel() {
        items.cancel()
        room.close(CancellationException("the queue's receiver is gone"))
    }
}
