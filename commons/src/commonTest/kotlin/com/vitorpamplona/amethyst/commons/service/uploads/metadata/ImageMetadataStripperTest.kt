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
package com.vitorpamplona.amethyst.commons.service.uploads.metadata

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The structure of each format, on files built here byte by byte. That real pictures still decode alike is ImageMetadataPixelsTest's. */
@OptIn(ExperimentalEncodingApi::class)
class ImageMetadataStripperTest {
    private val secret = "SECRET-GPS"
    private val private = secret.encodeToByteArray()

    /** Orientation 6 and a maker. */
    private val exif = "MM\u0000*\u0000\u0000\u0000\u0008\u0000\u0002\u0001\u0012\u0000\u0003\u0000\u0000\u0000\u0001\u0000\u0006\u0000\u0000\u0001\u000f\u0000\u0002\u0000\u0000\u0000\u000a\u0000\u0000\u0000\u0026\u0000\u0000\u0000\u0000".encodeToByteArray() + private

    private fun be(value: Int) = ByteArray(4) { (value ushr (24 - 8 * it)).toByte() }

    private fun be16(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())

    private fun le(value: Int) = be(value).reversedArray()

    private fun strip(bytes: ByteArray): ByteArray = assertIs<ImageStrip.Stripped>(ImageMetadataStripper.strip(bytes), (ImageMetadataStripper.strip(bytes) as? ImageStrip.Failed)?.reason).bytes

    private fun ByteArray.text() = CharArray(size) { (this[it].toInt() and 0xFF).toChar() }.concatToString()

    private fun concat(vararg parts: ByteArray) = parts.fold(ByteArray(0)) { all, part -> all + part }

    /** [strip] took the secret out, and has nothing more to do on its own result. */
    private fun assertClean(clean: ByteArray) {
        assertFalse(secret in clean.text())
        assertEquals(ImageStrip.Clean, ImageMetadataStripper.strip(clean))
    }

    // PNG

    private fun pngChunk(
        type: String,
        data: ByteArray = private,
    ) = be(data.size) + type.encodeToByteArray() + data + be(0)

    private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val ihdr = pngChunk("IHDR", ByteArray(13) { 1 })
    private val idat = pngChunk("IDAT", byteArrayOf(1, 2, 3))
    private val iend = pngChunk("IEND", ByteArray(0))

    @Test
    fun aPngKeepsOnlyWhatDrawsIt() {
        val colour = pngChunk("iCCP", ByteArray(20) { it.toByte() }) + pngChunk("gAMA", ByteArray(4)) + pngChunk("acTL", ByteArray(8)) + pngChunk("fcTL", ByteArray(26))
        val frame = pngChunk("fcTL", ByteArray(26)) + pngChunk("fdAT", ByteArray(9))
        val loaded = concat(pngSignature, ihdr, pngChunk("tEXt"), pngChunk("iTXt"), colour, pngChunk("tIME"), idat, frame, pngChunk("zTXt"), pngChunk("caBX"), iend, private)
        val clean = strip(loaded)
        assertContentEquals(concat(pngSignature, ihdr, colour, idat, frame, iend), clean)
        assertClean(clean)
    }

    @Test
    fun aPngStoredSidewaysKeepsItsOrientationAndNothingElseOfItsExif() {
        val clean = strip(concat(pngSignature, ihdr, idat, pngChunk("eXIf", exif), iend))
        assertClean(clean)
        val at = clean.text().indexOf("eXIf")
        assertTrue(at in 1 until clean.text().indexOf("IDAT"))
        assertEquals(6, TiffOrientation.read(clean, at + 4, at + 4 + 26))
        // The checksum of this chunk, as zlib computes it.
        assertContentEquals(be(PNG_ORIENTATION_CRC), clean.copyOfRange(at + 30, at + 34))
    }

    // WebP

    private fun riff(
        type: String,
        data: ByteArray = private,
    ) = type.encodeToByteArray() + le(data.size) + data + ByteArray(data.size and 1)

    private fun webp(vararg chunks: ByteArray) = concat(*chunks).let { "RIFF".encodeToByteArray() + le(it.size + 4) + "WEBP".encodeToByteArray() + it }

    private fun vp8x(flags: Int) = riff("VP8X", byteArrayOf(flags.toByte(), 0, 0, 0, 7, 0, 0, 7, 0, 0))

