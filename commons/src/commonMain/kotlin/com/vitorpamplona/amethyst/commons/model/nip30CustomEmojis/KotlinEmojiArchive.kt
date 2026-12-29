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
package com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis

import com.vitorpamplona.amethyst.commons.util.crc32
import com.vitorpamplona.quartz.utils.Deflate
import kotlinx.coroutines.yield
import okio.FileSystem
import okio.Path
import kotlin.random.Random

/**
 * [extractEmojiArchive] in common Kotlin, for the web, which has neither `java.util.zip` nor okio's
 * zip reader. Writes the images to [tempDir] of [fileSystem], with the limits and the results of
 * the JVM's reader, except that entries which aren't images are never inflated, so what is wrong
 * with one of them (its size, a password) doesn't cost the images beside it.
 *
 * It reads stored and deflated entries through the archive's central directory. An encrypted image,
 * another compression method, ZIP64 (which only an archive over 4 GiB or 65,534 files needs) and
 * overlapping entries (a zip bomb) are refused with an [IllegalArgumentException].
 */
internal suspend fun extractEmojiArchive(
    zip: ByteArray,
    fileSystem: FileSystem,
    tempDir: Path,
): ExtractedEmojiArchive {
    val written = mutableListOf<ExtractedEmojiFile>()
    val tooLarge = mutableListOf<String>()
    var truncated = false
    // The file being written, which a failure would otherwise leave behind.
    var current: Path? = null
    try {
        var total = 0L
        var inflated = 0L
        var compressed = 0L
        for (entry in zipEntries(zip)) {
            val name = EmojiImport.baseName(entry.name)
            val isImage = !entry.name.startsWith("__MACOSX/") && !name.startsWith(".") && EmojiImport.isImageFileName(name)
            if (!isImage) continue
            if (written.size >= EmojiArchiveLimits.MAX_IMAGES || total >= EmojiArchiveLimits.MAX_TOTAL_BYTES) {
                truncated = true
                break
            }
            // A browser has one thread: let it draw, and see a cancellation, between images.
            yield()

            // Entries that share their bytes would make a small archive cost far more than its size to read.
            compressed += entry.compressedSize
            require(compressed <= zip.size) { "Not a valid zip archive: its entries overlap" }

            // Null past the limit; the declared size, which a crafted archive can fake, is never trusted.
            val bytes = readZipEntry(zip, entry, EmojiArchiveLimits.MAX_ENTRY_BYTES.toInt())
            inflated += bytes?.size?.toLong() ?: EmojiArchiveLimits.MAX_ENTRY_BYTES
            require(inflated <= EmojiArchiveLimits.MAX_INFLATED_BYTES) {
                "The archive unpacks to more than ${EmojiArchiveLimits.MAX_INFLATED_BYTES / (1024 * 1024)} MB"
            }
            if (bytes == null) {
                tooLarge.add(name)
                continue
            }

            val file = tempDir / "amethyst_emoji_${Random.nextLong().toULong().toString(16)}.${EmojiImport.extensionOf(name)}"
            current = file
            fileSystem.write(file) { write(bytes) }
            total += bytes.size
            written.add(ExtractedEmojiFile(name, file))
            current = null
        }
        return ExtractedEmojiArchive(written, tooLarge, truncated)
    } catch (e: Throwable) {
        current?.let { fileSystem.delete(it, mustExist = false) }
        written.forEach { fileSystem.delete(it.path, mustExist = false) }
        throw e
    }
}

/** What the central directory says about one file of the archive. */
internal class ZipEntryRecord(
    val name: String,
    val flags: Int,
    val method: Int,
    val crc: Int,
    val compressedSize: Long,
    /** Where its local header starts. */
    val offset: Long,
)

