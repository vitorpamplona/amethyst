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
package com.vitorpamplona.amethyst.commons.video.hls

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HlsPartTargetCheckTest {
    private val master =
        """
        #EXTM3U
        #EXT-X-MEDIA:TYPE=AUDIO,URI="audio/live.m3u8",GROUP-ID="a",NAME="audio",DEFAULT=YES
        #EXT-X-STREAM-INF:BANDWIDTH=9830400,AUDIO="a"
        hd/live.m3u8?vt=abc
        #EXT-X-STREAM-INF:BANDWIDTH=2030400,AUDIO="a"
        sd/live.m3u8?vt=abc
        """.trimIndent()

    // zap.stream's, as served on 2026-12-29.
    private val overrunning =
        """
        #EXTM3U
        #EXT-X-VERSION:6
        #EXT-X-PART-INF:PART-TARGET=0.5
        #EXT-X-TARGETDURATION:2
        #EXTINF:2,
        7039.m4s
        #EXT-X-PART:URI="7040.m4s",DURATION=0.5200000000004366,INDEPENDENT=YES,BYTERANGE="211912@0"
        #EXT-X-PART:URI="7040.m4s",DURATION=0.4399999999986903,BYTERANGE="140284@573612"
        """.trimIndent()

    private val withinTarget = overrunning.replace("PART-TARGET=0.5", "PART-TARGET=0.6")

    private val plain = "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:2,\n1.ts\n"

    @Test
    fun aPartLongerThanItsTargetIsAnOverrun() {
        assertTrue(HlsPartTargetCheck.partsOverrunTarget(overrunning))
        assertFalse(HlsPartTargetCheck.partsOverrunTarget(withinTarget))
        assertFalse(HlsPartTargetCheck.partsOverrunTarget(plain))
        assertTrue(HlsPartTargetCheck.partsOverrunTarget(overrunning.replace("\n", "\r\n")))
    }

    @Test
    fun theFirstVariantAndRenditionResolveAgainstTheMaster() {
        assertEquals(
            listOf("https://cdn.example/s/hd/live.m3u8?vt=abc", "https://cdn.example/s/audio/live.m3u8"),
            HlsPartTargetCheck.firstChildren(master, "https://cdn.example/s/live.m3u8"),
        )
        assertEquals(emptyList(), HlsPartTargetCheck.firstChildren(plain, "https://cdn.example/s/live.m3u8"))
    }

    private fun checkOver(playlists: Map<String, String>): Pair<HlsPartTargetCheck, MutableList<String>> {
        val asked = mutableListOf<String>()
        val check =
            HlsPartTargetCheck { url ->
                asked += url
                playlists[url]?.let { HlsPartTargetCheck.Fetched(it, url) }
            }
        return check to asked
    }

    @Test
    fun aMultivariantStreamWhoseVariantOverrunsIsRefusedAndTheVerdictKept() =
        runTest {
            val (check, asked) =
                checkOver(
                    mapOf(
                        "https://cdn.example/s/live.m3u8" to master,
                        "https://cdn.example/s/hd/live.m3u8?vt=abc" to overrunning,
                        "https://cdn.example/s/audio/live.m3u8" to withinTarget,
                    ),
                )
            assertTrue(check.refusedByAvFoundation("https://cdn.example/s/live.m3u8"))
            assertEquals(3, asked.size, asked.toString())
            assertTrue(check.refusedByAvFoundation("https://cdn.example/s/live.m3u8"))
            assertEquals(3, asked.size, "the second play asks nothing")
        }

    @Test
    fun validLowLatencyAndPlainStreamsPlayDirect() =
        runTest {
            val (check, _) =
                checkOver(
                    mapOf(
                        "https://a.example/ll.m3u8" to withinTarget,
                        "https://a.example/plain.m3u8" to plain,
                    ),
                )
            assertFalse(check.refusedByAvFoundation("https://a.example/ll.m3u8"))
            assertFalse(check.refusedByAvFoundation("https://a.example/plain.m3u8"))
        }

    @Test
    fun aStreamThatCannotBeReadPlaysDirectAndIsAskedAgain() =
        runTest {
            val (check, asked) = checkOver(emptyMap())
            assertFalse(check.refusedByAvFoundation("https://down.example/live.m3u8"))
            assertFalse(check.refusedByAvFoundation("https://down.example/live.m3u8"))
            assertEquals(2, asked.size, "nothing kept from a check that could not tell")
        }
}
