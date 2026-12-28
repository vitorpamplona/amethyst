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
package com.vitorpamplona.amethyst.commons.util

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap

private const val POLL_MS = 25L

/** A JVM can hold a file's lock only once, so callers inside this process queue here first. */
private val inProcess = ConcurrentHashMap<String, Mutex>()

/**
 * Taken on the caller's thread, like the small file writes it guards: without contention there is no
 * suspension, so a caller cancelled halfway still writes down what it did.
 */
actual suspend fun <T> withCrossProcessLock(
    lockFile: Path,
    block: suspend () -> T,
): T {
    val file = lockFile.toNioPath().toAbsolutePath().normalize()
    return inProcess.computeIfAbsent(file.toString()) { Mutex() }.withLock {
        val channel = openOrNull(file) ?: return@withLock block()
        // Closing the channel lets go of its lock.
        channel.use {
            // Polled: a blocking lock() is out of reach of a cancellation.
            while (!tryLock(it)) delay(POLL_MS)
            block()
        }
    }
}

private fun openOrNull(file: java.nio.file.Path): FileChannel? =
    try {
        file.parent?.let { Files.createDirectories(it) }
        FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    } catch (e: IOException) {
        Log.w("CrossProcessLock", "could not open $file", e)
        null
    }

/** True once held, and also where the file system keeps no locks: waiting would never end. */
private fun tryLock(channel: FileChannel): Boolean =
    try {
        channel.tryLock() != null
    } catch (e: IOException) {
        Log.w("CrossProcessLock", "this file system has no locks", e)
        true
    }