    @Test
    fun aWebpKeepsItsPictureProfileAndFrames() {
        val icc = riff("ICCP", ByteArray(5) { it.toByte() })
        val picture = riff("VP8L", byteArrayOf(0x2F, 1, 2))
        assertContentEquals(webp(vp8x(0x20), icc, picture), strip(webp(vp8x(0x2C), icc, picture, riff("EXIF"), riff("XMP "), riff("junk")) + private))
        assertContentEquals(webp(picture), strip(webp(picture, riff("EXIF"))))

        val anim = riff("ANIM", ByteArray(6))
        val frame = ByteArray(16) { it.toByte() }
        val clean = strip(webp(vp8x(0x06), anim, riff("ANMF", frame + picture + riff("XMP ")), riff("XMP ")))
        assertContentEquals(webp(vp8x(0x02), anim, riff("ANMF", frame + picture)), clean)
        assertClean(clean)
    }

    @Test
    fun aWebpStoredSidewaysKeepsItsOrientation() {
        val picture = riff("VP8 ", byteArrayOf(1, 2))
        val clean = strip(webp(vp8x(0x0C), picture, riff("EXIF", "Exif\u0000\u0000".encodeToByteArray() + exif), riff("XMP ")))
        assertClean(clean)
        assertEquals(0x08, clean[20].toInt(), "the header still announces it, but no XMP")
        val at = clean.text().indexOf("EXIF") + 8
        assertEquals(6, TiffOrientation.read(clean, at, clean.size))
    }

    // GIF

    private fun gifExtension(
        label: Int,
        vararg blocks: ByteArray,
    ) = byteArrayOf(0x21, label.toByte()) + concat(*blocks.map { byteArrayOf(it.size.toByte()) + it }.toTypedArray()) + 0

