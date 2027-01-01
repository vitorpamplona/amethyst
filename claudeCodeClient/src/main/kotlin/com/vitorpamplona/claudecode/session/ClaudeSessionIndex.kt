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
package com.vitorpamplona.claudecode.session

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * What [ClaudeSessionStore] read of each session file, kept in [file] between runs, so that a launch
 * doesn't read a history of hundreds of megabytes again for its titles. Only a cache: one that is
 * missing, unreadable or of another [VERSION] means the files are read. It holds the user's prompts,
 * as the session files do, so only the user can read it.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ClaudeSessionIndex(
    private val file: File,
) {
    @Serializable
    data class Entry(
        val path: String,
        val length: Long,
        val modified: Long,
        val scan: ClaudeSessionStore.Scan,
    )

    @Serializable
    private data class Saved(
        val version: Int,
        val files: List<Entry>,
    )

    fun load(): Map<String, Entry> {
        deleteAbandonedParts()
        return read()
    }

    /** What [save] was writing when the app was killed: it holds prompts too, and nothing else removes it. */
    private fun deleteAbandonedParts() {
        val old = System.currentTimeMillis() - ABANDONED_AFTER_MS
        file.absoluteFile.parentFile
            ?.listFiles { it.name.startsWith(file.name) && it.name.endsWith(PART) && it.lastModified() < old }
            ?.forEach { part ->
                try {
                    Files.deleteIfExists(part.toPath())
                } catch (_: IOException) {
                    // Another run tries again.
                }
            }
    }

    private fun read(): Map<String, Entry> =
        try {
            if (!file.isFile) {
                emptyMap()
            } else {
                val saved = file.inputStream().buffered().use { json.decodeFromStream<Saved>(it) }
                if (saved.version == VERSION) saved.files.associateBy { it.path } else emptyMap()
            }
        } catch (_: IOException) {
            emptyMap()
        } catch (_: SerializationException) {
            emptyMap()
        }

    /** Replaces what is saved. A failed write only costs the next run its head start. */
    fun save(entries: List<Entry>) {
        val folder = file.absoluteFile.parentFile
        try {
            Files.createDirectories(folder.toPath())
            // Made readable by its owner alone, everywhere but on Windows, where the profile is.
            val part = Files.createTempFile(folder.toPath(), file.name, PART)
            try {
                Files.newOutputStream(part).buffered().use { json.encodeToStream(Saved(VERSION, entries), it) }
                Files.move(part, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(part)
            }
        } catch (_: IOException) {
            return
        }
    }

    private companion object {
        /** Goes up when what a scan keeps of a line changes, so older answers aren't served. */
        const val VERSION = 1

        const val PART = ".part"

        // Longer than any write takes: another running app may be writing one now.
        const val ABANDONED_AFTER_MS = 60L * 60 * 1000

        val json = Json { ignoreUnknownKeys = true }
    }
}
