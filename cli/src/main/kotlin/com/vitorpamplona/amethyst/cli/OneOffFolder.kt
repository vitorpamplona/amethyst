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

import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.quartz.utils.Log
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.UserPrincipal
import java.util.concurrent.ConcurrentHashMap

/**
 * The temporary folder a run with a [OneOffKey] uses as its account folder. A verb that loads the account
 * keeps secrets in it, so it must go even when the run could not delete it (`kill -9`, a power cut):
 * the run holds a lock in the folder, which the system lets go of when the process dies, and [sweep]
 * deletes the folders whose lock is free. A process id would not do: containers can share a `/tmp`, and
 * each has its own ids.
 */
class OneOffFolder : AutoCloseable {
    val dir: File = Files.createTempDirectory(PREFIX).toFile().also(SecureFileIO::secureMkdirs)
    private val lock: FileChannel?

    init {
        open.add(dir.toPath())
        lock = hold(dir.toPath().resolve(LOCK))
    }

    private fun hold(file: Path): FileChannel? {
        val channel = FileChannel.open(file, CREATE_NEW, WRITE)
        try {
            if (channel.tryLock() != null) return channel
        } catch (e: IOException) {
            Log.d(TAG) { "this file system has no locks: ${e.message}" }
        }
        // Without a lock the file would only say that nobody holds it. Without the file, no run touches the folder.
        channel.close()
        Files.deleteIfExists(file)
        return null
    }

    override fun close() {
        lock?.close()
        if (!FileSystem.SYSTEM.deleteRecursivelyQuietly(dir.toOkioPath())) System.err.println("warning: could not delete the temporary folder ${dir.path}")
        open.remove(dir.toPath())
    }

    companion object {
        private const val TAG = "OneOffFolder"
        private const val PREFIX = "amy-"
        private const val LOCK = "in-use"
        private val NAME = Regex("amy-\\d+")

        /** A lock file younger than this may be one its run has made and not locked yet. */
        private const val SETTLED_MS = 60_000L

        /** The folders of this process: opening and closing a second channel on their lock would let go of it. */
        private val open: MutableSet<Path> = ConcurrentHashMap.newKeySet()

        /** Deletes what runs of this user that are dead left in [parent]. */
        fun sweep(parent: File = File(System.getProperty("java.io.tmpdir"))) {
            val found = parent.list { _, name -> NAME.matches(name) }.orEmpty().map { File(parent, it).toPath() } - open
            if (found.isEmpty()) return
            val me = whoWritesTo(parent) ?: return
            found.forEach { folder ->
                try {
                    if (Files.isDirectory(folder, NOFOLLOW_LINKS) && Files.getOwner(folder, NOFOLLOW_LINKS) == me) deleteIfAbandoned(folder)
                } catch (e: IOException) {
                    Log.d(TAG) { "left $folder alone: ${e.message}" }
                }
            }
        }

        /** The owner of a file this process makes: `user.name` is a guess in a container, and has no domain on Windows. */
        private fun whoWritesTo(parent: File): UserPrincipal? =
            try {
                val probe = Files.createTempFile(parent.toPath(), "amy", null)
                Files.getOwner(probe).also { Files.delete(probe) }
            } catch (e: IOException) {
                Log.d(TAG) { "could not make a file in $parent: ${e.message}" }
                null
            }

        private fun deleteIfAbandoned(folder: Path) {
            val file = folder.resolve(LOCK)
            if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) return
            if (System.currentTimeMillis() - Files.getLastModifiedTime(file, NOFOLLOW_LINKS).toMillis() < SETTLED_MS) return
            FileChannel.open(file, setOf(WRITE, NOFOLLOW_LINKS)).use { channel ->
                val free =
                    try {
                        channel.tryLock() != null
                    } catch (e: OverlappingFileLockException) {
                        false
                    }
                if (free && !FileSystem.SYSTEM.deleteRecursivelyQuietly(folder.toOkioPath())) Log.w(TAG) { "could not delete $folder, left by a run that was killed" }
            }
        }
    }
}