    @Test
    fun aGifLosesItsCommentsAndXmpButStillLoops() {
        val header = "GIF89a".encodeToByteArray() + byteArrayOf(1, 0, 1, 0, 0x80.toByte(), 0, 0) + ByteArray(6)
        val loop = gifExtension(0xFF, "NETSCAPE2.0".encodeToByteArray(), byteArrayOf(1, 0, 0))
        val delay = gifExtension(0xF9, byteArrayOf(0, 10, 0, 0))
        val frame = byteArrayOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 1, 0)
        // XMP is written raw, closed by a run of bytes that leads any reader of blocks to its end.
        val xmp = byteArrayOf(0x21, 0xFF.toByte(), 11) + "XMP DataXMP".encodeToByteArray() + "<x:xmpmeta>$secret</x:xmpmeta>".encodeToByteArray() + 1 + ByteArray(256) { (255 - it).toByte() } + 0
        val clean = strip(concat(header, loop, gifExtension(0xFE, private), xmp, delay, frame, delay, frame, byteArrayOf(0x3B), private))
        assertContentEquals(concat(header, loop, delay, frame, delay, frame, byteArrayOf(0x3B)), clean)
        assertClean(clean)
    }

    // HEIF

    private fun box(
        type: String,
        vararg content: ByteArray,
    ) = concat(*content).let { be(it.size + 8) + type.encodeToByteArray() + it }

    private fun full(
        type: String,
        version: Int,
        vararg content: ByteArray,
    ) = box(type, byteArrayOf(version.toByte(), 0, 0, 0), *content)

    private val ftyp = box("ftyp", "heic".encodeToByteArray(), be(0), "mif1heic".encodeToByteArray())
    private val hdlr = full("hdlr", 0, be(0), "pict".encodeToByteArray(), ByteArray(13))
    private val picture = ByteArray(40) { (it + 100).toByte() }

    private fun entry(
        id: Int,
        type: String,
        more: String = "",
    ) = full("infe", 2, be16(id), be16(0), type.encodeToByteArray(), "\u0000$more".encodeToByteArray())

    /** One item of the table: how it is stored and its pieces, each an offset and a length. */
    private class Place(
        val id: Int,
        val method: Int,
        vararg val pieces: Pair<Int, Int>,
    )

    private fun iloc(vararg places: Place) =
        full(
            "iloc",
            1,
            byteArrayOf(0x44, 0),
            be16(places.size),
            *places.map { p -> concat(be16(p.id), be16(p.method), be16(0), be16(p.pieces.size), *p.pieces.map { be(it.first) + be(it.second) }.toTypedArray()) }.toTypedArray(),
        )

    /**
     * A picture in two pieces, Exif in two pieces around it and XMP in the `idat` box, a turn,
     * a description, and a motion photo's video after it all.
     */
    private fun heic(exifPieces: (Int) -> Array<Pair<Int, Int>> = { arrayOf(it to 30, it + 50 to 30) }): ByteArray {
        val xmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">$secret</x:xmpmeta>".encodeToByteArray()

        fun head(dataAt: Int) =
            ftyp +
                full(
                    "meta",
                    0,
                    hdlr,
                    full("pitm", 0, be16(1)),
                    full("iinf", 0, be16(3), entry(1, "hvc1"), entry(2, "Exif"), entry(3, "mime", "application/rdf+xml\u0000")),
                    box("iprp", box("ipco", box("irot", byteArrayOf(3)), full("udes", 0, private))),
                    iloc(Place(1, 0, dataAt + 30 to 20, dataAt + 80 to 20), Place(2, 0, *exifPieces(dataAt)), Place(3, 1, 0 to xmp.size)),
                    box("idat", xmp),
                )
        val head = head(head(0).size + 8)
        val planted = ("\u0000\u0000\u0000\u0006Exif\u0000\u0000II*\u0000" + secret.repeat(9)).encodeToByteArray()
        val data = planted.copyOfRange(0, 30) + picture.copyOfRange(0, 20) + planted.copyOfRange(30, 60) + picture.copyOfRange(20, 40)
        return concat(head, box("mdat", data))
    }

    @Test
    fun aHeicIsCleanedWithoutMovingAByteOfItsPicture() {
        val plain = heic()
        for (appended in listOf(box("mpvd", private), box("uuid", private), "SEFH$secret".encodeToByteArray(), box("ftyp", "mp42".encodeToByteArray(), be(0)) + box("mdat", private))) {
            val clean = strip(plain + appended)
            assertClean(clean)
            assertEquals(plain.size, clean.size, "what follows the picture is cut off")
            val data = plain.size - 100
            assertContentEquals(picture, clean.copyOfRange(data + 30, data + 50) + clean.copyOfRange(data + 80, data + 100))
            assertTrue("irot\u0003" in clean.text(), "the turn")
            // Still items a reader can open: Exif with no field, XMP with no property.
            assertTrue("Exif\u0000\u0000II*\u0000" in clean.text())
            assertTrue("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>" in clean.text())
        }
    }

    @Test
    fun aRealAvifLosesItsGps() {
        val source = Base64.decode(AVIF_WITH_GPS)
        val clean = strip(source)
        assertEquals(source.size, clean.size)
        // Its Exif comes first in the `mdat` box, then the picture, to the end of the file.
        assertTrue(source.copyOfRange(360, 474).any { it != 0.toByte() })
        assertTrue(clean.copyOfRange(360, 474).all { it == 0.toByte() })
        assertContentEquals(source.copyOfRange(0, 336), clean.copyOfRange(0, 336))
        assertContentEquals(source.copyOfRange(474, 514), clean.copyOfRange(474, 514))
        assertEquals(ImageStrip.Clean, ImageMetadataStripper.strip(clean))
    }

    @Test
    fun metadataThatSharesBytesWithThePictureIsRefused() {
        assertIs<ImageStrip.Failed>(ImageMetadataStripper.strip(heic { arrayOf(it to 40) }))
        assertIs<ImageStrip.Failed>(ImageMetadataStripper.strip(heic { arrayOf(0 to 30) }), "it would wipe the file's own tables")
        assertIs<ImageStrip.Failed>(ImageMetadataStripper.strip(heic { arrayOf(it to 0) }), "to the end of the file")
        assertIs<ImageStrip.Failed>(ImageMetadataStripper.strip(heic { arrayOf(it to -1) }))
        assertIs<ImageStrip.Failed>(ImageMetadataStripper.strip(heic { arrayOf(-1 to 30) }))
    }

    @Test
    fun aTableOfEndlessItemsEndsAtTheFile() {
        // Two billion items, or pieces of no size: the count is only as good as the bytes behind it.
        val items = full("iloc", 2, byteArrayOf(0, 0), be(Int.MAX_VALUE))
        val pieces = full("iloc", 0, byteArrayOf(0, 0), be16(3), be16(1), be16(0), be16(0xFFFF), be16(1), be16(0), be16(0xFFFF))
        for (table in listOf(items, pieces)) {
            assertIs<ImageStrip.Failed>(ImageMetadataStripper.strip(ftyp + full("meta", 0, hdlr, full("iinf", 0, be16(1), entry(1, "hvc1")), table)))
        }
    }

    // All of them

    private fun samples(): List<ByteArray> =
        listOf(
            concat(pngSignature, ihdr, pngChunk("eXIf", exif), idat, pngChunk("tEXt"), iend),
            webp(vp8x(0x0E), riff("ANIM", ByteArray(6)), riff("ANMF", ByteArray(16) + riff("VP8L", ByteArray(3))), riff("EXIF", exif), riff("XMP ")),
            "GIF89a".encodeToByteArray() + byteArrayOf(1, 0, 1, 0, 0, 0, 0) + gifExtension(0xFE, private) + byteArrayOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 1, 0, 0x3B),
            heic(),
            Base64.decode(AVIF_WITH_GPS),
        )

    @Test
    fun aFileCutShortIsNeverCalledClean() {
        for (file in samples()) {
            for (size in 20 until file.size) {
                when (val result = ImageMetadataStripper.strip(file.copyOf(size))) {
                    is ImageStrip.Stripped -> assertFalse(secret in result.bytes.text(), "$size of ${file.size}")
                    is ImageStrip.Clean -> assertFalse(secret in file.copyOf(size).text(), "$size of ${file.size}")
                    else -> Unit
                }
            }
        }
    }

    @Test
    fun damagedFilesNeverCrashOrHang() {
        val random = Random(7)
        for (file in samples()) {
            repeat(3_000) {
                val damaged = file.copyOf()
                repeat(1 + random.nextInt(4)) { damaged[random.nextInt(damaged.size)] = listOf(0, 1, 0x7F, -1, random.nextInt()).random(random).toByte() }
                ImageMetadataStripper.strip(damaged)
            }
        }
    }

    @Test
    fun otherFormatsAreNotSupported() {
        for (other in listOf(ByteArray(0), byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()), "II*\u0000".encodeToByteArray(), box("ftyp", "isom".encodeToByteArray(), be(0), "mp42".encodeToByteArray()))) {
            assertEquals(ImageStrip.NotSupported, ImageMetadataStripper.strip(other))
            assertFalse(ImageMetadataStripper.reads(other))
        }
    }

    private companion object {
        const val PNG_ORIENTATION_CRC = -697873559

        /** An 8x8 picture with a GPS position, the Android tests' still-tiny-8x8-exif-gps.avif. */
        const val AVIF_WITH_GPS =
            "AAAAIGZ0eXBhdmlmAAAAAGF2aWZtaWYxbWlhZk1BMUEAAAEobWV0YQAAAAAAAAAhaGRscgAAAAAAAAAAcGljdAAAAAAAAAAAAAAAAAAAAAAOcGl0bQAAAAAAAQAAACxpbG9jAAAAAEQAAAIAAQAAAAEAAAHaAAAAKAACAAAAAQAAAVAAAACKAAAAPWlpbmYAAAAAAAIAAAAaaW5mZQIAAAAAAQAAYXYwMUNvbG9yAAAAABVpbmZlAgAAAQACAABFeGlmAAAAABppcmVmAAAAAAAAAA5jZHNjAAIAAQABAAAAamlwcnAAAABLaXBjbwAAABRpc3BlAAAAAAAAAAgAAAAIAAAAEHBpeGkAAAAAAwgICAAAAAxhdjFDgSAAAAAAABNjb2xybmNseAABAA0ABoAAAAAXaXBtYQAAAAAAAAABAAEEAQKDBAAAALptZGF0AAAABkV4aWYAAE1NACoAAAAIAAICEwADAAAAAQABAACIJQAEAAAAAQAAACYAAAAAAAMAAAABAAAABAIDAAAAAgAFAAAAAwAAAFAABAAFAAAAAwAAAGgAAAAAAAAADAAAAAEAAAAUAAAAAQAAACoAAAABAAAAQwAAAAEAAAA1AAAAAQAAABgAAAABEgAKCDgIv2kBDQaQMhoXgmMEwkkkkygAAABIVDZhrGKACja/8rH3QA=="
    }
}
