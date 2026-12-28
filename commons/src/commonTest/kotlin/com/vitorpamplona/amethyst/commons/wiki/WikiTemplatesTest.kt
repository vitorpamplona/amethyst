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
package com.vitorpamplona.amethyst.commons.wiki

import com.vitorpamplona.amethyst.commons.wiki.actions.WikiTemplates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WikiTemplatesTest {
    private val author = "1".repeat(64)

    @Test
    fun aRedirectLeadsItsNormalizedSlugToTheArticle() {
        val template = WikiTemplates.redirect("Banking Free", Address(30818, author, "free-banking"))!!
        assertEquals(30819, template.kind)
        assertTrue(template.tags.any { it[0] == "d" && it[1] == "banking-free" })
        assertTrue(template.tags.any { it[0] == "a" && it[1] == "30818:$author:free-banking" })
        assertNull(WikiTemplates.redirect("  ", Address(30818, author, "x")))
    }

    @Test
    fun aMergeRequestNamesBothVersionsAndTheAuthorAsked() =
        runTest {
            val alice = NostrSignerInternal(KeyPair())
            val bob = NostrSignerInternal(KeyPair())
            val target = alice.sign(WikiTemplates.article("T", "t", "hers")!!)
            val source = bob.sign(WikiTemplates.article("T", "t", "his", forkOf = target)!!)
            val template = WikiTemplates.mergeRequest(source, target, "please")
            assertEquals(818, template.kind)
            assertEquals("please", template.content)
            assertTrue(template.tags.any { it[0] == "p" && it[1] == alice.pubKey })
            assertEquals(
                setOf(source.id, target.id),
                template.tags
                    .filter { it[0] == "e" }
                    .map { it[1] }
                    .toSet(),
            )
        }

    @Test
    fun anEditKeepsTheForkTheFirstDateAndWhatAnotherClientWrote() =
        runTest {
            val alice = NostrSignerInternal(KeyPair())
            val bob = NostrSignerInternal(KeyPair())
            val source = alice.sign(WikiTemplates.article("T", "t", "hers")!!)
            val built = WikiTemplates.article("T", "t", "his #old", summary = "s", forkOf = source)!!
            val first: WikiArticleEvent =
                bob.sign(EventTemplate(built.createdAt, built.kind, built.tags + arrayOf(arrayOf("published_at", "5"), arrayOf("x-other", "1")), built.content))
            val edit = WikiTemplates.article("T2", "t", "his #new", previous = first)!!

            val names = edit.tags.map { it.toList() }
            first.tags.filter { it[0] in setOf("a", "e", "published_at", "x-other") }.forEach { assertTrue(it.toList() in names, it.joinToString()) }
            assertEquals(source.id, bob.sign(edit).forkFromVersion())
            assertEquals(listOf("T2"), names.filter { it[0] == "title" }.map { it[1] })
            assertEquals(listOf("new"), names.filter { it[0] == "t" }.map { it[1] })
            assertTrue(names.none { it[0] == "summary" })
        }
}
