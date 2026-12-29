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
package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoCompressionRules
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoInfo
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoResolution
import kotlinx.coroutines.test.runTest
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoPreparerTest {
    private val folder = createTempDirectory("preparer").toFile()
    private val picked = File(folder, "clip.mp4").apply { writeBytes(ByteArray(1000)) }.toOkioPath()

    /** Writes files of the sizes it is told to; null is a tool that can't. */
    private inner class FakeTranscoder(
        override val support: VideoCompressionSupport = VideoCompressionSupport.Supported,
        val encodedBytes: Int? = 100,
        val strippedBytes: Int? = 990,
        override val encodesH265: Boolean = false,
        val probed: ProbedVideo? = ProbedVideo(VideoInfo(VideoResolution(1080, 1920), 30f), 5_000, false),
    ) : VideoTranscoder {
        var target: VideoTarget? = null

        private fun write(
            name: String,
            bytes: Int?,
        ) = bytes?.let { TranscodedVideo(File(folder, name).apply { writeBytes(ByteArray(it)) }.toOkioPath(), "video/mp4", 0, 0) }

        override suspend fun probe(source: Path) = probed

        override suspend fun compress(
            source: Path,
            target: VideoTarget,
            onProgress: (Double) -> Unit,
        ): TranscodedVideo? {
            this.target = target
            return write("encoded.mp4", encodedBytes)
        }

        override suspend fun convertGif(
            source: Path,
            bitrate: Int,
            onProgress: (Double) -> Unit,
        ) = write("gif.mp4", encodedBytes)

        override suspend fun strip(source: Path) = write("clean.mp4", strippedBytes)

        override suspend fun trim(
            source: Path,
            trim: VideoTrim,
        ) = write("trimmed.mp4", strippedBytes)

        override suspend fun frames(
            source: Path,
            times: List<Long>,
            maxEdge: Int,
        ): List<ByteArray?> = times.map { null }
    }

    private suspend fun FakeTranscoder.prepare(
        quality: CompressorQuality = CompressorQuality.MEDIUM,
        useH265: Boolean = false,
        strip: Boolean = true,
        type: String = "video/mp4",
    ) = VideoPreparer(this, UploadFiles()).prepare(picked, type, quality, useH265, strip, convertGifToMp4 = true) {}

    @AfterTest
    fun cleanUp() = assertTrue(folder.deleteRecursively())

    @Test
    fun sendsTheEncodedVideoAtTheLevelsSize() =
        runTest {
            val transcoder = FakeTranscoder()
            val sent = transcoder.prepare()

            assertEquals("encoded.mp4", sent?.path?.name)
            assertEquals(true, sent?.stripped)
            val rule = VideoCompressionRules.ruleFor(CompressorQuality.MEDIUM, VideoResolution(1080, 1920).getStandard())!!
            assertEquals(minOf(1080, rule.shortSide), transcoder.target?.width)
            assertEquals(rule.getBitrateBps(30f, false), transcoder.target?.bitrate)
        }

    @Test
    fun sendsTheCleanOriginalWhenEncodingFailsOrDoesNotHelp() =
        runTest {
            val failed = FakeTranscoder(encodedBytes = null).prepare()
            assertEquals("clean.mp4", failed?.path?.name)
            assertTrue(failed?.notices?.single() is UploadNotice.VideoCompressionFailed)

            val larger = FakeTranscoder(encodedBytes = 1000).prepare()
            assertEquals("clean.mp4", larger?.path?.name)
            assertEquals(listOf<UploadNotice>(UploadNotice.CompressionNotSmaller), larger?.notices)
            assertFalse(File(folder, "encoded.mp4").exists())
        }

    @Test
    fun onlyStripsWhereNothingEncodes() =
        runTest {
            val sent = FakeTranscoder(support = VideoCompressionSupport.Unsupported).prepare()
            assertEquals("clean.mp4", sent?.path?.name)
            assertEquals(emptyList(), sent?.notices)
            assertEquals("clean.mp4", FakeTranscoder().prepare(quality = CompressorQuality.UNCOMPRESSED)?.path?.name)
            assertEquals("clean.mp4", FakeTranscoder().prepare(type = "audio/mp4")?.path?.name)
        }

    @Test
    fun saysWhenItCouldNotStrip() =
        runTest {
            val sent = FakeTranscoder(encodedBytes = null, strippedBytes = null).prepare()
            assertEquals(picked, sent?.path)
            assertEquals(false, sent?.stripped)
        }

    @Test
    fun leavesAFileAloneWhenNothingIsAsked() =
        runTest {
            assertNull(FakeTranscoder().prepare(quality = CompressorQuality.UNCOMPRESSED, strip = false))
            assertNull(FakeTranscoder().prepare(type = "image/jpeg"))
        }

    @Test
    fun saysWhenH265WasNotPossible() =
        runTest {
            val transcoder = FakeTranscoder()
            assertEquals(listOf<UploadNotice>(UploadNotice.HevcUnavailable), transcoder.prepare(useH265 = true)?.notices)
            assertEquals(false, transcoder.target?.h265)
        }

    @Test
    fun anUnreadableVideoKeepsItsSize() {
        val target = VideoPreparer.targetFor(null, CompressorQuality.MEDIUM, false)
        assertNull(target.width)
        assertEquals(VideoCompressionRules.PROBE_FAILED_BITRATE_BPS, target.bitrate)
    }
}
