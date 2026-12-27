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
package com.vitorpamplona.amethyst.cli

import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption

/**
 * Keeps a verb that edits a signer's clients (`bunker forget`, `signer logout`, …) from running
 * beside the signer itself, which holds them in memory: the edit would not reach it, and its next
 * write would undo it. Every running signer holds [file] shared, an edit takes it exclusive. The
 * kernel drops the lock when a process exits, so a crashed run leaves nothing held.
 */
class SignerRunLock private constructor(
    private val channel: FileChannel,
) : AutoCloseable {
    override fun close() = channel.close()

    companion object {
        /** Held by a signer for as long as it serves. Waits out an edit in progress. */
        fun serving(file: File): SignerRunLock {
            val channel = open(file)
            val _ = channel.lock(0, Long.MAX_VALUE, true)
            return SignerRunLock(channel)
        }

        /** Held by an edit; fails with `signer_running` when [command] is serving. */
        fun editing(
            file: File,
            command: String,
        ): SignerRunLock {
            val channel = open(file)
            val lock =
                try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                }
            if (lock == null) {
                channel.close()
                throw CliFailure("signer_running", "`$command` is running for this account and would not see the change; stop it first")
            }
            return SignerRunLock(channel)
        }

        private fun open(file: File): FileChannel {
            val dir = file.absoluteFile.parentFile
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) error("could not create $dir")
            return FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
        }
    }
}
