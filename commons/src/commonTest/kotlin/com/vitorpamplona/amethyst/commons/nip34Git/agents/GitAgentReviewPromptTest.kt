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
package com.vitorpamplona.amethyst.commons.nip34Git.agents

import com.vitorpamplona.quartz.nip34Git.patch.UnifiedDiffParser
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitAgentReviewPromptTest {
    private val patch =
        UnifiedDiffParser.parse(
            """
            diff --git a/src/Main.kt b/src/Main.kt
            index 1111111..2222222 100644
            --- a/src/Main.kt
            +++ b/src/Main.kt
            @@ -1,3 +1,3 @@
             fun main() {
            -    println("hi")
            +    println("hello")
             }
            """.trimIndent() + "\n",
        )

    @Test
    fun numbersEachLineAsTheModelCitesIt() {
        val text = GitAgentReviewPrompt.numberedDiff(patch)
        assertTrue(text.contains("=== src/Main.kt"), text)
        assertTrue(text.contains("- 2 \u2502     println(\"hi\")"), text)
        assertTrue(text.contains("+ 2 \u2502     println(\"hello\")"), text)
        assertTrue(text.contains("  1 \u2502 fun main() {"), text)
    }

    @Test
    fun cutsAHugeFileAtTheLimitNotOnlyBetweenFiles() {
        val lines = (1..2_000).joinToString("\n") { "+line $it of a generated file" }
        val huge = UnifiedDiffParser.parse("diff --git a/gen.lock b/gen.lock\nnew file mode 100644\n--- /dev/null\n+++ b/gen.lock\n@@ -0,0 +1,2000 @@\n$lines\n")
        val text = GitAgentReviewPrompt.numberedDiff(huge, maxChars = 5_000)
        assertTrue(text.length < 6_000, "${text.length} characters")
        assertTrue(text.contains("The rest of the last file was left out"), text.takeLast(200))
        assertTrue(text.contains("line 1 of"), text.take(200))
    }

    @Test
    fun readsTheReviewOutOfProseAndFences() {
        val answer =
            """
            Here is my review:
            ```json
            {"verdict": "Changes Required", "summary": "Use the logger.", "comments": [
              {"path": "b/src/Main.kt", "line": 2, "body": "Log instead of printing."},
              {"path": "src/Main.kt", "line": "2", "end_line": 1, "removed": true, "body": "Why remove this?"},
              {"path": "src/Main.kt", "body": "no line"},
              {"path": "src/Other.kt", "line": 4, "body": "not in the diff"}
            ]}
            ```
            """.trimIndent()
        val parsed = assertNotNull(GitAgentReviewPrompt.parseAnswer(answer))
        assertEquals(GitReviewEvent.Verdict.CHANGES_REQUIRED, parsed.verdict)
        assertEquals("Use the logger.", parsed.summary)
        assertEquals(3, parsed.comments.size)
        assertEquals("src/Main.kt", parsed.comments[0].path)
        // An end before the start is the start; a quoted number still counts.
        assertEquals(2, parsed.comments[1].endLine)
        assertTrue(parsed.comments[1].removedSide)
        val kept = GitAgentReviewPrompt.onDiff(parsed.comments, patch)
        assertEquals(listOf("src/Main.kt", "src/Main.kt"), kept.map { it.path })
    }

    @Test
    fun takesVerdictsByCodeOrName() {
        assertEquals(GitReviewEvent.Verdict.ACK, GitAgentReviewPrompt.parseVerdict("ack"))
        assertEquals(GitReviewEvent.Verdict.CHANGES_REQUIRED, GitAgentReviewPrompt.parseVerdict("CHANGES_REQUIRED"))
        assertNull(GitAgentReviewPrompt.parseVerdict("lgtm"))
    }

    @Test
    fun refusesAnAnswerWithoutAnAgentVerdict() {
        assertNull(GitAgentReviewPrompt.parseAnswer("I could not review it."))
        assertNull(GitAgentReviewPrompt.parseAnswer("""{"verdict": "Concept ACK", "summary": "x"}"""))
        assertNull(GitAgentReviewPrompt.parseAnswer("{not json}"))
    }

    @Test
    fun aReviewOfAnotherCommitIsStale() {
        val review = GitAgentReview("id", "abc", "ACK", "ok", emptyList(), "Claude", null, 0)
        assertTrue(review.isStaleAt("def"))
        assertTrue(!review.isStaleAt("abc"))
        assertTrue(!review.isStaleAt(null))
    }
}
