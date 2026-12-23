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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReview
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviewPrompt
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * How a review session hands its review back: [SUBMIT] keeps it as a draft on the item
 * ([onReview]), which the pull request's screen offers the user to take as their own review. It
 * publishes nothing, so it asks nothing: the user reads, edits and signs it there.
 */
class ReviewToolServer(
    /** The item the session reviews: its workstream's. Null when the session has none. */
    private val item: () -> GitWorkItem?,
    /** The pull request's tip the clone is on now, when it can tell. */
    private val commit: () -> String?,
    private val agentName: String,
    private val sessionKey: () -> String,
    private val onReview: (GitAgentReview) -> Unit,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
) : HostToolServer {
    override val name = NAME

    override val tools =
        listOf(
            HostTool(
                SUBMIT,
                "Hands your review of this workstream's pull request to the user: a verdict, a summary and inline comments. " +
                    "It publishes nothing; the app shows it on the pull request as a draft the user can take as their own review, " +
                    "edit or discard. Call it once you finished reviewing; call it again to replace the draft.",
                Json
                    .parseToJsonElement(
                        """{"type":"object","properties":{""" +
                            """"verdict":{"type":"string","enum":["ACK","Changes Required","NACK"]},""" +
                            """"summary":{"type":"string","description":"What you found, what you checked and what you could not, in a few short paragraphs"},""" +
                            """"comments":{"type":"array","items":{"type":"object","properties":{""" +
                            """"path":{"type":"string","description":"The file, relative to the repository's root"},""" +
                            """"line":{"type":"integer","description":"The first line: the new file's number, or the old file's for removed lines"},""" +
                            """"end_line":{"type":"integer"},""" +
                            """"removed":{"type":"boolean","description":"The lines are ones the change removed"},""" +
                            """"body":{"type":"string"}},"required":["path","line","body"]}}},""" +
                            """"required":["verdict","summary"]}""",
                    ).jsonObject,
            ),
        )

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool != SUBMIT) return HostToolResult("No tool named $tool", isError = true)
        val reviewed = item()?.takeIf { it.role == GitAgentRole.REVIEW } ?: return HostToolResult("This session reviews no pull request.", isError = true)
        val verdict =
            GitAgentReviewPrompt.parseVerdict((arguments["verdict"] as? JsonPrimitive)?.contentOrNull)?.takeIf { it in GitAgentReviewPrompt.AGENT_VERDICTS }
                ?: return HostToolResult("The verdict is one of ACK, Changes Required or NACK.", isError = true)
        val summary = (arguments["summary"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (summary.isEmpty()) return HostToolResult("Give a summary: what you found and what you checked.", isError = true)
        val comments = GitAgentReviewPrompt.parseComments(arguments["comments"] as? JsonArray)
        onReview(
            GitAgentReview(
                itemId = reviewed.id,
                commit = commit() ?: reviewed.commit,
                verdict = verdict.code,
                summary = summary,
                comments = comments,
                by = agentName,
                sessionKey = sessionKey(),
                createdAt = now(),
            ),
        )
        return HostToolResult(
            "Saved as a draft review (${verdict.code}, ${comments.size} inline comments). The user takes it from the pull request's screen; " +
                "nothing is published until they do. Tell them in a sentence what you found.",
        )
    }

    companion object {
        const val NAME = "amethyst-review"
        const val SUBMIT = "submit_review"

        const val BRIEF =
            "When you finish reviewing, hand the review to the user with the amethyst-review server's $SUBMIT tool: the app shows " +
                "it on the pull request as a draft for them to sign as theirs. Never publish a review, comment or status yourself."
    }
}
