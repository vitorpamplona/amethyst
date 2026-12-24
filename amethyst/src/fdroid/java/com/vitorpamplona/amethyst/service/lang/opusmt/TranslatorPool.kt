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
package com.vitorpamplona.amethyst.service.lang.opusmt

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * The loaded models, shared by translations that run at the same time. A model is opened once per
 * key, kept for later calls up to [capacity] models (least recently used goes first), and closed
 * only when no call is using it: closing an ONNX session while `OrtSession.run` uses it on another
 * thread is a native use-after-free (SIGSEGV). A model that is evicted or [retire]d while in use
 * leaves the pool at once, so no new call gets it, and closes when its last user is done; until
 * then the pool can hold more than [capacity] models for a moment.
 */
class TranslatorPool<T : AutoCloseable>(
    private val capacity: Int,
) {
    private class Entry<T>(
        val value: T,
    ) {
        var users = 0
        var retired = false
    }

    private val lock = Any()

    // Access order, so iteration starts at the least recently used model.
    private val entries = LinkedHashMap<String, Entry<T>>(16, 0.75f, true)

    // Opening a model takes seconds; callers that need the same one wait for a single open.
    private val opening = ConcurrentHashMap<String, Mutex>()

    /** Runs [block] with the model for [key], opening it with [open] when the pool doesn't hold it. */
    suspend fun <R> use(
        key: String,
        open: () -> T,
        block: suspend (T) -> R,
    ): R {
        val entry = acquire(key, open)
        try {
            return block(entry.value)
        } finally {
            release(entry)
        }
    }

    /** Takes every model whose key matches [which] out of the pool; each closes once it is idle. */
    fun retire(which: (String) -> Boolean) {
        val idle = ArrayList<T>()
        synchronized(lock) {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val (key, entry) = iterator.next()
                if (!which(key)) continue
                iterator.remove()
                retireLocked(entry, idle)
            }
        }
        idle.forEach { it.close() }
    }

    /** Keys of the models held for reuse, least recently used first. */
    fun keys(): List<String> = synchronized(lock) { entries.keys.toList() }

    private suspend fun acquire(
        key: String,
        open: () -> T,
    ): Entry<T> {
        reuse(key)?.let { return it }
        return opening.getOrPut(key) { Mutex() }.withLock {
            reuse(key) ?: add(key, open())
        }
    }

    private fun reuse(key: String): Entry<T>? =
        synchronized(lock) {
            entries[key]?.also { it.users++ }
        }

    private fun add(
        key: String,
        value: T,
    ): Entry<T> {
        val created = Entry(value).also { it.users = 1 }
        val idle = ArrayList<T>()
        synchronized(lock) {
            entries.remove(key)?.let { retireLocked(it, idle) }
            entries[key] = created
            val iterator = entries.entries.iterator()
            while (entries.size > capacity && iterator.hasNext()) {
                val entry = iterator.next().value
                if (entry === created) continue
                iterator.remove()
                retireLocked(entry, idle)
            }
        }
        idle.forEach { it.close() }
        return created
    }

    private fun release(entry: Entry<T>) {
        val close =
            synchronized(lock) {
                entry.users--
                entry.retired && entry.users == 0
            }
        if (close) entry.value.close()
    }

    private fun retireLocked(
        entry: Entry<T>,
        idle: MutableList<T>,
    ) {
        entry.retired = true
        if (entry.users == 0) idle.add(entry.value)
    }
}
