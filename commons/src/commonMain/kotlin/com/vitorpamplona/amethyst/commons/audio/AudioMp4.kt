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
package com.vitorpamplona.amethyst.commons.audio

/** How the sound in an [audioMp4] file is encoded. */
sealed interface Mp4AudioCodec {
    /** Samples in one packet. */
    val samplesPerPacket: Int

    /** AAC, described by its `AudioSpecificConfig` (ISO 14496-3), as an encoder reports it. */
    class Aac(
        val config: ByteArray,
    ) : Mp4AudioCodec {
        override val samplesPerPacket: Int get() = 1024
    }

    /** Opus, always counted at 48 kHz. The first [preSkip] samples are the encoder's run-up and not played. */
    class Opus(
        val preSkip: Int = 312,
        override val samplesPerPacket: Int = 960,
    ) : Mp4AudioCodec
}

/**
 * An MP4 (M4A) file with one mono track made of [packets], for a platform whose encoder hands over bare
 * packets and has nothing to put them in a file (a browser's WebCodecs). The index comes before the sound,
 * so a player can start while it downloads. [samples] is the length of the sound, which the last packet
 * pads.
 */
fun audioMp4(
    codec: Mp4AudioCodec,
    sampleRate: Int,
    samples: Long,
    packets: List<ByteArray>,
): ByteArray {
    val preSkip = if (codec is Mp4AudioCodec.Opus) codec.preSkip else 0
    val ftyp =
        box("ftyp") {
            text("M4A ")
            int(0)
            text("M4A ")
            text("isom")
            text("mp42")
        }

    // The index names where the sound starts, and its own length doesn't depend on that number.
    fun moov(soundAt: Int) =
        box("moov") {
            fullBox("mvhd") {
                times()
                int(MOVIE_TIMESCALE)
                int(movieTime(samples, sampleRate))
                int(0x00010000) // speed 1
                short(0x0100) // volume 1
                zeros(10)
                matrix()
                zeros(24)
                int(2) // the next track's id
            }
            box("trak") {
                fullBox("tkhd", flags = 3) {
                    times()
                    int(1)
                    int(0)
                    int(movieTime(samples, sampleRate))
                    zeros(8)
                    short(0)
                    short(1)
                    short(0x0100)
                    short(0)
                    matrix()
                    zeros(8)
                }
                if (preSkip > 0) {
                    box("edts") {
                        fullBox("elst") {
                            int(1)
                            int(movieTime(samples, sampleRate))
                            int(preSkip)
                            int(0x00010000)
                        }
                    }
                }
                box("mdia") {
                    fullBox("mdhd") {
                        times()
                        int(sampleRate)
                        int(packets.size * codec.samplesPerPacket)
                        short(0x55C4) // language "und"
                        short(0)
                    }
                    fullBox("hdlr") {
                        int(0)
                        text("soun")
                        zeros(12)
                        text("Sound\u0000")
                    }
                    box("minf") {
                        fullBox("smhd") { int(0) }
                        box("dinf") {
                            fullBox("dref") {
                                int(1)
                                fullBox("url ", flags = 1) {}
                            }
                        }
                        box("stbl") {
                            fullBox("stsd") {
                                int(1)
                                sampleEntry(codec, sampleRate, packets)
                            }
                            fullBox("stts") {
                                int(1)
                                int(packets.size)
                                int(codec.samplesPerPacket)
                            }
                            // One chunk holds every packet.
                            fullBox("stsc") {
                                int(1)
                                int(1)
                                int(packets.size)
                                int(1)
                            }
                            fullBox("stsz") {
                                int(0)
                                int(packets.size)
                                packets.forEach { int(it.size) }
                            }
                            fullBox("stco") {
                                int(1)
                                int(soundAt)
                            }
                        }
                    }
                }
            }
        }

    val soundAt = ftyp.size + moov(0).size + BOX_HEADER
    val sound = packets.sumOf { it.size }
    val file = Mp4Bytes(soundAt + sound)
    file.bytes(ftyp)
    file.bytes(moov(soundAt))
    file.int(BOX_HEADER + sound)
    file.text("mdat")
    packets.forEach(file::bytes)
    return file.toByteArray()
}

