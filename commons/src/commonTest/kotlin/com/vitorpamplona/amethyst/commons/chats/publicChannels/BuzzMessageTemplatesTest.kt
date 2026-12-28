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
package com.vitorpamplona.amethyst.commons.chats.publicChannels

import com.vitorpamplona.amethyst.commons.model.latestBuzzEdit
import com.vitorpamplona.quartz.buzz.stream.StreamMessageEditEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A Buzz message as the composer and amy write it, and what an edit of one keeps. */
class BuzzMessageTemplatesTest {
    private val gid = "7f1b2f0e-7c0a-4f0e-9d64-0b8f7f0d1c11"
    private val image = IMetaTag("https://w.example/media/a.png", mapOf("m" to listOf("image/png"), "x" to listOf("aa")))
    private val message = NostrSignerInternal(KeyPair())
    private val owner = NostrSignerInternal(KeyPair())

    private fun EventTemplate<*>.all(name: String) = tags.filter { it[0] == name }

    @Test
    fun aMessageLinksItsAttachmentsAndTagsItsWords() {
        val template =
            buzzMessageTemplate(
                channelId = gid,
                message = "look :wave: #cats\nhttps://w.example/media/a.png",
                emojis = listOf(EmojiUrlTag("wave", "https://e.example/w.png")),
                attachments = listOf(image),
                warning = "cute",
                expiresAt = 99L,
            )
        assertTrue("![image](https://w.example/media/a.png)" in template.content)
        assertEquals(1, template.all("imeta").size)
        assertEquals("wave", template.all("emoji").single()[1])
        assertEquals("cats", template.all("t").single()[1])
        assertEquals("cute", template.all("content-warning").single()[1])
        assertEquals("99", template.all("expiration").single()[1])
    }

    @Test
    fun anEditCarriesTheAttachmentsAndTheEmojiStillUsed() {
        val originalTags = arrayOf(image.toTagArray())
        val kept = carryBuzzAttachments(originalTags, "new words :wave:")
        assertEquals("new words :wave:\n![image](https://w.example/media/a.png)", kept.text)
        val template =
            buzzEditTemplate(
                channelId = gid,
                messageId = "a".repeat(64),
                message = kept.text,
                attachments = kept.tags,
                originalEmojis = listOf(EmojiUrlTag("wave", "https://e.example/w.png"), EmojiUrlTag("gone", "https://e.example/g.png")),
            )
        assertEquals("url https://w.example/media/a.png", template.all("imeta").single()[1])
        assertEquals(listOf("wave"), template.all("emoji").map { it[1] })
    }

    @Test
    fun droppingAttachmentsKeepsOnlyTheOnesTheTextStillLinks() {
        val second = IMetaTag("https://w.example/media/b.png", mapOf("m" to listOf("image/png")))
        val tags = arrayOf(image.toTagArray(), second.toTagArray())
        val dropped = carryBuzzAttachments(tags, "only https://w.example/media/b.png", drop = true)
        assertEquals("only ![image](https://w.example/media/b.png)", dropped.text)
        assertEquals(listOf(second.url), dropped.tags.map { it.url })
        assertTrue(carryBuzzAttachments(tags, "nothing", drop = true).tags.isEmpty())
    }

    @Test
    fun anEditCountsFromTheAuthorOrTheirOwnerAlone() =
        runTest {
            val original = message.sign(buzzMessageTemplate(gid, "first", createdAt = 1L))

            suspend fun edit(
                signer: NostrSignerInternal,
                text: String,
                at: Long,
            ): Event = signer.sign(at, StreamMessageEditEvent.KIND, buzzEditTemplate(gid, original.id, text).tags, text)
            val own = edit(message, "second", 2L)
            val owners = edit(owner, "third", 3L)
            val strangers = edit(NostrSignerInternal(KeyPair()), "never", 4L)
            val edits = listOf(own, owners, strangers)

            assertEquals("second", latestBuzzEdit(original, edits, null) { null }?.content)
            assertEquals("third", latestBuzzEdit(original, edits, null) { author -> owner.pubKey.takeIf { author == message.pubKey } }?.content)
            assertNull(latestBuzzEdit(original, listOf(strangers), null) { null })
        }
}
