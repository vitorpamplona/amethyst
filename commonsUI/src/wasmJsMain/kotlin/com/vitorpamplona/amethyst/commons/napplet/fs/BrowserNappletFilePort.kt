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
package com.vitorpamplona.amethyst.commons.napplet.fs

import com.vitorpamplona.amethyst.commons.ui.platform.BrowserFile
import com.vitorpamplona.amethyst.commons.ui.platform.SaveChoice
import com.vitorpamplona.amethyst.commons.ui.platform.SaveTarget
import com.vitorpamplona.amethyst.commons.ui.platform.askWhereToSave
import com.vitorpamplona.amethyst.commons.ui.platform.downloadFile
import com.vitorpamplona.amethyst.commons.ui.platform.pickBrowserFiles
import com.vitorpamplona.amethyst.commons.ui.platform.readBytes
import com.vitorpamplona.amethyst.commons.ui.platform.write

/**
 * NAP-FS in a browser: its file dialog to open, its "save as" dialog to save. Without such a dialog
 * (Firefox, Safari, phones) each write is one more download. A picked file can be read, never written.
 * One port per session, so what a launch picked goes with it.
 */
class BrowserNappletFilePort : NappletFilePort {
    private class Picked(
        val name: String,
        val source: BrowserFile?,
        val target: SaveTarget?,
        // What a save wrote so far, or the picked file once read.
        var content: ByteArray?,
    )

    private val picked = HashMap<String, Picked>()

    override suspend fun pickOpen(
        options: NappletFsPickOptions,
        multiple: Boolean,
    ): List<NappletPickedFile>? {
        val accept = options.accept.mapNotNull { it.token() }
        // One hint the browser wouldn't know must not hide the files it stood for.
        val filter = if (accept.isEmpty() || accept.size < options.accept.size) listOf("*/*") else accept
        val files = pickBrowserFiles(filter, multiple).ifEmpty { return null }
        return files.map { file -> NappletPickedFile(remember(Picked(file.name, file, null, null)), file.name, file.size.toLong()) }
    }

    override suspend fun pickSave(options: NappletFsPickOptions): NappletPickedFile? {
        val name = NappletFsPaths.sanitizeName(options.suggestedName ?: "untitled")
        val target =
            when (val choice = askWhereToSave(name)) {
                is SaveChoice.Chosen -> choice.target
                SaveChoice.Canceled -> return null
                SaveChoice.Unsupported -> null
            }
        return NappletPickedFile(remember(Picked(name, null, target, ByteArray(0))), name, writable = true)
    }

    override suspend fun size(handle: String): Long? {
        val file = entryOf(handle)
        return file.source?.size?.toLong() ?: file.content?.size?.toLong()
    }

    override suspend fun read(
        handle: String,
        offset: Long,
        length: Int,
    ): NappletFsChunk {
        val bytes = contentOf(entryOf(handle))
        if (offset >= bytes.size) return NappletFsChunk(ByteArray(0), bytes.size.toLong())
        val end = minOf(offset + length, bytes.size.toLong()).toInt()
        return NappletFsChunk(bytes.copyOfRange(offset.toInt(), end), bytes.size.toLong())
    }

    override suspend fun write(
        handle: String,
        data: ByteArray,
        mode: NappletFsWriteMode,
    ): Long? {
        val file = entryOf(handle)
        if (file.source != null) throw NappletFsException(NappletFsError.PERMISSION_DENIED)
        val old = contentOf(file)
        val new =
            when (mode) {
                NappletFsWriteMode.Replace -> {
                    data
                }

                NappletFsWriteMode.Append -> {
                    old + data
                }

                is NappletFsWriteMode.Patch -> {
                    if (mode.offset + data.size > MAX_BYTES) throw NappletFsException(NappletFsError.TOO_LARGE)
                    val start = mode.offset.toInt()
                    old.copyOf(maxOf(old.size, start + data.size)).also { data.copyInto(it, start) }
                }
            }
        if (new.size > MAX_BYTES) throw NappletFsException(NappletFsError.TOO_LARGE)
        if (file.target == null) {
            downloadFile(file.name, "application/octet-stream", new)
        } else if (file.target.write(new) != null) {
            throw NappletFsException(NappletFsError.IO_ERROR)
        }
        file.content = new
        return new.size.toLong()
    }

    private suspend fun contentOf(file: Picked): ByteArray {
        file.content?.let { return it }
        if ((file.source?.size ?: 0.0) > MAX_BYTES) throw NappletFsException(NappletFsError.TOO_LARGE)
        return (file.source?.readBytes() ?: throw NappletFsException(NappletFsError.NOT_FOUND)).also { file.content = it }
    }

    private fun remember(file: Picked): String {
        val handle = "file-${picked.size}"
        picked[handle] = file
        return handle
    }

    private fun entryOf(handle: String): Picked = picked[handle] ?: throw NappletFsException(NappletFsError.NOT_FOUND)

    private companion object {
        /** The page holds the whole file while the app works on it. */
        const val MAX_BYTES = 256 * 1024 * 1024
    }
}
