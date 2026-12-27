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
package com.vitorpamplona.amethyst.commons.service.upload

import java.io.File

/** What became of the camera metadata (EXIF: GPS position, time, device) of a file on its way to a server. */
enum class MetadataOutcome(
    val code: String,
) {
    /** The bytes sent carry none: it was cut out, or the image was re-encoded without it. */
    STRIPPED("stripped"),

    /** A JPEG that had none to begin with. */
    NONE_FOUND("none_found"),

    /** The user asked for the file as it is. */
    KEPT("kept"),

    /** Not a JPEG: sent as it is, with whatever it embeds. */
    NOT_SUPPORTED("not_supported"),

    /** A JPEG whose EXIF could not be removed: it is still there. */
    FAILED("failed"),
    ;

    companion object {
        /** What [withPreparedMediaFile] did to [source], given the file it [prepared]. */
        fun of(
            source: File,
            prepared: File,
            stripExif: Boolean,
        ): MetadataOutcome =
            when {
                prepared != source -> {
                    STRIPPED
                }

                !stripExif -> {
                    KEPT
                }

                ImageFormatSniffer.sniff(source) !is ImageFormat.Jpeg -> {
                    NOT_SUPPORTED
                }

                else -> {
                    val bytes = source.readBytes()
                    // stripExif hands the original back both when there is nothing to cut and when it fails.
                    if (JpegSegments.withoutExif(bytes)?.size == bytes.size) NONE_FOUND else FAILED
                }
            }
    }
}
