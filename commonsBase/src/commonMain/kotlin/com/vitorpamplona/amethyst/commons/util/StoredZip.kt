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

/**
 * A zip archive of [files] (entry name to bytes), each stored uncompressed: what a share of a few
 * small text files needs on a platform without `java.util.zip` (iOS). Every zip reader opens it.
 * Names are written as UTF-8 (general purpose flag 11). No ZIP64: each entry and the whole archive
 * must stay under 4 GiB.
 */
fun storedZip(files: List<Pair<String, ByteArray>>): ByteArray {
    val out = ZipBytes()
    val central = ZipBytes()
    files.forEach { (name, data) ->
        val nameBytes = name.encodeToByteArray()
        val crc = crc32(data)
        val offset = out.size

        out.int(0x04034b50) // local file header
        out.short(VERSION)
        out.short(UTF8_NAMES)
        out.short(0) // stored
        out.short(0) // time
        out.short(DOS_DATE_1980_01_01)
        out.int(crc)
        out.int(data.size)
        out.int(data.size)
        out.short(nameBytes.size)
        out.short(0) // extra
        out.bytes(nameBytes)
        out.bytes(data)

        central.int(0x02014b50) // central directory header
        central.short(VERSION)
        central.short(VERSION)
        central.short(UTF8_NAMES)
        central.short(0)
        central.short(0)
        central.short(DOS_DATE_1980_01_01)
        central.int(crc)
        central.int(data.size)
        central.int(data.size)
        central.short(nameBytes.size)
        central.short(0) // extra
        central.short(0) // comment
        central.short(0) // disk
        central.short(0) // internal attributes
        central.int(0) // external attributes
        central.int(offset)
        central.bytes(nameBytes)
    }
    val centralOffset = out.size
    val centralBytes = central.toByteArray()
    out.bytes(centralBytes)
    out.int(0x06054b50) // end of central directory
    out.short(0)
    out.short(0)
    out.short(files.size)
    out.short(files.size)
    out.int(centralBytes.size)
    out.int(centralOffset)
    out.short(0) // comment
    return out.toByteArray()
}

/** The CRC-32 (IEEE 802.3, as zip and gzip use) of [data]. */
fun crc32(data: ByteArray): Int {
    var crc = -1
    for (b in data) crc = CRC_TABLE[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
    return crc.inv()
}

private const val VERSION = 20
private const val UTF8_NAMES = 1 shl 11
private const val DOS_DATE_1980_01_01 = (0 shl 9) or (1 shl 5) or 1

private val CRC_TABLE =
    IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

/** Little-endian bytes, as zip writes every field. */
private class ZipBytes {
    private var buf = ByteArray(256)
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + extra))
    }

    fun short(v: Int) {
        ensure(2)
        buf[size++] = v.toByte()
        buf[size++] = (v ushr 8).toByte()
    }

    fun int(v: Int) {
        ensure(4)
        repeat(4) { buf[size++] = (v ushr (8 * it)).toByte() }
    }

    fun bytes(b: ByteArray) {
        ensure(b.size)
        b.copyInto(buf, size)
        size += b.size
    }

    fun toByteArray() = buf.copyOf(size)
}
