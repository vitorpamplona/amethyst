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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnEnvelope
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CordnStickersTest {
    private val alice = "a".repeat(64)

    private fun message(
        content: String,
        vararg tags: Array<String>,
    ) = CordnDeliveredMessage(
        CordnEnvelope(id = "1".repeat(64), pubKey = alice, createdAt = 1, kind = CordnMessageKinds.TEXT, tags = arrayOf(*tags), content = content),
        1,
    )

    // What Staircase sends for its built-in "on-my-way" sticker.
    private val staircaseTag =
        arrayOf(
            "emoji-media",
            "name on-my-way",
            "url https://blossom.example/" + "ab".repeat(32),
            "m image/png",
            "filename on-my-way.png",
            "x " + "cd".repeat(32),
            "n " + "ef".repeat(12),
            "v cordn-em-v1",
        )

    @Test
    fun aWholeShortcodeWithItsEmojiMediaTagIsASticker() {
        val sticker = CordnStickers.of(message(":on-my-way:", staircaseTag), ":on-my-way:")
        assertEquals("on-my-way", sticker?.name)
        assertEquals("https://blossom.example/" + "ab".repeat(32), sticker?.media?.url)
    }

    @Test
    fun aPublicEmojiTagIsAStickerToo() {
        val sticker = CordnStickers.of(message(":wave:", arrayOf("emoji", "wave", "https://x.example/wave.png")), " :wave: ")
        assertEquals("https://x.example/wave.png", sticker?.url)
    }

    @Test
    fun textAroundIt_anUnknownName_orADeletedMessage_isNot() {
        assertNull(CordnStickers.of(message("on my way :on-my-way:", staircaseTag), "on my way :on-my-way:"))
        assertNull(CordnStickers.of(message(":other:", staircaseTag), ":other:"))
        assertNull(CordnStickers.of(message(":on-my-way:"), ":on-my-way:"))
        assertNull(CordnStickers.of(message(":on-my-way:", staircaseTag), null))
    }
}