private const val MOVIE_TIMESCALE = 1000
private const val BOX_HEADER = 8

private fun movieTime(
    samples: Long,
    sampleRate: Int,
): Int = (samples * MOVIE_TIMESCALE / sampleRate).toInt()

private fun Mp4Bytes.sampleEntry(
    codec: Mp4AudioCodec,
    sampleRate: Int,
    packets: List<ByteArray>,
) = box(if (codec is Mp4AudioCodec.Opus) "Opus" else "mp4a") {
    zeros(6)
    short(1) // where the sound is: this file
    zeros(8)
    short(1) // channels
    short(16)
    zeros(4)
    int(sampleRate shl 16)
    when (codec) {
        is Mp4AudioCodec.Opus -> {
            box("dOps") {
                byte(0)
                byte(1)
                short(codec.preSkip)
                int(sampleRate)
                short(0)
                byte(0)
            }
        }

        is Mp4AudioCodec.Aac -> {
            val largest = packets.maxOfOrNull { it.size } ?: 0
            val seconds = (packets.size * codec.samplesPerPacket.toLong() / sampleRate).coerceAtLeast(1)
            val average = (packets.sumOf { it.size.toLong() } * 8 / seconds).toInt()
            fullBox("esds") {
                // ES_Descriptor, holding a DecoderConfigDescriptor that holds the encoder's own config.
                descriptor(3, 3 + 5 + 13 + 5 + codec.config.size + 5 + 1) {
                    short(1)
                    byte(0)
                    descriptor(4, 13 + 5 + codec.config.size) {
                        byte(0x40) // MPEG-4 audio
                        byte(0x15) // a sound stream
                        byte(largest shr 16)
                        short(largest and 0xFFFF)
                        int(average)
                        int(average)
                        descriptor(5, codec.config.size) { bytes(codec.config) }
                    }
                    descriptor(6, 1) { byte(2) }
                }
            }
        }
    }
}

private fun box(
    type: String,
    content: Mp4Bytes.() -> Unit,
): ByteArray = Mp4Bytes().apply { box(type, content) }.toByteArray()

/** Big-endian numbers and nested boxes, into an array that grows. */
private class Mp4Bytes(
    capacity: Int = 1024,
) {
    private var buffer = ByteArray(capacity)
    private var size = 0

    fun toByteArray(): ByteArray = if (size == buffer.size) buffer else buffer.copyOf(size)

    private fun room(count: Int) {
        if (size + count > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + count))
    }

    fun byte(value: Int) {
        room(1)
        buffer[size++] = value.toByte()
    }

    fun short(value: Int) {
        byte(value shr 8)
        byte(value)
    }

    fun int(value: Int) {
        short(value shr 16)
        short(value)
    }

    fun zeros(count: Int) = repeat(count) { byte(0) }

    fun text(value: String) = bytes(value.encodeToByteArray())

    fun bytes(value: ByteArray) {
        room(value.size)
        value.copyInto(buffer, size)
        size += value.size
    }

    /** When it was made and changed. The file doesn't say. */
    fun times() = zeros(8)

    /** No rotation, no scaling. */
    fun matrix() = intArrayOf(0x00010000, 0, 0, 0, 0x00010000, 0, 0, 0, 0x40000000).forEach(::int)

    fun box(
        type: String,
        content: Mp4Bytes.() -> Unit,
    ) {
        val start = size
        int(0)
        text(type)
        content()
        val length = size - start
        for (i in 0 until 4) buffer[start + i] = (length shr (24 - 8 * i)).toByte()
    }

    fun fullBox(
        type: String,
        flags: Int = 0,
        content: Mp4Bytes.() -> Unit,
    ) = box(type) {
        int(flags)
        content()
    }

    /** An MPEG-4 descriptor, its length written over four bytes as most muxers do. */
    fun descriptor(
        tag: Int,
        length: Int,
        content: Mp4Bytes.() -> Unit,
    ) {
        byte(tag)
        byte(0x80 or (length shr 21))
        byte(0x80 or (length shr 14))
        byte(0x80 or (length shr 7))
        byte(length and 0x7F)
        content()
    }
}
