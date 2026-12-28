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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.CliFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap

/**
 * The lock between amy processes over one set of group state files (an account's Marmot stores, or
 * its cordn ones).
 *
 * The group managers read their state once and write it back after every change, so two processes
 * holding it at once overwrite each other's ratchets, and the one that read first goes on with an
 * epoch the group has left. A one-shot command takes this before it reads the state and keeps it
 * until it has written it. One that keeps running takes it for each pass only: [release], then
 * [resume], which says whether another process changed the files meanwhile. Then what this one
 * holds in memory is stale, and only a new Context may go on.
 *
 * An OS file lock, which the kernel drops when the process exits, so a crashed run never leaves it
 * held.
 */
class GroupStateLock(
    file: File,
    private val waitMs: Long = WAIT_MS,
    /** The files the lock guards, to see whether they changed. */
    private val guarded: () -> List<File>,
) {
    private val file = file.absoluteFile.normalize()
    private val mutex = Mutex()

    @Volatile
    private var channel: FileChannel? = null
    private var leftAs: Map<String, Pair<Long, Long>>? = null

    /** Whether another process changed the files after this one read them. */
    @Volatile
    var isStale = false
        private set

    /**
     * Takes the lock, waiting for another command to finish; at once when it is already held.
     * Throws [CliFailure] `busy` after [waitMs], and `state_changed` when this process's copy of
     * the state is stale: writing it would undo the other command's work.
     */
    suspend fun acquire() {
        if (!resume()) throw CliFailure("state_changed", "another amy command changed this account's groups meanwhile; run this command again")
    }

    /** Takes the lock again after [release]. False when the files changed meanwhile ([isStale]). */
    suspend fun resume(): Boolean =
        mutex.withLock {
            if (channel == null) {
                channel = lockFile()
                leftAs?.let { if (it != fingerprint()) isStale = true }
            }
            !isStale
        }

    /** Lets other commands in. Everything read or changed must be on disk by now. */
    fun release() {
        val held = channel ?: return
        leftAs = fingerprint()
        channel = null
        try {
            held.close()
        } finally {
            HELD.remove(file.path)
        }
    }

    private fun fingerprint(): Map<String, Pair<Long, Long>> =
        guarded()
            .flatMap { root -> root.walkTopDown().filter { it.isFile } }
            .associate { it.path to (it.lastModified() to it.length()) }

    private suspend fun lockFile(): FileChannel {
        val deadline = System.currentTimeMillis() + waitMs
        // The JVM can hold a file's lock only once, so contexts of one process take turns here first.
        while (!HELD.add(file.path)) waitOrGiveUp(deadline)
        var open: FileChannel? = null
        var locked = false
        try {
            withContext(Dispatchers.IO) {
                file.parentFile?.let { dir -> if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) error("could not create $dir") }
                open = FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            }
            val opened = checkNotNull(open)
            // Polled, not `lock()`: that blocks a thread no cancellation can reach.
            while (withContext(Dispatchers.IO) { opened.tryLock() } == null) waitOrGiveUp(deadline)
            locked = true
            return opened
        } finally {
            if (!locked) {
                HELD.remove(file.path)
                open?.close()
            }
        }
    }

    private suspend fun waitOrGiveUp(deadline: Long) {
        if (System.currentTimeMillis() >= deadline) {
            throw CliFailure("busy", "another amy command has been using this account's groups for ${waitMs / 1000}s; run this one again when it is done")
        }
        delay(POLL_MS)
    }

    companion object {
        /** How long a command waits for another one: more than a send with a relay that never answers. */
        const val WAIT_MS = 120_000L
        private const val POLL_MS = 50L

        private val HELD: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
