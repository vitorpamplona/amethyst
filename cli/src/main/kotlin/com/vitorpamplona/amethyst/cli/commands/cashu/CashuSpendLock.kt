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
package com.vitorpamplona.amethyst.cli.commands.cashu

import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.stores.FileCashuKeysetCounterStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap

/**
 * The account's cross-process Cashu spend lock, `<account>/cashu.lock`.
 *
 * `CashuSpender`'s per-mint mutex lives in one process, but amy runs one process per command,
 * so two `amy cashu send …` started together would each snapshot the same proofs and one would
 * fail "proofs already spent" (or both would race the change). Every amy step that spends the
 * account's proofs runs under this OS file lock, which the kernel drops when the process exits,
 * so a crashed run never leaves it held.
 *
 * A JVM can hold a file's lock only once (a second `lock()` throws
 * `OverlappingFileLockException`), so callers inside one process queue on a [Mutex] per file
 * first and only one of them takes the OS lock at a time.
 */
internal object CashuSpendLock {
    const val FILE_NAME = "cashu.lock"

    private val inProcess = ConcurrentHashMap<String, Mutex>()

    fun fileFor(dataDir: DataDir): File = File(dataDir.root, FILE_NAME)

    suspend fun requireReadable(dataDir: DataDir) = FileCashuKeysetCounterStore.forFile(dataDir.cashuFile).requireReadable()

    /** Fails with `unreadable_file` before anything starts when the wallet's files don't read. */
    suspend fun <T> withLock(
        dataDir: DataDir,
        block: suspend () -> T,
    ): T =
        withLock(fileFor(dataDir)) {
            requireReadable(dataDir)
            block()
        }

    /** Runs [block] while holding the exclusive OS lock on [file], waiting for any other holder. */
    suspend fun <T> withLock(
        file: File,
        block: suspend () -> T,
    ): T {
        val canonical = file.absoluteFile.normalize()
        return inProcess.computeIfAbsent(canonical.path) { Mutex() }.withLock {
            val channel =
                withContext(Dispatchers.IO) {
                    canonical.parentFile?.let { dir -> if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) error("could not create $dir") }
                    FileChannel.open(canonical.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
                }
            try {
                // Polled, not `channel.lock()`: that blocks an IO thread no cancellation can reach,
                // so a cancelled or timed-out verb would hang until the other process let go.
                val lock = acquire(channel)
                try {
                    block()
                } finally {
                    // Plain calls, not withContext: a cancelled block must still let go.
                    lock.release()
                }
            } finally {
                // Also drops a lock taken just as the wait was cancelled.
                channel.close()
            }
        }
    }

    /** Takes [channel]'s exclusive lock, trying again every [POLL_MS] while another process holds it. */
    private suspend fun acquire(channel: FileChannel): FileLock {
        while (true) {
            withContext(Dispatchers.IO) { channel.tryLock() }?.let { return it }
            delay(POLL_MS)
        }
    }

    private const val POLL_MS = 50L
}