/** The archive's entries, in the order their data has in it, which is the order `ZipInputStream` reads. */
internal fun zipEntries(zip: ByteArray): List<ZipEntryRecord> {
    val end = findEndRecord(zip)
    val count = zip.u16(end + 10)
    val directory = zip.u32(end + 16)
    require(count != ZIP64_U16 && directory != ZIP64_U32) { "ZIP64 archives are not supported" }

    val entries = ArrayList<ZipEntryRecord>(count)
    var at = directory
    repeat(count) {
        requireInside(at + CENTRAL_HEADER_BYTES <= end)
        val pos = at.toInt()
        require(zip.u32(pos) == CENTRAL_HEADER) { "Not a valid zip archive: broken central directory" }
        val nameLength = zip.u16(pos + 28)
        val next = at + CENTRAL_HEADER_BYTES + nameLength + zip.u16(pos + 30) + zip.u16(pos + 32)
        requireInside(next <= end)
        val nameStart = pos + CENTRAL_HEADER_BYTES
        entries.add(
            ZipEntryRecord(
                name = zip.decodeToString(nameStart, nameStart + nameLength),
                flags = zip.u16(pos + 8),
                method = zip.u16(pos + 10),
                crc = zip.u32(pos + 16).toInt(),
                compressedSize = zip.u32(pos + 20),
                offset = zip.u32(pos + 42),
            ),
        )
        at = next
    }
    entries.sortBy { it.offset }
    return entries
}

/** The end of central directory record: the last thing in the archive, but for a comment of up to 64 KiB. */
private fun findEndRecord(zip: ByteArray): Int {
    val last = zip.size - END_RECORD_BYTES
    for (pos in last downTo maxOf(0, last - MAX_COMMENT_BYTES)) {
        if (zip.u32(pos) == END_RECORD && pos + END_RECORD_BYTES + zip.u16(pos + 20) <= zip.size) return pos
    }
    throw IllegalArgumentException("Not a valid zip archive: it has no end record")
}

/** The bytes of [entry], or null as soon as they pass [maxBytes]. */
internal fun readZipEntry(
    zip: ByteArray,
    entry: ZipEntryRecord,
    maxBytes: Int,
): ByteArray? {
    require(entry.flags and ENCRYPTED == 0) { "${entry.name} is encrypted" }
    require(entry.compressedSize != ZIP64_U32 && entry.offset != ZIP64_U32) { "ZIP64 archives are not supported" }
    requireInside(entry.offset + LOCAL_HEADER_BYTES <= zip.size)
    val header = entry.offset.toInt()
    require(zip.u32(header) == LOCAL_HEADER) { "Not a valid zip archive: broken header of ${entry.name}" }
    // The local header's own name and extra field, whose lengths may differ from the directory's.
    val start = entry.offset + LOCAL_HEADER_BYTES + zip.u16(header + 26) + zip.u16(header + 28)
    val end = start + entry.compressedSize
    requireInside(end <= zip.size)

    val bytes =
        when (entry.method) {
            STORED -> {
                if (entry.compressedSize > maxBytes) return null
                zip.copyOfRange(start.toInt(), end.toInt())
            }

            DEFLATED -> {
                val deflated = zip.copyOfRange(start.toInt(), end.toInt())
                try {
                    Deflate.decompress(deflated, maxBytes)
                } catch (e: Exception) {
                    throw IllegalArgumentException("Not a valid zip archive: ${entry.name} is damaged", e)
                } ?: return null
            }

            else -> {
                throw IllegalArgumentException("${entry.name} uses compression method ${entry.method}, which is not supported")
            }
        }
    require(crc32(bytes) == entry.crc) { "Not a valid zip archive: ${entry.name} is damaged" }
    return bytes
}

private fun requireInside(inside: Boolean) = require(inside) { "Not a valid zip archive: it ends too early" }

private fun ByteArray.u16(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)

private const val LOCAL_HEADER = 0x04034b50L
private const val CENTRAL_HEADER = 0x02014b50L
private const val END_RECORD = 0x06054b50L

private const val LOCAL_HEADER_BYTES = 30
private const val CENTRAL_HEADER_BYTES = 46
private const val END_RECORD_BYTES = 22
private const val MAX_COMMENT_BYTES = 0xFFFF

/** What a field holds when its real value is in a ZIP64 record. */
private const val ZIP64_U16 = 0xFFFF
private const val ZIP64_U32 = 0xFFFFFFFFL

private const val ENCRYPTED = 1
private const val STORED = 0
private const val DEFLATED = 8
