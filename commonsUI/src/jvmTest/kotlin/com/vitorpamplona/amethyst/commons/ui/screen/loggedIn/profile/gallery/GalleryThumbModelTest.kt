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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.gallery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A gallery cell asked the image loader for a frame of a bare `.mp4`, which downloads the whole
 * video, whatever the user's video setting said. It now follows that setting like the feed does.
 */
class GalleryThumbModelTest {
    private val mp4 = "https://example.com/movie.mp4"

    @Test
    fun aBareVideoIsNotFetchedWhenVideosDontStart() {
        assertNull(galleryThumbModel(mp4, "video/mp4", isVideo = true, artworkUri = null, startVideoPlayback = false))
    }

    @Test
    fun aBareVideoGivesAFrameWhenVideosStart() {
        assertEquals(mp4, galleryThumbModel(mp4, "video/mp4", isVideo = true, artworkUri = null, startVideoPlayback = true))
    }

    @Test
    fun artworkAndPicturesAlwaysLoad() {
        assertEquals("https://example.com/cover.jpg", galleryThumbModel(mp4, "video/mp4", isVideo = true, artworkUri = "https://example.com/cover.jpg", startVideoPlayback = false))
        assertEquals("https://example.com/a.jpg", galleryThumbModel("https://example.com/a.jpg", "image/jpeg", isVideo = false, artworkUri = null, startVideoPlayback = false))
    }

    @Test
    fun anHlsPlaylistIsNeverSentToTheImageLoader() {
        assertNull(galleryThumbModel("https://example.com/live.m3u8", null, isVideo = true, artworkUri = null, startVideoPlayback = true))
    }
}
