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

/**
 * HEIC, HEIF and AVIF: files made of nested boxes, whose pictures and metadata are "items" that a
 * table finds by their place in the file. Moving a byte would break that table, so nothing moves:
 * metadata is written over where it stands, and only what follows the last box the picture needs
 * (a motion photo's video, a maker's trailer) is cut off. The rotation is a property of the
 * picture (`irot`, `imir`), not metadata, and stays.
 */
internal object HeifMetadata {
    private val IMAGE_BRANDS = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "hevm", "hevs", "mif1", "mif2", "msf1", "miaf", "avif", "avis")

    /** Boxes the picture, or an image sequence, is read from. */
    private val KEPT_BOXES = setOf("ftyp", "meta", "mdat", "moov", "moof", "mfra", "sidx", "styp", "idat")
    private val KEPT_IN_META = setOf("hdlr", "pitm", "iinf", "iloc", "iref", "iprp", "idat", "grpl", "dinf", "ipro")

    /** Items that are pictures, or say how to put pictures together. */
    private val PICTURE_ITEMS =
        setOf("hvc1", "hev1", "hvt1", "hvt2", "hvt3", "lhv1", "lhe1", "av01", "avc1", "vvc1", "evc1", "jpeg", "j2k1", "unci", "grid", "iovl", "iden", "tmap", "sato", "mski")
    private val METADATA_ITEMS = setOf("Exif", "mime", "uri ")

    /** Track kinds of an image sequence that carry pictures or sound, not positions. */
    private val MEDIA_TRACKS = setOf("pict", "vide", "auxv", "soun")

    /** A list of extents longer than any camera writes: a file made to keep us busy. */
    private const val MAX_EXTENTS = 1 shl 16

    /** Exif with no fields: where the TIFF starts, JPEG's prefix, an empty directory. */
    private val EMPTY_EXIF = "\u0000\u0000\u0000\u0006Exif\u0000\u0000II*\u0000\u0008\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000".encodeToByteArray()
    private val EMPTY_XMP = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>".encodeToByteArray()

    fun matches(b: ByteArray): Boolean {
        val r = ByteReader(b)
        if (!r.matches(4, "ftyp") || b.size < 12) return false
        if (r.fourCc(8) in IMAGE_BRANDS) return true
        // A maker's own main brand, with the standard ones listed after it.
        val end = minOf(r.u32be(0), b.size.toLong()).toInt()
        return (16..end - 4 step 4).any { r.fourCc(it) in IMAGE_BRANDS }
    }

    fun strip(b: ByteArray): ByteArray = Job(b).run()

    private class Box(
        val type: String,
        val start: Int,
        /** Where its content starts, after the size and type. */
        val body: Int,
        val end: Int,
        /** Whether its size says "until the end of the file". */
        val open: Boolean,
    )

    /** A run of bytes of an item. */
    private class Extent(
        val start: Int,
        val end: Int,
    )

    private class Item(
        val type: String,
        /** An `mime` item's content type. */
        val contentType: String,
    )

    private class Job(
        source: ByteArray,
    ) {
        val out = source.copyOf()
        val r = ByteReader(out)

        /** What must not change: every byte some picture or table is read from. */
        val pictures = mutableListOf<Extent>()
        val metadata = mutableListOf<Extent>()
        val padding = mutableListOf<Extent>()

        /** Writes over the metadata, run once it is known that no picture shares its bytes. */
        val writes = mutableListOf<() -> Unit>()

        fun run(): ByteArray {
            val boxes = topLevelBoxes()
            if (boxes.none { it.type == "meta" || it.type == "moov" }) malformed("no picture")
            for (box in boxes) {
                when (box.type) {
                    "meta" -> {
                        meta(box)
                    }

                    "moov" -> {
                        movie(box)
                    }

                    "mdat" -> {
                        pictures += Extent(box.start, box.body)
                    }

                    in KEPT_BOXES -> {
                        pictures += Extent(box.start, box.end)
                    }

                    else -> {
                        blank(box)
                    }
                }
            }
            if (overlaps()) malformed("metadata shares its bytes with the picture")
            writes.forEach { it() }

            val lastKept = boxes.last { it.type in KEPT_BOXES }
            val referenced = (pictures + metadata).maxOf { it.end }
            // A last box that runs to the end of the file also swallows what was appended to it. A
            // sequence's samples are found through other tables, so there it has to stay.
            val end = if (lastKept.open && boxes.none { it.type == "moov" }) maxOf(referenced, lastKept.body) else lastKept.end
            if (referenced > end) malformed("the picture lies outside its boxes")
            return if (end == out.size) out else out.copyOf(end)
        }

        /** The file's own boxes: a second `ftyp`, or bytes that are no box, start something appended to it. */
        private fun topLevelBoxes(): List<Box> {
            val boxes = mutableListOf<Box>()
            var at = 0
            while (at < out.size) {
                val hasPicture = boxes.any { it.type == "meta" || it.type == "moov" }
                val box = boxAt(at, out.size)
                if (box == null) {
                    // The picture itself cut short isn't an appendix.
                    val broken = out.size - at >= 8 && r.fourCc(at + 4) in KEPT_BOXES
                    if (hasPicture && !broken) break
                    malformed("cut short")
                }
                if (box.type == "ftyp" && boxes.isNotEmpty()) break
                boxes += box
                at = box.end
            }
            return boxes
        }

        /** The box at [at], or null when no whole box fits before [limit]. */
        private fun boxAt(
            at: Int,
            limit: Int,
        ): Box? {
            if (limit - at < 8) return null
            val short = r.u32be(at)
            val type = r.fourCc(at + 4)
            if (short == 1L && limit - at < 16) return null
            val header = if (short == 1L) 16 else 8
            val size =
                when (short) {
                    0L -> (limit - at).toLong()
                    1L -> r.u64be(at + 8)
                    else -> short
                }
            if (size < header || size > limit - at) return null
            return Box(type, at, at + header, at + size.toInt(), short == 0L)
        }

        private fun children(
            from: Int,
            end: Int,
        ): List<Box> {
            val boxes = mutableListOf<Box>()
            var at = from
            while (at < end) {
                val box = boxAt(at, end) ?: malformed("cut short")
                boxes += box
                at = box.end
            }
            return boxes
        }

        private fun zero(
            from: Int,
            end: Int,
        ) {
            if (from < end) writes += { out.fill(0, from, end) }
        }

        /** Turns [box] into empty padding of the same size. */
        private fun blank(box: Box) {
            padding += Extent(box.start, box.end)
            writes += { "free".encodeToByteArray().copyInto(out, box.start + 4) }
            zero(box.body, box.end)
        }

        /** Past the version and flags, which QuickTime's kind of `meta` leaves out. */
        private fun metaContent(box: Box): Int = if (r.matches(box.body + 4, "hdlr")) box.body else box.body + 4

        private fun meta(box: Box) {
            val boxes = children(metaContent(box), box.end)

            fun only(type: String): Box? {
                if (boxes.count { it.type == type } > 1) malformed("two $type boxes")
                return boxes.firstOrNull { it.type == type }
            }
            val data = only("idat")
            pictures += Extent(box.start, data?.body ?: box.end)
            if (data != null) pictures += Extent(data.end, box.end)

            for (child in boxes) {
                if (child.type == "iprp") {
                    properties(child)
                } else if (child.type !in KEPT_IN_META) {
                    // Inside the box's own kept range, which it doesn't overlap as far as readers are concerned.
                    writes += { "free".encodeToByteArray().copyInto(out, child.start + 4) }
                    zero(child.body, child.end)
                }
            }

            val items = only("iinf")?.let(::itemTypes).orEmpty()
            only("iloc")?.let { places(it, items, data) }
        }

        /** What the file says about its items that isn't needed to draw them: a description, when it was made or changed. */
        private fun properties(box: Box) {
            for (container in children(box.body, box.end)) {
                if (container.type != "ipco") continue
                for (property in children(container.body, container.end)) {
                    when (property.type) {
                        "udes", "crtt", "mdft" -> zero(property.body + 4, property.end)
                        "uuid" -> zero(property.body + 16, property.end)
                    }
                }
            }
        }

        private fun itemTypes(box: Box): Map<Long, Item> {
            val version = r.u8(box.body)
            val items = mutableMapOf<Long, Item>()
            for (entry in children(box.body + if (version == 0) 6 else 8, box.end)) {
                if (entry.type != "infe") continue
                val entryVersion = r.u8(entry.body)
                if (entryVersion !in 2..3) malformed("unknown item entry")
                val id = if (entryVersion == 2) r.u16be(entry.body + 4).toLong() else r.u32be(entry.body + 4)
                // The id, then the index of its protection.
                val typeAt = entry.body + if (entryVersion == 2) 8 else 10
                if (typeAt + 4 > entry.end) malformed("cut short")
                val type = r.fourCc(typeAt)
                if (type !in PICTURE_ITEMS && type !in METADATA_ITEMS) malformed("unknown item type")
                var contentType = ""
                if (type == "mime") {
                    val name = endOfText(typeAt + 4, entry.end)
                    val until = endOfText(name, entry.end)
                    contentType = out.decodeToString(name, maxOf(name, until - 1))
                }
                if (items.put(id, Item(type, contentType)) != null) malformed("two items with one id")
            }
            return items
        }

        /** One past the zero that ends the text at [from], or [end]. */
        private fun endOfText(
            from: Int,
            end: Int,
        ): Int {
            var at = from
            while (at < end) if (out[at++] == 0.toByte()) return at
            return end
        }

        /**
         * Reads where each item's bytes are, and sorts them into pictures and metadata. What lies
         * [within] a box that is written over whole needs nothing more.
         */
        private fun places(
            box: Box,
            items: Map<Long, Item>,
            data: Box?,
            within: Box? = null,
        ) {
            val version = r.u8(box.body)
            if (version > 2) malformed("unknown item table")
            var at = box.body + 4
            val sizes = r.u16be(at)
            val offsetSize = sizes shr 12
            val lengthSize = (sizes shr 8) and 0xF
            val baseSize = (sizes shr 4) and 0xF
            val indexSize = if (version == 0) 0 else sizes and 0xF
            at += 2
            val count = if (version < 2) r.u16be(at).toLong() else r.u32be(at)
            at += if (version < 2) 2 else 4

            fun number(size: Int): Long =
                when (size) {
                    0 -> 0L
                    4 -> r.u32be(at)
                    8 -> r.u64be(at)
                    else -> malformed("unknown item table")
                }.also { at += size }

            var extents = 0
            for (i in 0 until count) {
                val id = if (version < 2) r.u16be(at).toLong() else r.u32be(at)
                at += if (version < 2) 2 else 4
                val method = if (version == 0) 0 else (r.u16be(at) and 0xF).also { at += 2 }
                val elsewhere = r.u16be(at) != 0
                at += 2
                val base = number(baseSize)
                val extentCount = r.u16be(at)
                at += 2
                extents += extentCount
                if (extents > MAX_EXTENTS) malformed("too many pieces")

                val item = items[id] ?: malformed("an item of no kind")
                val isPicture = item.type in PICTURE_ITEMS
                val source =
                    when (method) {
                        0 -> Extent(0, out.size)
                        1 -> data?.let { Extent(it.body, it.end) } ?: malformed("no item data")
                        else -> null
                    }
                if (!isPicture && (source == null || elsewhere)) malformed("metadata out of reach")

                val pieces = mutableListOf<Extent>()
                repeat(extentCount) {
                    number(indexSize)
                    val offset = number(offsetSize)
                    val length = number(lengthSize)
                    if (source != null && !elsewhere) pieces += piece(source, base, offset, length)
                }
                if (at > box.end) malformed("cut short")
                if (isPicture) {
                    if (item.type == "jpeg" && holdsJpegMetadata(pieces)) malformed("a JPEG inside it holds metadata")
                    pictures += pieces
                } else {
                    val outside = pieces.filterNot { within != null && it.start >= within.start && it.end <= within.end }
                    metadata += outside
                    writes += { overwrite(outside, item) }
                }
            }
        }

        private fun piece(
            source: Extent,
            base: Long,
            offset: Long,
            length: Long,
        ): Extent {
            val available = (source.end - source.start).toLong()
            // Checked one by one: hostile values would overflow a sum.
            if (base !in 0..available || offset !in 0..available - base) malformed("an item lies outside the file")
            val start = base + offset
            // No length means the rest of the source.
            val size = if (length == 0L) available - start else length
            if (size !in 0..available - start) malformed("an item lies outside the file")
            return Extent(source.start + start.toInt(), source.start + (start + size).toInt())
        }

        private fun holdsJpegMetadata(pieces: List<Extent>): Boolean =
            pieces.any { piece ->
                (piece.start until piece.end).any { r.u8(it) == 0xFF && it + 1 < piece.end && r.u8(it + 1).let { marker -> marker == 0xE1 || marker == 0xED } }
            }

        /** Fills [pieces] with an empty item of the same kind and the same length. */
        private fun overwrite(
            pieces: List<Extent>,
            item: Item,
        ) {
            val total = pieces.sumOf { (it.end - it.start).toLong() }
            val isXmp = item.type == "mime" && item.contentType.contains("xml")
            val empty =
                if (item.type == "Exif") {
                    EMPTY_EXIF
                } else if (isXmp) {
                    EMPTY_XMP
                } else {
                    null
                }
            // XML is padded with spaces, everything else with zeros.
            val padding = if (isXmp) ' '.code.toByte() else 0
            val content = empty?.takeIf { it.size <= total }
            var written = 0
            for (piece in pieces) {
                for (at in piece.start until piece.end) {
                    out[at] = if (content != null && written < content.size) content[written++] else padding
                }
            }
        }

        /** An image sequence's tables: its tags go, its dates become zero, and a track of anything but media is refused. */
        private fun movie(box: Box) {
            pictures += Extent(box.start, box.end)
            for (child in children(box.body, box.end)) {
                when (child.type) {
                    "mvhd" -> undated(child)
                    "trak" -> track(child)
                    "udta", "meta", "uuid" -> tags(child)
                }
            }
        }

        private fun track(box: Box) {
            for (child in children(box.body, box.end)) {
                when (child.type) {
                    "tkhd" -> {
                        undated(child)
                    }

                    "udta", "meta", "uuid" -> {
                        tags(child)
                    }

                    "mdia" -> {
                        for (part in children(child.body, child.end)) {
                            if (part.type == "mdhd") undated(part)
                            // Version and flags and a zero, then the kind of track.
                            if (part.type == "hdlr" && r.fourCc(part.body + 8) !in MEDIA_TRACKS) malformed("a track of metadata")
                        }
                    }
                }
            }
        }

        /** Tags inside the tables, which are kept as a whole: only this part of them is written over. */
        private fun tags(box: Box) {
            if (box.type == "meta") {
                // The Exif and XMP it lists may lie outside it, and have to go too.
                val boxes = children(metaContent(box), box.end)
                val items = boxes.filter { it.type == "iinf" }.flatMap { itemTypes(it).entries }.associate { it.key to it.value }
                if (items.values.any { it.type in PICTURE_ITEMS }) malformed("a track with pictures of its own")
                boxes.filter { it.type == "iloc" }.forEach { places(it, items, boxes.firstOrNull { data -> data.type == "idat" }, box) }
            }
            writes += { "free".encodeToByteArray().copyInto(out, box.start + 4) }
            zero(box.body, box.end)
        }

        /** Clears when it was made and last changed. */
        private fun undated(box: Box) {
            val dates = if (r.u8(box.body) == 1) 16 else 8
            if (box.end - box.body < 4 + dates) malformed("cut short")
            zero(box.body + 4, box.body + 4 + dates)
        }

        /** Whether some metadata shares a byte with what a picture is read from. */
        private fun overlaps(): Boolean {
            val all = pictures.map { it to true } + (metadata + padding).map { it to false }
            var pictureEnd = 0
            var metadataEnd = 0
            for ((extent, isPicture) in all.filter { it.first.start < it.first.end }.sortedBy { it.first.start }) {
                if (extent.start < if (isPicture) metadataEnd else pictureEnd) return true
                if (isPicture) pictureEnd = maxOf(pictureEnd, extent.end) else metadataEnd = maxOf(metadataEnd, extent.end)
            }
            return false
        }
    }
}
