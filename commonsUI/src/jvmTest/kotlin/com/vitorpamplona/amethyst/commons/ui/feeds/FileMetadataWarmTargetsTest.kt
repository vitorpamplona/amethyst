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
package com.vitorpamplona.amethyst.commons.ui.feeds

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip94FileMetadata.FileMetadataEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileMetadataWarmTargetsTest {
    private val author = "805b53c94e7333b742b54cb38215fb060fd7704ffa97e3d6a90494da2086b978"
    private val gif = "https://media.tenor.com/bJjgWhJox2AAAAAM/carls-jr-western-bacon-cheeseburger.gif"

    private fun note(content: String): Note {
        val event =
            Event.fromJson(
                Event(
                    id = "4901e4421cd384c904f3c2c9011533f2cadd3590f8525a9e262e0cf8247d10c4",
                    pubKey = author,
                    createdAt = 1798904124,
                    kind = FileMetadataEvent.KIND,
                    tags = arrayOf(arrayOf("url", gif), arrayOf("m", "image/gif")),
                    content = content,
                    sig = "",
                ).toJson(),
            ) as FileMetadataEvent
        return Note(event.id).also {
            it.loadEvent(event, User(author, UserContext { addr -> AddressableNote(addr) }), emptyList())
        }
    }

    @Test
    fun gifdexJsonBodyWarmsOnlyTheFileNotThePageUrl() {
        val targets =
            note(
                "{\"title\":\"Carls Jr GIF\",\"sourceUrl\":\"$gif\"," +
                    "\"pageUrl\":\"https://tenor.com/view/carls-jr-breakfast-burger-gif-615461207330770779\"}",
            ).collectWarmTargets()!!

        val images = mutableListOf<String>()
        targets.forEachImage { url, _ -> images += url }
        assertEquals(listOf(gif), images)
        assertTrue(targets.links.isEmpty(), "links: ${targets.links}")
    }
}
