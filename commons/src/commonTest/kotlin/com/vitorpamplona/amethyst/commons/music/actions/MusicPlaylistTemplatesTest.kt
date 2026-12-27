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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MusicPlaylistTemplatesTest {
    private val me = "1".repeat(64)

    private fun track(d: String) = Address(36787, me, d)

    private fun signed(template: EventTemplate<MusicPlaylistEvent>) = MusicPlaylistEvent("a".repeat(64), me, template.createdAt, template.tags, template.content, "0".repeat(128))

    private fun playlist() =
        signed(
            MusicPlaylistTemplates.playlist(
                MusicPlaylistTemplates.Playlist("Mix", "short", "long notes", "https://x/c.png", listOf(track("a"), track("b")), isPrivate = true),
            ),
        )

    @Test
    fun savingADraftUntouchedKeepsThePlaylist() {
        val before = playlist()
        val after = signed(MusicPlaylistTemplates.playlist(MusicPlaylistTemplates.draftOf(before), before))
        assertEquals(before.dTag(), after.dTag())
        assertEquals(MusicPlaylistTemplates.draftOf(before), MusicPlaylistTemplates.draftOf(after))
        assertTrue(after.createdAt > before.createdAt)
    }

    @Test
    fun changingTracksKeepsTheRestAndTheOrder() {
        val before = playlist()
        val after = signed(MusicPlaylistTemplates.change(before, add = listOf(track("c"), track("a")), remove = listOf(track("b"))))
        assertEquals(listOf(track("a"), track("c")), after.trackAddresses())
        assertEquals("Mix", after.title())
        assertEquals("long notes", after.content)
        assertTrue(after.isPrivate())
    }

    @Test
    fun changingTracksKeepsTheRelayHintsOfTheOthers() {
        val hinted = arrayOf("a", track("a").toValue(), "wss://hint.example/")
        val before = MusicPlaylistEvent("a".repeat(64), me, 1, arrayOf(arrayOf("d", "p"), hinted, arrayOf("a", track("b").toValue(), "wss://b.example/")), "", "0".repeat(128))
        val after = MusicPlaylistTemplates.change(before, add = listOf(track("c")), remove = listOf(track("b")))
        assertEquals(listOf(hinted.toList(), listOf("a", track("c").toValue())), after.tags.filter { it[0] == "a" }.map { it.toList() })
    }
}
