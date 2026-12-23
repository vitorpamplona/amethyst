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
package com.vitorpamplona.amethyst.commons.music.actions

import com.vitorpamplona.quartz.experimental.music.track.MusicTrackEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate

/**
 * Music tracks (kind 36787) as the app's track editor and `amy music` build them: a new track, or
 * a new version of [existing] that keeps its address and the tags the editor does not show.
 * Pure: the callers sign and send.
 */
object MusicTrackTemplates {
    data class Track(
        val title: String,
        val artist: String,
        val audioUrl: String,
        val description: String = "",
        val coverUrl: String? = null,
        val album: String? = null,
        val durationSeconds: Int? = null,
        val format: String? = null,
    )

    fun track(
        track: Track,
        existing: MusicTrackEvent? = null,
    ): EventTemplate<MusicTrackEvent> =
        if (existing != null) {
            MusicTrackEvent.edit(
                earlierVersion = existing,
                title = track.title,
                artist = track.artist,
                url = track.audioUrl,
                description = track.description,
                image = track.coverUrl,
                album = track.album,
                duration = track.durationSeconds,
                format = track.format,
            )
        } else {
            MusicTrackEvent.build(
                title = track.title,
                artist = track.artist,
                url = track.audioUrl,
                description = track.description,
                image = track.coverUrl,
                album = track.album,
                duration = track.durationSeconds,
                format = track.format,
            )
        }
}
