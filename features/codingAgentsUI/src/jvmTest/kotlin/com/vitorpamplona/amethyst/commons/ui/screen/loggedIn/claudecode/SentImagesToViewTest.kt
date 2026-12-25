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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import com.vitorpamplona.amethyst.commons.claudecode.ChatItem
import com.vitorpamplona.amethyst.commons.claudecode.SentImage
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlImage
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a click on a sent image opens: the message's images still on disk, the clicked one first shown. */
class SentImagesToViewTest {
    private val dir = Files.createTempDirectory("sent-images").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun image(name: String): SentImage = SentImage(name, File(dir, name).also { it.writeBytes(byteArrayOf(1)) }.absolutePath)

    @Test
    fun theClickedImageIsShownAmongTheMessagesImages() {
        val images = listOf(image("a.png"), image("b.png"), image("c.png"))
        val (all, shown) = sentImagesToView(images, 1)!!
        assertEquals(3, all.size)
        assertEquals(File(dir, "b.png").toURI().toString(), (shown as MediaUrlImage).url)
        assertEquals("b.png", shown.description)
    }

    @Test
    fun imagesWhoseFileIsGoneAreLeftOut() {
        val gone = SentImage("gone.png", File(dir, "gone.png").absolutePath)
        val images = listOf(image("a.png"), gone, SentImage(null, null), image("c.png"))
        val (all, shown) = sentImagesToView(images, 3)!!
        assertEquals(listOf("a.png", "c.png"), all.map { it.description })
        assertEquals("c.png", shown.description)
        assertNull(sentImagesToView(images, 1))
        assertNull(sentImagesToView(images, 2))
    }

    private fun call(
        id: Long,
        images: List<SentImage> = emptyList(),
        subagent: List<ChatItem> = emptyList(),
    ) = ChatItem.ToolCall(id, "t$id", "Read", null, "{}", "ok", false, subagent = subagent, images = images)

    @Test
    fun aClickOpensEveryImageInTheChatInOrder() {
        val a = image("a.png")
        val b = image("b.png")
        val c = image("c.png")
        val d = image("d.png")
        val items =
            listOf(
                ChatItem.UserText(1, "look", listOf(a)),
                ChatItem.AssistantText(2, "ok"),
                call(3, listOf(b)),
                call(4, subagent = listOf(call(5, listOf(c)))),
                ChatItem.UserText(6, "and", listOf(d)),
            )
        val (all, shown) = chatImagesToView(items, listOf(b), 0)!!
        assertEquals(listOf("a.png", "b.png", "c.png", "d.png"), all.map { it.description })
        assertEquals("b.png", shown.description)
    }

    @Test
    fun aScreenshotReadTwiceIsListedOnce() {
        val a = image("a.png")
        val items = listOf(call(1, listOf(a)), call(2, listOf(image("b.png"))), call(3, listOf(a.copy())))
        val (all, shown) = chatImagesToView(items, listOf(a.copy()), 0)!!
        assertEquals(listOf("a.png", "b.png"), all.map { it.description })
        assertEquals("a.png", shown.description)
    }

    @Test
    fun anImageTheChatDoesNotListOpensItsOwnRow() {
        val own = listOf(image("x.png"), image("y.png"))
        val (all, shown) = chatImagesToView(listOf(ChatItem.UserText(1, "hi", listOf(image("a.png")))), own, 1)!!
        assertEquals(listOf("x.png", "y.png"), all.map { it.description })
        assertEquals("y.png", shown.description)
    }
}
