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
package com.vitorpamplona.geode.blossom

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat

/** What the server knows about one blob. [owners] are the pubkeys that uploaded it. */
class BlobMeta(
    val sha256: HexKey,
    val size: Long,
    val type: String,
    val uploaded: Long,
    val owners: Set<HexKey>,
)

/**
 * Where blobs live. Bytes are streamed in and out, never held in memory, and a blob appears only
 * once its hash is checked, so a reader never sees half a file. One implementation keeps files on
 * disk ([FileBlobStore]); an S3 one can follow behind the same calls.
 */
interface BlobStore {
    fun meta(sha256: HexKey): BlobMeta?

    /** Streams [length] bytes from [offset] of a stored blob, or null when it isn't here. */
    fun open(
        sha256: HexKey,
        offset: Long = 0,
        length: Long? = null,
    ): InputStream?

    /**
     * Reads [source] to its end, hashing as it goes. Stores it if its hash is [expected] (or
     * whatever it is, when [expected] is null) and [accept] approves that hash, and records
     * [owner] as one of its uploaders.
     */
    fun write(
        source: InputStream,
        expected: HexKey?,
        type: String,
        owner: HexKey,
        now: Long,
        accept: (HexKey) -> Boolean = { true },
    ): WriteResult

    /** Records [owner] as an uploader of a blob already here; null when it isn't. */
    fun addOwner(
        sha256: HexKey,
        owner: HexKey,
    ): BlobMeta?

    /** The blobs [owner] uploaded, newest first. */
    fun list(owner: HexKey): List<BlobMeta>

    /** Drops [owner] from the blob's uploaders, and the bytes with the last one. False if [owner] never had it. */
    fun remove(
        sha256: HexKey,
        owner: HexKey,
    ): Boolean

    sealed interface WriteResult {
        class Stored(
            val meta: BlobMeta,
            val created: Boolean,
        ) : WriteResult

        class HashMismatch(
            val actual: HexKey,
        ) : WriteResult

        class Refused(
            val actual: HexKey,
        ) : WriteResult
    }
}

/**
 * Blobs as files under [root]: `blobs/ab/<sha256>` with a `<sha256>.meta` beside it (type,
 * upload time, one `owner=` line per uploader). Uploads stream into `tmp/` and are moved into
 * place once the hash matches, on the same file system, so the move is atomic.
 */
