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
package com.vitorpamplona.amethyst.commons.nip34Git.state

import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class GitRepositoryRefsTest {
    private val a = "a".repeat(40)
    private val b = "b".repeat(40)

    private fun lines(tags: Array<Array<String>>) = tags.map { it.joinToString(" ") }.filter { !it.startsWith("alt ") }.toSet()

    @Test
    fun anEditKeepsWhatItDoesNotChangeAndReplacesTheStateItWasMadeOn() {
        val previous =
            GitRepositoryStateEvent(
                id = "",
                pubKey = "",
                createdAt = 2_000,
                tags = arrayOf(arrayOf("d", "app"), arrayOf("refs/heads/main", a), arrayOf("refs/heads/old", a), arrayOf("refs/tags/v1", a), arrayOf("HEAD", "ref: refs/heads/main"), arrayOf("x", "y")),
                content = "",
                sig = "",
            )
        // The clock is behind the newest state: one dated before it would replace nothing.
        val edited = GitRepositoryRefs.edit(previous, "app", mapOf("refs/heads/old" to null, "refs/tags/v2" to b), now = 1_000)
        assertEquals(setOf("d app", "refs/heads/main $a", "refs/tags/v1 $a", "refs/tags/v2 $b", "HEAD ref: refs/heads/main", "x y"), lines(edited.tags))
        assertEquals(2_001, edited.createdAt)
    }

    @Test
    fun theFirstStateNeedsNoPreviousOne() {
        val first = GitRepositoryRefs.edit(null, "app", mapOf("refs/heads/main" to a), head = "main", now = 5)
        assertEquals(setOf("d app", "refs/heads/main $a", "HEAD ref: refs/heads/main"), lines(first.tags))
    }

    @Test
    fun aTagThatMovesOrGoesTakesItsPeeledEntryAlong() {
        val previous =
            GitRepositoryStateEvent(
                id = "",
                pubKey = "",
                createdAt = 5,
                tags = arrayOf("v1", "v2", "v3").flatMap { listOf(arrayOf("refs/tags/$it", a), arrayOf("refs/tags/$it^{}", b)) }.toTypedArray(),
                content = "",
                sig = "",
            )
        val edited = GitRepositoryRefs.edit(previous, "app", mapOf("refs/tags/v1" to b, "refs/tags/v2" to null), now = 6)
        assertEquals(setOf("d app", "refs/tags/v1 $b", "refs/tags/v3 $a", "refs/tags/v3^{} $b"), lines(edited.tags))
    }

    /** A discontinued state (no refs) is no base to build on, but a relay would keep it over an older event. */
    @Test
    fun anEditIsDatedAfterEveryStateKnown() {
        assertEquals(901, GitRepositoryRefs.edit(null, "app", mapOf("refs/heads/main" to a), now = 5, notBefore = 900).createdAt)
    }
}
