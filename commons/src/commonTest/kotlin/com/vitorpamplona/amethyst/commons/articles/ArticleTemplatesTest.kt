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
package com.vitorpamplona.amethyst.commons.articles

import com.vitorpamplona.amethyst.commons.articles.actions.ArticleTemplates
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The articles and drafts the app's article composer and `amy article` both build. */
class ArticleTemplatesTest {
    private val me = "1".repeat(64)

    @Test
    fun anArticleTagsItsBodyAndTrimsItsFields() {
        val template =
            ArticleTemplates.article(
                ArticleTemplates.Draft(
                    title = " Hello ",
                    body = "about #nostr see https://example.com",
                    summary = " ",
                    publishedAt = 42,
                    slug = "hello",
                    topics = listOf("kotlin"),
                ),
            )!!
        assertEquals(LongFormContentEvent.KIND, template.kind)
        assertEquals("hello", template.tags.first { it[0] == "d" }[1])
        assertEquals("Hello", template.tags.first { it[0] == "title" }[1])
        assertEquals("42", template.tags.first { it[0] == "published_at" }[1])
        assertTrue(template.tags.none { it[0] == "summary" })
        assertEquals(
            setOf("nostr", "kotlin"),
            template.tags
                .filter { it[0] == "t" }
                .map { it[1] }
                .toSet(),
        )
        assertTrue(template.tags.any { it[0] == "r" && it[1].startsWith("https://example.com") })
        assertNull(ArticleTemplates.article(ArticleTemplates.Draft(title = " ", body = "x")), "no title, no article")
    }

    @Test
    fun anEditKeepsTheDAndPublishedAt() {
        val original =
            LongFormContentEvent(
                "a".repeat(64),
                me,
                100,
                arrayOf(arrayOf("d", "old-slug"), arrayOf("title", "Old"), arrayOf("published_at", "50"), arrayOf("t", "kotlin")),
                "old body",
                "0".repeat(128),
            )
        val draft = ArticleTemplates.draftOf(original).copy(body = "new body", slug = "ignored")
        val template = ArticleTemplates.article(draft)!!
        assertEquals("old-slug", template.tags.first { it[0] == "d" }[1])
        assertEquals("50", template.tags.first { it[0] == "published_at" }[1])
        assertEquals("Old", template.tags.first { it[0] == "title" }[1])
        assertEquals(listOf("kotlin"), template.tags.filter { it[0] == "t" }.map { it[1] })
        assertEquals("new body", template.content)
    }

    @Test
    fun anEditKeepsZapsLocationWarningExpirationAndMedia() {
        val splitTo = "3".repeat(64)
        val original =
            LongFormContentEvent(
                "a".repeat(64),
                me,
                100,
                arrayOf(
                    arrayOf("d", "post"),
                    arrayOf("title", "Old"),
                    arrayOf("g", "u4pruyd"),
                    arrayOf("zapraiser", "21000"),
                    arrayOf("zap", splitTo, "", "1"),
                    arrayOf("content-warning", "spoilers"),
                    arrayOf("expiration", "1900000000"),
                    arrayOf("emoji", "wave", "https://e.example/wave.png"),
                    arrayOf("emoji", "gone", "https://e.example/gone.png"),
                    arrayOf("imeta", "url https://f.example/a.png", "m image/png"),
                    arrayOf("imeta", "url https://f.example/old.png", "m image/png"),
                ),
                "body :wave: https://f.example/a.png https://f.example/old.png",
                "0".repeat(128),
            )
        val edited = ArticleTemplates.withBody(ArticleTemplates.draftOf(original), "new :wave: https://f.example/a.png")
        val tags = ArticleTemplates.article(edited)!!.tags
        assertTrue(tags.any { it[0] == "g" && it[1] == "u4pruyd" })
        assertEquals("21000", tags.first { it[0] == "zapraiser" }[1])
        assertEquals(splitTo, tags.first { it[0] == "zap" }[1])
        assertEquals("spoilers", tags.first { it[0] == "content-warning" }[1])
        assertEquals("1900000000", tags.first { it[0] == "expiration" }[1])
        assertEquals(listOf("wave"), tags.filter { it[0] == "emoji" }.map { it[1] }, "an emoji the new body drops goes too")
        assertEquals(listOf("url https://f.example/a.png"), tags.filter { it[0] == "imeta" }.map { it[1] }, "so does a file it no longer shows")
    }

    @Test
    fun aDraftIsTheArticleEncryptedToItsAuthorOnPrivateRelays() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val template = ArticleTemplates.article(ArticleTemplates.Draft(title = "T", body = "secret", slug = "s"))!!
            val wrapped = DraftTemplates.wrap("tag1", template, signer)
            assertEquals("tag1", wrapped.wrap.dTag())
            assertTrue("secret" !in wrapped.wrap.content)
            val inner = wrapped.wrap.decryptInnerEvent(signer)
            assertEquals(LongFormContentEvent.KIND, inner.kind)
            assertEquals("secret", inner.content)

            val a = RelayUrlNormalizer.normalizeOrNull("wss://private.example")!!
            val b = RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.1:7777")!!
            assertEquals(setOf(a, b), DraftTemplates.relays(listOf(a), listOf(b), listOf(a)))
        }
}