class FileBlobStore(
    private val root: File,
) : BlobStore {
    private val tmp = File(root, "tmp")
    private val blobs = File(root, "blobs")
    private val lock = Any()

    init {
        for (dir in listOf(tmp, blobs)) {
            if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("cannot create $dir")
        }
        // A crash mid-upload leaves a partial file behind; nothing refers to it.
        tmp.listFiles()?.forEach { if (!it.delete()) Log.w(TAG) { "could not delete $it" } }
    }

    private fun blobFile(sha256: HexKey) = File(File(blobs, sha256.substring(0, 2)), sha256)

    private fun metaFile(sha256: HexKey) = File(File(blobs, sha256.substring(0, 2)), "$sha256.meta")

    override fun meta(sha256: HexKey): BlobMeta? {
        if (!isHash(sha256)) return null
        val file = blobFile(sha256)
        val meta = metaFile(sha256)
        if (!file.isFile || !meta.isFile) return null
        return readMeta(sha256, file.length(), meta)
    }

    override fun open(
        sha256: HexKey,
        offset: Long,
        length: Long?,
    ): InputStream? {
        if (!isHash(sha256)) return null
        val file = blobFile(sha256)
        if (!file.isFile) return null
        val raf = RandomAccessFile(file, "r")
        raf.seek(offset)
        val stream = Channels.newInputStream(raf.channel)
        return if (length == null) stream else BoundedInputStream(stream, length)
    }

    override fun write(
        source: InputStream,
        expected: HexKey?,
        type: String,
        owner: HexKey,
        now: Long,
        accept: (HexKey) -> Boolean,
    ): BlobStore.WriteResult {
        val part = File.createTempFile("upload", ".part", tmp)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            part.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                }
            }
            val actual = HexFormat.of().formatHex(digest.digest())
            if (expected != null && !actual.equals(expected, ignoreCase = true)) return BlobStore.WriteResult.HashMismatch(actual)
            if (!accept(actual)) return BlobStore.WriteResult.Refused(actual)

            synchronized(lock) {
                val file = blobFile(actual)
                addOwner(actual, owner)?.let { return BlobStore.WriteResult.Stored(it, created = false) }
                val dir = file.parentFile
                if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("cannot create $dir")
                Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                val meta = BlobMeta(actual, file.length(), type, now, setOf(owner))
                writeMeta(meta)
                return BlobStore.WriteResult.Stored(meta, created = true)
            }
        } finally {
            if (part.exists() && !part.delete()) Log.w(TAG) { "could not delete $part" }
        }
    }

    override fun addOwner(
        sha256: HexKey,
        owner: HexKey,
    ): BlobMeta? {
        synchronized(lock) {
            val meta = meta(sha256) ?: return null
            if (owner in meta.owners) return meta
            return BlobMeta(sha256, meta.size, meta.type, meta.uploaded, meta.owners + owner).also { writeMeta(it) }
        }
    }

    override fun list(owner: HexKey): List<BlobMeta> =
        blobs
            .listFiles()
            .orEmpty()
            .flatMap { it.listFiles { f -> f.name.endsWith(".meta") }.orEmpty().asList() }
            .mapNotNull { meta(it.name.removeSuffix(".meta")) }
            .filter { owner in it.owners }
            .sortedWith(compareByDescending<BlobMeta> { it.uploaded }.thenBy { it.sha256 })

    override fun remove(
        sha256: HexKey,
        owner: HexKey,
    ): Boolean {
        synchronized(lock) {
            val meta = meta(sha256) ?: return false
            if (owner !in meta.owners) return false
            val owners = meta.owners - owner
            if (owners.isNotEmpty()) {
                writeMeta(BlobMeta(sha256, meta.size, meta.type, meta.uploaded, owners))
                return true
            }
            // Meta first: a blob without its meta is invisible, one with a dangling meta is not.
            val metaFile = metaFile(sha256)
            if (!metaFile.delete() && metaFile.exists()) throw IllegalStateException("cannot delete $metaFile")
            val file = blobFile(sha256)
            if (!file.delete() && file.exists()) Log.w(TAG) { "could not delete $file" }
            return true
        }
    }

    private fun readMeta(
        sha256: HexKey,
        size: Long,
        file: File,
    ): BlobMeta? {
        var type = DEFAULT_TYPE
        var uploaded = 0L
        val owners = mutableSetOf<HexKey>()
        file.forEachLine { line ->
            val key = line.substringBefore('=')
            val value = line.substringAfter('=', "")
            when (key) {
                "type" -> type = value
                "uploaded" -> uploaded = value.toLongOrNull() ?: 0
                "owner" -> if (isHash(value)) owners += value
            }
        }
        return BlobMeta(sha256, size, type, uploaded, owners)
    }

    private fun writeMeta(meta: BlobMeta) {
        val target = metaFile(meta.sha256)
        val part = File.createTempFile("meta", ".part", tmp)
        part.writeText(
            buildString {
                append("type=").append(meta.type).append('\n')
                append("uploaded=").append(meta.uploaded).append('\n')
                meta.owners.sorted().forEach { append("owner=").append(it).append('\n') }
            },
        )
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private const val TAG = "FileBlobStore"
        const val DEFAULT_TYPE = "application/octet-stream"

        fun isHash(value: String) = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
    }
}

/** Stops after [remaining] bytes and closes the stream it wraps. */
private class BoundedInputStream(
    private val inner: InputStream,
    private var remaining: Long,
) : InputStream() {
    override fun read(): Int {
        if (remaining <= 0) return -1
        val b = inner.read()
        if (b >= 0) remaining--
        return b
    }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int {
        if (remaining <= 0) return -1
        val n = inner.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (n > 0) remaining -= n
        return n
    }

    override fun close() = inner.close()
}
