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
package com.vitorpamplona.amethyst.desktop.napplet

import com.vitorpamplona.amethyst.commons.napplet.fs.NappletFilePort
import com.vitorpamplona.amethyst.commons.napplet.fs.NappletFsChunk
import com.vitorpamplona.amethyst.commons.napplet.fs.NappletFsError
import com.vitorpamplona.amethyst.commons.napplet.fs.NappletFsException
import com.vitorpamplona.amethyst.commons.napplet.fs.NappletFsPaths
import com.vitorpamplona.amethyst.commons.napplet.fs.NappletFsPickOptions
import com.vitorpamplona.amethyst.commons.napplet.fs.NappletFsWriteMode
import com.vitorpamplona.amethyst.commons.napplet.fs.NappletPickedFile
import com.vitorpamplona.amethyst.commons.service.portal.FileFilter
import com.vitorpamplona.amethyst.commons.ui.platform.DesktopFileChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Frame
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * NAP-FS on the desktop: the system's file dialog, and the files it returns. A handle is the chosen
 * file's absolute path, which stays in this process; the napplet sees only its virtual path.
 *
 * A replace writes beside the file and moves it into place, so a failed write leaves the old file
 * ([replace] has the details); an append that fails is cut back to where it started.
 */
class DesktopNappletFilePort(
    /** The dialogs' owner, so they open over the napplet's window; null centers them on screen. */
    private val owner: () -> Frame? = { null },
) : NappletFilePort {
    override suspend fun pickOpen(
        options: NappletFsPickOptions,
        multiple: Boolean,
    ): List<NappletPickedFile>? {
        val files = DesktopFileChooser.openFiles(options.description.orEmpty(), multiple, fileFilter(options), owner)
        if (files.isEmpty()) return null
        return files.map { NappletPickedFile(it.absolutePath, it.name, it.length(), it.canWrite()) }
    }

    override suspend fun pickSave(options: NappletFsPickOptions): NappletPickedFile? {
        val suggested = options.suggestedName?.let { NappletFsPaths.sanitizeName(it) }
        val file = DesktopFileChooser.saveFile(options.description.orEmpty(), suggested, owner = owner) ?: return null
        return NappletPickedFile(file.absolutePath, file.name, writable = true)
    }

    override suspend fun size(handle: String): Long? =
        withContext(Dispatchers.IO) {
            val file = File(handle)
            if (!file.isFile) throw NappletFsException(NappletFsError.NOT_FOUND)
            file.length()
        }

    override suspend fun read(
        handle: String,
        offset: Long,
        length: Int,
    ): NappletFsChunk =
        withContext(Dispatchers.IO) {
            guard {
                RandomAccessFile(handle, "r").use { file ->
                    val size = file.length()
                    if (offset >= size) return@use NappletFsChunk(ByteArray(0), size)
                    val buffer = ByteArray(minOf(length.toLong(), size - offset).toInt())
                    file.seek(offset)
                    file.readFully(buffer)
                    NappletFsChunk(buffer, size)
                }
            }
        }

    override suspend fun write(
        handle: String,
        data: ByteArray,
        mode: NappletFsWriteMode,
    ): Long? =
        withContext(Dispatchers.IO) {
            guard {
                when (mode) {
                    NappletFsWriteMode.Replace -> {
                        replace(File(handle), data)
                    }

                    NappletFsWriteMode.Append -> {
                        RandomAccessFile(handle, "rw").use { file ->
                            val start = file.length()
                            try {
                                file.seek(start)
                                file.write(data)
                            } catch (e: IOException) {
                                val _ = runCatching { file.setLength(start) }
                                throw e
                            }
                            file.length()
                        }
                    }

                    is NappletFsWriteMode.Patch -> {
                        RandomAccessFile(handle, "rw").use { file ->
                            file.seek(mode.offset)
                            file.write(data)
                            file.length()
                        }
                    }
                }
            }
        }

    /**
     * Replaces [target]'s content. The new bytes go to a file beside it that then takes its place, so a
     * failed write leaves the old file whole; the swap happens beside the real file a symlink points
     * to, so the link stays a link, and the new file keeps the old one's permissions. Where no file
     * can be made beside it (a folder the user can't add to), the file is rewritten in place.
     */
    private fun replace(
        target: File,
        data: ByteArray,
    ): Long {
        val real = if (target.exists()) target.toPath().toRealPath() else target.toPath()
        val partial = real.resolveSibling(".${real.fileName}.part")
        val staged =
            try {
                Files.write(partial, data)
                true
            } catch (e: IOException) {
                discardStaged(partial)
                false
            }
        if (!staged) {
            RandomAccessFile(real.toFile(), "rw").use { file ->
                file.setLength(0)
                file.write(data)
            }
            return data.size.toLong()
        }
        try {
            if (Files.exists(real)) {
                val _ = runCatching { Files.setPosixFilePermissions(partial, Files.getPosixFilePermissions(real)) }
            }
            try {
                Files.move(partial, real, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(partial, real, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            discardStaged(partial)
        }
        return data.size.toLong()
    }

    /** Removes what [replace] staged, and only a file: never something else that held the name. */
    private fun discardStaged(partial: Path) {
        if (Files.isRegularFile(partial, LinkOption.NOFOLLOW_LINKS)) {
            val _ = runCatching { Files.delete(partial) }
        }
    }

    private inline fun <T> guard(block: () -> T): T =
        try {
            block()
        } catch (e: FileNotFoundException) {
            throw NappletFsException(NappletFsError.NOT_FOUND)
        } catch (e: SecurityException) {
            throw NappletFsException(NappletFsError.PERMISSION_DENIED)
        }

    companion object {
        /**
         * The napplet's accept rules as one dialog filter, named after them; null (show everything) when
         * there are none, or when any rule takes anything (the any-type wildcard, or neither a type nor an
         * extension). AWT's dialog honours only extensions, so a rule with a MIME type shows everything there.
         */
        internal fun fileFilter(options: NappletFsPickOptions): FileFilter? {
            val tokens = options.accept.map { it.token() }
            if (tokens.isEmpty() || tokens.any { it == null || it == DesktopFileChooser.ANY_TYPE }) return null
            val extensions =
                options.accept.mapNotNull {
                    it.extension
                        ?.trim()
                        ?.takeIf(String::isNotEmpty)
                        ?.removePrefix(".")
                }
            val mimeTypes = options.accept.mapNotNull { it.mime?.trim()?.takeIf(String::isNotEmpty) }
            return FileFilter(tokens.filterNotNull().joinToString(", "), extensions, mimeTypes)
        }
    }
}
