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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.NdjsonImportExport
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.Writer
import java.nio.file.Files
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFileAttributeView
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Events as NDJSON, one per line: a file, gzipped or not, or `-` for stdin. [open] reads it to the
 * end and fails on the first line that is not an event, so an import either starts with a good file
 * or does not start: the store commits as it goes, and a bad line halfway would leave half behind.
 */
class EventsFile private constructor(
    private val file: File,
    private val name: String,
    private val temporary: Boolean,
) : AutoCloseable {
    /** Puts every event into [store]. With [verify] one whose id or signature is wrong is counted `invalid` and left out. */
    suspend fun importInto(
        store: IEventStore,
        verify: Boolean,
    ): NdjsonImportExport.ImportStats = reader().use { NdjsonImportExport.import(store, it.lineSequence(), verify) }

    private fun reader(): BufferedReader {
        val input = BufferedInputStream(file.inputStream(), BUFFER)
        input.mark(GZIP_MAGIC.size)
        val magic = input.readNBytes(GZIP_MAGIC.size)
        input.reset()
        return (if (magic.contentEquals(GZIP_MAGIC)) GZIPInputStream(input, BUFFER) else input).bufferedReader()
    }

    private fun requireEvents() {
        var number = 0
        reader().use { reader ->
            reader.forEachLine { line ->
                number++
                if (line.isNotBlank() && runCatching { Event.fromJson(line) }.isFailure) throw BadArgs("$name line $number is not a Nostr event")
            }
        }
    }

    override fun close() {
        if (temporary && !file.delete() && file.exists()) Log.w(TAG) { "could not delete $file" }
    }

    companion object {
        private const val TAG = "EventsFile"
        private const val STDIN = "-"
        private const val BUFFER = 1 shl 16
        private val GZIP_MAGIC = byteArrayOf(0x1f, 0x8b.toByte())

        fun open(source: String): EventsFile {
            val events =
                if (source == STDIN) {
                    // Checked and then imported, so read twice. A temp file is the owner's only.
                    val spool = Files.createTempFile("amy-events", ".ndjson").toFile()
                    // For a Ctrl-C, which skips [close].
                    spool.deleteOnExit()
                    EventsFile(spool, "stdin", temporary = true).also { opened ->
                        opened.closeOnFailure { spool.outputStream().use { System.`in`.copyTo(it) } }
                    }
                } else {
                    val file = File(source)
                    if (!file.isFile || !file.canRead()) throw BadArgs("cannot read $source")
                    EventsFile(file, source, temporary = false)
                }
            events.closeOnFailure { events.requireEvents() }
            return events
        }

        private inline fun EventsFile.closeOnFailure(work: () -> Unit) {
            try {
                work()
            } catch (e: Exception) {
                close()
                throw e
            }
        }

        /** What an import did, as a result reports it. `rejected` is mostly events the store already had. */
        fun asResult(stats: NdjsonImportExport.ImportStats): Map<String, Any?> =
            linkedMapOf(
                "read" to stats.read,
                "imported" to stats.imported,
                "rejected" to stats.rejected,
                "invalid" to stats.invalid,
                "failed" to stats.failed,
            )

        /**
         * Writes the events of [store] that [filters] match to [target], gzipped when it ends in `.gz`. A file is replaced only once the whole of it is
         * written, and keeps its permissions; through a link, the file it points to. Anything else (a
         * fifo, `/dev/null`, `>(gzip)`) is written to as it is.
         */
        suspend fun export(
            store: IEventStore,
            target: File,
            filters: List<Filter> = listOf(Filter()),
        ): Long {
            val gzip = target.name.endsWith(".gz")
            if (target.isDirectory) throw BadArgs("$target is a directory")
            val path = target.absoluteFile.toPath()
            val exists = Files.exists(path)
            if (Files.isSymbolicLink(path) && !exists) throw BadArgs("$target is a link to a file that does not exist")
            if (exists && !Files.isRegularFile(path)) return writer(path, gzip, StandardOpenOption.WRITE).use { write(store, filters, it) }
            val file = if (exists) path.toRealPath() else path
            val folder = file.parent
            if (folder == null || !Files.isDirectory(folder)) throw BadArgs("no such directory: $folder")
            val temp = Files.createTempFile(folder, ".${file.fileName}.", ".tmp")
            try {
                val count = writer(temp, gzip).use { write(store, filters, it) }
                if (exists) copyPermissions(file, temp)
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
                return count
            } finally {
                val _ = Files.deleteIfExists(temp)
            }
        }

        private fun writer(
            path: Path,
            gzip: Boolean,
            vararg options: OpenOption,
        ): Writer {
            val out = Files.newOutputStream(path, *options)
            return (if (gzip) GZIPOutputStream(out, BUFFER) else out).bufferedWriter()
        }

        private suspend fun write(
            store: IEventStore,
            filters: List<Filter>,
            out: Appendable,
        ): Long {
            var count = 0L
            val line = StringBuilder()
            store.rawQuery(filters) { event ->
                line.clear()
                event.appendJsonObjectTo(line)
                out.append(line).append('\n')
                count++
            }
            return count
        }

        private fun copyPermissions(
            from: Path,
            to: Path,
        ) {
            // Null where files have none (Windows).
            val existing = Files.getFileAttributeView(from, PosixFileAttributeView::class.java) ?: return
            val _ = Files.setPosixFilePermissions(to, existing.readAttributes().permissions())
        }

        /** The same to stdout, as bare events, until its reader leaves. Returns how many. */
        suspend fun exportToStdout(
            store: IEventStore,
            filters: List<Filter> = listOf(Filter()),
        ): Long {
            var count = 0L
            val _ =
                Output.whileOpen {
                    val running = currentCoroutineContext().job
                    store.query<Event>(filters) { event ->
                        running.ensureActive()
                        Output.bare(event)
                        if (!Output.isClosed) count++
                    }
                }
            return count
        }
    }
}
