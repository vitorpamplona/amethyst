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

import com.vitorpamplona.quartz.experimental.music.playlist.MusicPlaylistEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Music playlists (kind 34139) as the app's playlist editor, its "Add to playlist" sheet and
 * `amy music playlist` build them. An edit keeps the address and the tags the editor does not show;
 * [Playlist.tracks] is then the whole list, in order. Pure: the callers sign and send.
 */
object MusicPlaylistTemplates {
    data class Playlist(
        val title: String,
        /** The short description, a tag. */
        val description: String? = null,
        /** The long-form notes, the event's content. */
        val notes: String = "",
        val coverUrl: String? = null,
        val tracks: List<Address> = emptyList(),
        val isPrivate: Boolean = false,
        val isCollaborative: Boolean = false,
    )

    /** What the editor starts from for [existing]. */
    fun draftOf(existing: MusicPlaylistEvent): Playlist =
        Playlist(
            title = existing.title().orEmpty(),
            description = existing.description(),
            notes = existing.content,
            coverUrl = existing.image(),
            tracks = existing.trackAddresses(),
            isPrivate = existing.isPrivate(),
            isCollaborative = existing.isCollaborative(),
        )

    fun playlist(
        playlist: Playlist,
        existing: MusicPlaylistEvent? = null,
    ): EventTemplate<MusicPlaylistEvent> =
        if (existing != null) {
            MusicPlaylistEvent.edit(
                earlierVersion = existing,
                title = playlist.title.trim(),
                content = playlist.notes,
                image = playlist.coverUrl?.ifBlank { null },
                description = playlist.description?.ifBlank { null },
                tracks = playlist.tracks,
                isPrivate = playlist.isPrivate,
                isCollaborative = playlist.isCollaborative,
            )
        } else {
            MusicPlaylistEvent.build(
                title = playlist.title.trim(),
                content = playlist.notes,
                image = playlist.coverUrl?.ifBlank { null },
                description = playlist.description?.ifBlank { null },
                tracks = playlist.tracks,
                isPrivate = playlist.isPrivate,
                isCollaborative = playlist.isCollaborative,
            )
        }

    fun addTrack(
        playlist: MusicPlaylistEvent,
        track: Address,
    ): EventTemplate<MusicPlaylistEvent> = MusicPlaylistEvent.addTrack(playlist, track)

    fun removeTrack(
        playlist: MusicPlaylistEvent,
        track: Address,
    ): EventTemplate<MusicPlaylistEvent> = MusicPlaylistEvent.removeTrack(playlist, track)

    /**
     * [playlist] with each of [add] appended (once) and each of [remove] gone, as one new version.
     * Every other tag stays as it is, the relay hints of the tracks that stay among them.
     */
    fun change(
        playlist: MusicPlaylistEvent,
        add: List<Address> = emptyList(),
        remove: List<Address> = emptyList(),
    ): EventTemplate<MusicPlaylistEvent> {
        val gone = remove.toSet()
        val held = playlist.trackAddresses().toSet()
        val tags =
            playlist.tags.filterNot { ATag.parseAddress(it) in gone } +
                add.distinct().filter { it !in held && it !in gone }.map { arrayOf(ATag.TAG_NAME, it.toValue()) }
        return EventTemplate(TimeUtils.nextCreatedAt(playlist.createdAt), MusicPlaylistEvent.KIND, tags.toTypedArray(), playlist.content)
    }
}
