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

import com.vitorpamplona.quartz.utils.Log
import org.apache.commons.imaging.formats.jpeg.exif.ExifRewriter
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants
import org.apache.commons.imaging.formats.tiff.write.TiffOutputSet
import java.io.ByteArrayOutputStream
import java.io.File

/** What became of a file handed to [MediaCompressor.stripJpeg]. */
sealed interface JpegStrip {
    /** The caller owns [file], a temp under [AmethystTempDir]. */
    class Stripped(
        val file: File,
    ) : JpegStrip

    /** A JPEG with nothing to remove. */
    data object Clean : JpegStrip

    data object NotAJpeg : JpegStrip

    /** A JPEG that could not be cleaned: whatever it carries is still there. */
    class Failed(
        val cause: Exception,
    ) : JpegStrip
}

object MediaCompressor {
    /**
     * A copy of a JPEG without its metadata ([JpegSegments.withoutMetadata]): Exif, XMP, IPTC,
     * comments and anything appended to the picture. The orientation is written back.
     *
     * Caller owns the returned file's cleanup: the temp file lands under [AmethystTempDir] and is
     * NOT registered with deleteOnExit (long-running desktop sessions leaked under the old
     * behavior, see `docs/temp-file-cleanup-analysis.md`).
     */
    fun stripJpeg(file: File): JpegStrip {
        // Sniff the bytes rather than trusting the name: a camera JPEG handed
        // over as an extension-less temp file must still lose its GPS tags.
        if (ImageFormatSniffer.sniff(file) !is ImageFormat.Jpeg) return JpegStrip.NotAJpeg

        return try {
            val bytes = file.readBytes()
            // Cut by hand: Commons Imaging refuses a file with more than one Exif block (an editor
            // re-saving a camera photo adds its own), and the camera's, with the GPS, stays.
            val clean = JpegSegments.withoutMetadata(bytes) ?: throw IllegalArgumentException("malformed JPEG")
            if (clean.size == bytes.size) return JpegStrip.Clean
            // The orientation tag is the one EXIF field viewers need: without it a phone photo,
            // stored sideways, displays on its side. It says nothing about the person.
            val orientation = ExifOrientation.read(bytes)
            val result =
                if (orientation == ExifOrientation.NORMAL) {
                    clean
                } else {
                    val onlyOrientation = TiffOutputSet()
                    onlyOrientation.orCreateRootDirectory.add(TiffTagConstants.TIFF_TAG_ORIENTATION, orientation.toShort())
                    ByteArrayOutputStream().also { ExifRewriter().updateExifMetadataLossless(clean, it, onlyOrientation) }.toByteArray()
                }
            // It held only the orientation, already as written here.
            if (result.contentEquals(bytes)) return JpegStrip.Clean
            val stripped = AmethystTempDir.createTempFile("amethyst_stripped_", ".jpg")
            stripped.writeBytes(result)
            JpegStrip.Stripped(stripped)
        } catch (e: Exception) {
            JpegStrip.Failed(e)
        }
    }

    /** [stripJpeg] for a caller that sends [file] as it is when there is nothing to remove or the strip fails. */
    fun stripExif(file: File): File =
        when (val result = stripJpeg(file)) {
            is JpegStrip.Stripped -> {
                result.file
            }

            is JpegStrip.Failed -> {
                // Never silent: the UI promises the original is stripped before upload.
                Log.w("MediaCompressor", "Metadata strip failed for ${file.name}; the original is unstripped", result.cause)
                file
            }

            else -> {
                file
            }
        }
}
