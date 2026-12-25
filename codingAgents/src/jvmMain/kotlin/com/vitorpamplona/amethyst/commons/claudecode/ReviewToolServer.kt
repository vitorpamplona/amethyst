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
 * How a review or triage session hands its work back. [SUBMIT] keeps a review as a draft on the
 * pull request ([onReview]), which its screen offers the user to take as their own review;
 * [SUBMIT_TRIAGE] keeps a triage's findings on the issue, which its screen offers to post as the
 * user's comment. Either can list the small fixes the session committed, which the user sends from
 * the session. It publishes nothing, so it asks nothing: the user reads, edits and signs it there.
 */
class ReviewToolServer(
    /** The item the session is for: its workstream's. Null when the session has none. */
    private val item: () -> GitWorkItem?,
    /** The pull request's tip the clone is on now, when it can tell. */
    private val commit: () -> String?,
    private val agentName: String,
    private val sessionKey: () -> String,
    private val onReview: (GitAgentReview) -> Unit,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
) : HostToolServer {
    override val name = NAME

    private val fixesSchema =
        """"fixes":{"type":"array","items":{"type":"string"},"description":"The small fixes you committed on this branch, one line each. Leave it out when you committed none"}"""

    override val tools =
        listOf(
            HostTool(
                SUBMIT,
                "Hands your review of this workstream's pull request to the user: a verdict, a summary, inline comments and the " +
                    "small fixes you committed. It publishes nothing; the app shows it on the pull request as a draft the user can " +
                    "take as their own review, edit or discard, and offers to send your fixes. Call it once you finished reviewing; " +
                    "call it again to replace the draft.",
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
                            """"body":{"type":"string"}},"required":["path","line","body"]}},""" +
                            fixesSchema + "}," +
                            """"required":["verdict","summary"]}""",
                    ).jsonObject,
            ),
            HostTool(
                SUBMIT_TRIAGE,
                "Hands your triage of this workstream's issue to the user: your findings, and the fixes you committed when the fix " +
                    "was small. It publishes nothing; the app shows the findings on the issue for the user to post as their comment, " +
                    "and offers to send your fixes as a pull request. Call it once you finished; call it again to replace it.",
                Json
                    .parseToJsonElement(
                        """{"type":"object","properties":{""" +
                            """"findings":{"type":"string","description":"Written for the issue's readers, in Markdown: what is wrong and where; if you fixed it, what you changed; if not, how big a fix it is and a plan"},""" +
                            fixesSchema + "}," +
                            """"required":["findings"]}""",
                    ).jsonObject,
            ),
        )

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult =
        when (tool) {
            SUBMIT -> review(arguments)
            SUBMIT_TRIAGE -> triage(arguments)
            else -> HostToolResult("No tool named $tool", isError = true)
        }

    private fun review(arguments: JsonObject): HostToolResult {
        val reviewed = item()?.takeIf { it.role == GitAgentRole.REVIEW } ?: return HostToolResult("This session reviews no pull request.", isError = true)
        val verdict =
            GitAgentReviewPrompt.parseVerdict((arguments["verdict"] as? JsonPrimitive)?.contentOrNull)?.takeIf { it in GitAgentReviewPrompt.AGENT_VERDICTS }
                ?: return HostToolResult("The verdict is one of ACK, Changes Required or NACK.", isError = true)
        val summary = (arguments["summary"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (summary.isEmpty()) return HostToolResult("Give a summary: what you found and what you checked.", isError = true)
        val comments = GitAgentReviewPrompt.parseComments(arguments["comments"] as? JsonArray)
        val fixes = fixesOf(arguments)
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
                fixes = fixes,
                fixesUpdateItem = reviewed.canUpdate,
            ),
        )
        return HostToolResult(
            "Saved as a draft review (${verdict.code}, ${comments.size} inline comments, ${fixes.size} fixes). The user takes it from the " +
                "pull request's screen; nothing is published until they do." + sendingFixes(fixes, reviewed) +
                " Tell them in a sentence what you found.",
        )
    }

    private fun triage(arguments: JsonObject): HostToolResult {
        val issue = item()?.takeIf { it.role == GitAgentRole.TRIAGE } ?: return HostToolResult("This session triages no issue.", isError = true)
        val findings = (arguments["findings"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (findings.isEmpty()) return HostToolResult("Give your findings: what is wrong, and what you fixed or how big a fix it is.", isError = true)
        val fixes = fixesOf(arguments)
        onReview(
            GitAgentReview(
                itemId = issue.id,
                commit = null,
                verdict = GitAgentReview.FINDINGS,
                summary = findings,
                by = agentName,
                sessionKey = sessionKey(),
                createdAt = now(),
                fixes = fixes,
            ),
        )
        return HostToolResult(
            "Saved your findings (${fixes.size} fixes) on the issue for the user to post as their comment; nothing is published " +
                "until they do." + sendingFixes(fixes, issue) + " Tell them in a sentence what you found.",
        )
    }

    private fun fixesOf(arguments: JsonObject): List<String> =
        (arguments["fixes"] as? JsonArray)
            .orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null } }

    private fun sendingFixes(
        fixes: List<String>,
        item: GitWorkItem,
    ): String =
        when {
            fixes.isEmpty() -> ""
            item.canUpdate -> " They send your fixes as a new version of the pull request, from this session."
            item.isIssue -> " They send your fixes as a pull request, from this session."
            else -> " They send your fixes as a follow-up pull request, from this session."
        }

    companion object {
        const val NAME = "amethyst-review"
        const val SUBMIT = "submit_review"
        const val SUBMIT_TRIAGE = "submit_triage"

        /** How small a fix the session makes itself; anything bigger is a comment or a plan. */
        const val SMALL_FIXES =
            "A problem is yours to fix only when the fix is small and plainly right: a typo, a missed check, a wrong condition, " +
                "a test broken for an obvious reason. Commit each fix on this branch with a clear message. Anything bigger, or " +
                "any fix that changes what the author meant, stays a comment."

        const val BRIEF =
            "When you finish reviewing, hand the review to the user with the amethyst-review server's $SUBMIT tool, listing any " +
                "fixes you committed: the app shows it on the pull request as a draft for them to sign as theirs, and offers to " +
                "send the fixes. Never push, and never publish a review, comment, status or pull request yourself."

        const val TRIAGE_BRIEF =
            "When you finish, hand your findings to the user with the amethyst-review server's $SUBMIT_TRIAGE tool, listing any " +
                "fixes you committed: the app shows them on the issue for the user to post as their comment, and offers to send " +
                "the fixes as a pull request. Never push, and never publish a comment, status or pull request yourself."
    }
}
