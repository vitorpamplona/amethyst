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

import com.vitorpamplona.quartz.utils.currentTimeMillis
import okio.FileHandle
import okio.FileMetadata
import okio.FileNotFoundException
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source

/**
 * An okio [FileSystem] held in memory, with a POSIX file system's rules: a file needs its parent
 * directory, a directory is deleted only when empty, [atomicMove] replaces its target, and an open
 * handle outlives the deletion of its file. Relative paths start at `/`. No symlinks.
 *
 * Not thread-safe: for the browser, which has one thread and no file system of its own.
 *
 * @param checkAccess runs before each operation, with the absolute path it is about; it throws to refuse it.
 */
internal class InMemoryFileSystem(
    private val now: () -> Long = ::currentTimeMillis,
    private val checkAccess: (Path) -> Unit = {},
) : FileSystem() {
    /** Told of each change once it is complete, with absolute paths, so the files can be kept elsewhere too. */
    interface ChangeListener {
        /** The file at [path] now holds [contents]: a stream or handle that wrote it was flushed or closed, or it was moved here. */
        fun onFile(
            path: Path,
            contents: FileContents,
        )

        fun onDirectory(
            path: Path,
            createdAt: Long,
        )

        fun onDelete(path: Path)
    }

    /**
     * What a file held at one moment: the first [size] bytes of [bytes]. A write that would change
     * them works on a copy until [release] says nobody reads them any more.
     */
    class FileContents(
        val bytes: ByteArray,
        val size: Int,
        val createdAt: Long,
        val modifiedAt: Long,
    ) {
        var released = false
            private set

        fun release() {
            released = true
        }
    }

    var changes: ChangeListener? = null

    private sealed class Node(
        val createdAt: Long,
    ) {
        /** Where this hangs from; null for the root, and for what was deleted. */
        var parent: Directory? = null
        var name = ""
        var modifiedAt = createdAt
        var accessedAt = createdAt
    }

    private class Directory(
        createdAt: Long,
    ) : Node(createdAt) {
        val children = HashMap<String, Node>()
    }

    private class File(
        createdAt: Long,
    ) : Node(createdAt) {
        var bytes = ByteArray(0)
        var size = 0

        /** The last contents handed out, which writes must not change while someone reads them. */
        private var shared: FileContents? = null

        fun contents(): FileContents = FileContents(bytes, size, createdAt, modifiedAt).also { shared = it }

        /** Before the bytes from [offset] on change. Appending never needs the copy. */
        fun beforeChange(offset: Long) {
            val held = shared ?: return
            if (!held.released && held.bytes === bytes && offset < held.size) bytes = bytes.copyOf()
            if (held.released || held.bytes !== bytes) shared = null
        }

        /** Bytes a shrink cut off are zeroed, so growing again never brings them back. */
        fun resize(newSize: Long) {
            if (newSize > MAX_FILE_BYTES) throw IOException("File too large to hold in memory: $newSize bytes")
            val target = newSize.toInt()
            if (target < size) {
                beforeChange(newSize)
                bytes.fill(0, target, size)
            } else if (target > bytes.size) {
                bytes = bytes.copyOf(maxOf(target.toLong(), minOf(bytes.size * 2L, MAX_FILE_BYTES)).toInt())
            }
            size = target
        }
    }

    private val rootPath = "/".toPath()
    private val root = Directory(now())

    private fun absolute(path: Path): Path = rootPath.resolve(path).normalized().also(checkAccess)

    /** Where [node] is now, or null once it, or a directory above it, was deleted. */
    private fun pathOf(node: Node): Path? = if (node === root) rootPath else node.parent?.let { pathOf(it) }?.div(node.name)

    /** The node at [path], which is absolute and normalized. */
    private fun find(path: Path): Node? {
        var node: Node = root
        for (name in path.segments) {
            node = (node as? Directory)?.children?.get(name) ?: return null
        }
        return node
    }

    private fun parentOf(path: Path): Directory =
        path.parent?.let { find(it) } as? Directory
            ?: throw FileNotFoundException("parent directory does not exist: ${path.parent}")

    private fun Directory.attach(
        name: String,
        node: Node,
    ) {
        children.put(name, node)?.parent = null
        node.parent = this
        node.name = name
        modifiedAt = now()
    }

    private fun Directory.detach(name: String) {
        children.remove(name)?.parent = null
        modifiedAt = now()
    }

    private fun existingFile(path: Path): File =
        when (val node = find(absolute(path))) {
            null -> throw FileNotFoundException("no such file: $path")
            is Directory -> throw IOException("not a file: $path")
            is File -> node
        }

    private fun fileToWrite(
        path: Path,
        mustCreate: Boolean,
        mustExist: Boolean,
    ): File {
        val target = absolute(path)
        val existing = find(target)
        return when {
            existing is Directory -> {
                throw IOException("not a file: $path")
            }

            existing is File -> {
                if (mustCreate) throw IOException("already exists: $path")
                existing
            }

            mustExist -> {
                throw FileNotFoundException("no such file: $path")
            }

            else -> {
                File(now()).also { parentOf(target).attach(target.name, it) }
            }
        }
    }

    /** Sets the modification time of the file or directory at [path]; false when there is none. */
    fun setLastModifiedMillis(
        path: Path,
        millis: Long,
    ): Boolean {
        val node = find(absolute(path)) ?: return false
        node.modifiedAt = millis
        if (node is File) report(node)
        return true
    }

    /** Puts back a file kept elsewhere, and the directories above it, without telling [changes]. */
    fun restoreFile(
        path: Path,
        bytes: ByteArray,
        createdAt: Long,
        modifiedAt: Long,
    ) {
        val file = File(createdAt)
        file.bytes = bytes
        file.size = bytes.size
        file.modifiedAt = modifiedAt
        directoryAt(path.parent!!, createdAt).attach(path.name, file)
    }

    /** Puts back a directory kept elsewhere, and those above it, without telling [changes]. */
    fun restoreDirectory(
        path: Path,
        createdAt: Long,
    ) {
        val _ = directoryAt(path, createdAt)
    }

    private fun directoryAt(
        path: Path,
        createdAt: Long,
    ): Directory {
        var directory = root
        for (name in path.segments) {
            directory =
                when (val child = directory.children[name]) {
                    null -> Directory(createdAt).also { directory.attach(name, it) }
                    is Directory -> child
                    is File -> throw IOException("not a directory: $name in $path")
                }
        }
        return directory
    }

    private fun report(file: File) {
        val listener = changes ?: return
        pathOf(file)?.let { listener.onFile(it, file.contents()) }
    }

    /** Tells [changes] of [node], just moved from [from] to [to], and of all it holds. */
    private fun reportMove(
        node: Node,
        from: Path,
        to: Path,
    ) {
        val listener = changes ?: return
        listener.onDelete(from)
        when (node) {
            is File -> {
                listener.onFile(to, node.contents())
            }

            is Directory -> {
                listener.onDirectory(to, node.createdAt)
                for ((name, child) in node.children) reportMove(child, from / name, to / name)
            }
        }
    }

    override fun canonicalize(path: Path): Path {
        val target = absolute(path)
        if (find(target) == null) throw FileNotFoundException("no such file: $path")
        return target
    }

    override fun metadataOrNull(path: Path): FileMetadata? {
        val node = find(absolute(path)) ?: return null
        return FileMetadata(
            isRegularFile = node is File,
            isDirectory = node is Directory,
            size = (node as? File)?.size?.toLong(),
            createdAtMillis = node.createdAt,
            lastModifiedAtMillis = node.modifiedAt,
            lastAccessedAtMillis = node.accessedAt,
        )
    }

    override fun list(dir: Path): List<Path> {
        val node = find(absolute(dir)) ?: throw FileNotFoundException("no such directory: $dir")
        if (node !is Directory) throw IOException("not a directory: $dir")
        return childrenOf(dir, node)
    }

    override fun listOrNull(dir: Path): List<Path>? = (find(absolute(dir)) as? Directory)?.let { childrenOf(dir, it) }

    private fun childrenOf(
        dir: Path,
        node: Directory,
    ): List<Path> =
        node.children.keys
            .map { dir / it }
            .sorted()

    override fun openReadOnly(file: Path): FileHandle = Handle(readWrite = false, existingFile(file))

    override fun openReadWrite(
        file: Path,
        mustCreate: Boolean,
        mustExist: Boolean,
    ): FileHandle {
        require(!mustCreate || !mustExist) { "Cannot require mustCreate and mustExist at the same time." }
        val existed = metadataOrNull(file) != null
        return Handle(readWrite = true, fileToWrite(file, mustCreate, mustExist), changed = !existed)
    }

    // A handle closes only once the streams made from it do, so it can be let go of right away.

    override fun source(file: Path): Source {
        val handle = openReadOnly(file)
        return handle.source().also { handle.close() }
    }

    override fun sink(
        file: Path,
        mustCreate: Boolean,
    ): Sink {
        val handle = openReadWrite(file, mustCreate, mustExist = false)
        handle.resize(0)
        return handle.sink().also { handle.close() }
    }

    override fun appendingSink(
        file: Path,
        mustExist: Boolean,
    ): Sink {
        val handle = openReadWrite(file, mustCreate = false, mustExist)
        return handle.appendingSink().also { handle.close() }
    }

    override fun createDirectory(
        dir: Path,
        mustCreate: Boolean,
    ) {
        val target = absolute(dir)
        when (find(target)) {
            null -> {
                val directory = Directory(now())
                parentOf(target).attach(target.name, directory)
                changes?.onDirectory(target, directory.createdAt)
            }

            is Directory -> {
                if (mustCreate) throw IOException("already exists: $dir")
            }

            is File -> {
                throw IOException("not a directory: $dir")
            }
        }
    }

    override fun atomicMove(
        source: Path,
        target: Path,
    ) {
        val from = absolute(source)
        val to = absolute(target)
        val node = find(from) ?: throw FileNotFoundException("no such file: $source")
        if (from == to) return
        if (from.isRoot || to.isRoot) throw IOException("cannot move $source to $target")
        // Into itself: the directory would hang from its own child, out of reach.
        if (generateSequence(to.parent) { it.parent }.any { it == from }) throw IOException("cannot move $source inside itself: $target")
        val newParent = parentOf(to)
        when (val replaced = find(to)) {
            null -> {}

            is Directory -> {
                if (node !is Directory) throw IOException("is a directory: $target")
                if (replaced.children.isNotEmpty()) throw IOException("directory not empty: $target")
            }

            is File -> {
                if (node is Directory) throw IOException("not a directory: $target")
            }
        }
        parentOf(from).detach(from.name)
        newParent.attach(to.name, node)
        reportMove(node, from, to)
    }

    override fun delete(
        path: Path,
        mustExist: Boolean,
    ) {
        val target = absolute(path)
        val node = find(target)
        if (node == null) {
            if (mustExist) throw FileNotFoundException("no such file: $path")
            return
        }
        if (target.isRoot) throw IOException("cannot delete the root directory")
        if (node is Directory && node.children.isNotEmpty()) throw IOException("directory not empty: $path")
        parentOf(target).detach(target.name)
        changes?.onDelete(target)
    }

    override fun createSymlink(
        source: Path,
        target: Path,
    ): Unit = throw IOException("symlinks are not supported: $source")

    override fun toString(): String = "InMemoryFileSystem"

    private inner class Handle(
        readWrite: Boolean,
        private val file: File,
        /** Whether this handle changed the file since it last told [changes]. */
        private var changed: Boolean = false,
    ) : FileHandle(readWrite) {
        private fun reportChange() {
            if (!changed) return
            changed = false
            report(file)
        }

        override fun protectedRead(
            fileOffset: Long,
            array: ByteArray,
            arrayOffset: Int,
            byteCount: Int,
        ): Int {
            file.accessedAt = now()
            if (fileOffset >= file.size) return -1
            val start = fileOffset.toInt()
            val count = minOf(byteCount, file.size - start)
            file.bytes.copyInto(array, arrayOffset, start, start + count)
            return count
        }

        override fun protectedWrite(
            fileOffset: Long,
            array: ByteArray,
            arrayOffset: Int,
            byteCount: Int,
        ) {
            changed = true
            file.beforeChange(fileOffset)
            val end = fileOffset + byteCount
            if (end > file.size) file.resize(end)
            array.copyInto(file.bytes, fileOffset.toInt(), arrayOffset, arrayOffset + byteCount)
            file.modifiedAt = now()
        }

        override fun protectedFlush() = reportChange()

        override fun protectedResize(size: Long) {
            changed = true
            file.resize(size)
            file.modifiedAt = now()
        }

        override fun protectedSize(): Long = file.size.toLong()

        override fun protectedClose() = reportChange()
    }

    private companion object {
        /** The largest array Kotlin allocates, a little under 2 GB. */
        const val MAX_FILE_BYTES = Int.MAX_VALUE - 8L
    }
}
