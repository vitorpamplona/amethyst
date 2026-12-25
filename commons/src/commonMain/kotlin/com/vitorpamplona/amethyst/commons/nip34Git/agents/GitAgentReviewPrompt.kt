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

import com.vitorpamplona.quartz.nip34Git.patch.GitDiffLineType
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * How agents review a pull request: what they are asked, the diff as they read it, and the
 * review they answer with. Shared by the desktop's coding agents (a tool call) and the review on
 * the user's AI key (a JSON answer), so both drafts read the same in the review dialog.
 */
object GitAgentReviewPrompt {
    /** The verdicts an agent may give: no concept verdicts, which are the maintainers' call. */
    val AGENT_VERDICTS = listOf(GitReviewEvent.Verdict.ACK, GitReviewEvent.Verdict.CHANGES_REQUIRED, GitReviewEvent.Verdict.NACK)

    /** What a review looks for, in either kind of agent. */
    const val GUIDANCE =
        "Review it as a careful maintainer would: correctness bugs first (wrong logic, missed cases, broken error " +
            "handling, races), then security, then whether it does what its description says, then tests. Skip style " +
            "nits a formatter would fix. Every inline comment points at lines the change added or removed, says what is " +
            "wrong and why, and when it can, what to do instead. Say in the summary what you checked and what you could not. " +
            "Use ACK when you found nothing that should block it, Changes Required when something must change first, and " +
            "NACK only when the approach itself is wrong."

    /** The JSON a model answers with, when it has no tool to call. */
    const val JSON_SHAPE =
        """Answer with one JSON object and nothing else: {"verdict": "ACK" | "Changes Required" | "NACK", "summary": "…", """ +
            """"comments": [{"path": "file/path", "line": 42, "end_line": 44, "removed": false, "body": "…"}]}. """ +
            """"line" and "end_line" are the numbers shown in the diff: the new file's for added lines, the old file's for removed ones (set "removed": true)."""

    /**
     * The diff with each line's number, as the model cites them: `+ 42 │` for an added line (its new
     * number), `- 17 │` for a removed one (its old number) and `  43 │` for context. Cut at [maxChars],
     * with a note saying what was left out.
     */
    fun numberedDiff(
        patch: ParsedPatch,
        maxChars: Int = 150_000,
    ): String {
        val out = StringBuilder()
        var skipped = 0
        var cut = false
        patch.files.forEach { file ->
            if (out.length > maxChars) {
                skipped++
                return@forEach
            }
            out.append("=== ").append(file.displayPath)
            if (file.oldPath != null && file.newPath != null && file.oldPath != file.newPath) out.append(" (renamed from ").append(file.oldPath).append(')')
            out.append(" [").append(file.change.name.lowercase()).append("]\n")
            if (file.isBinary) {
                out.append("(binary)\n")
                return@forEach
            }
            file.hunks.forEach { hunk ->
                // One huge file (a lockfile, a vendored library) stops at the limit too, not only between files.
                if (out.length > maxChars) {
                    cut = true
                    return@forEach
                }
                out.append(hunk.header).append('\n')
                hunk.lines.forEach { line ->
                    if (out.length > maxChars) {
                        cut = true
                        return@forEach
                    }
                    when (line.type) {
                        GitDiffLineType.ADD -> out.append("+ ").append(line.newNumber ?: "").append(" \u2502 ")
                        GitDiffLineType.DELETE -> out.append("- ").append(line.oldNumber ?: "").append(" \u2502 ")
                        GitDiffLineType.CONTEXT -> out.append("  ").append(line.newNumber ?: "").append(" \u2502 ")
                    }
                    out.append(line.content).append('\n')
                }
            }
        }
        if (cut) out.append("\n(The rest of the last file was left out: the diff is too long to read whole.)\n")
        if (skipped > 0) out.append("\n(").append(skipped).append(" more files were left out: the diff is too long to read whole.)\n")
        return out.toString()
    }

    /** The user message of a review on the AI key: the pull request, then its diff. */
    fun userMessage(
        title: String,
        description: String,
        repository: String,
        patch: ParsedPatch,
    ): String =
        buildString {
            append("Review this pull request to ").append(repository).append(".\n\n")
            append("Title: ").append(title).append("\n\n")
            if (description.isNotBlank()) append("Description:\n").append(description.trim()).append("\n\n")
            append("The diff, file by file, with line numbers:\n\n")
            append(numberedDiff(patch))
        }

    val SYSTEM_MESSAGE: String get() = "You review code changes proposed to a git repository. $GUIDANCE $JSON_SHAPE"

    /** A verdict as an agent may write it: the code ("Changes Required") or the name ("CHANGES_REQUIRED"), any case. */
    fun parseVerdict(text: String?): GitReviewEvent.Verdict? {
        val clean = text?.trim()?.replace('_', ' ')?.lowercase() ?: return null
        return GitReviewEvent.Verdict.entries.firstOrNull { it.code.lowercase() == clean || it.name.replace('_', ' ').lowercase() == clean }
    }

    /** The comments of a review's `comments` array: those with a path, a line and a body. */
    fun parseComments(array: JsonArray?): List<GitAgentReviewComment> =
        array.orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val path =
                obj
                    .string("path")
                    ?.trim()
                    ?.removePrefix("a/")
                    ?.removePrefix("b/")
                    ?.ifEmpty { null } ?: return@mapNotNull null
            val line = obj.int("line") ?: obj.int("start_line") ?: return@mapNotNull null
            val end = obj.int("end_line")?.takeIf { it >= line } ?: line
            val body = obj.string("body")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
            GitAgentReviewComment(path, line, end, (obj["removed"] as? JsonPrimitive)?.booleanOrNull == true, body)
        }

    /**
     * The review in a model's answer: the first JSON object in it (fences and prose around it are
     * fine). Null when there is none, or it has no verdict an agent may give.
     */
    fun parseAnswer(text: String): Parsed? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj =
            try {
                Json.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            } ?: return null
        val verdict = parseVerdict(obj.string("verdict"))?.takeIf { it in AGENT_VERDICTS } ?: return null
        return Parsed(verdict, obj.string("summary")?.trim().orEmpty(), parseComments(obj["comments"] as? JsonArray))
    }

    /** Keeps the comments on files the diff changes, so none lands on a file the item doesn't touch. */
    fun onDiff(
        comments: List<GitAgentReviewComment>,
        patch: ParsedPatch?,
    ): List<GitAgentReviewComment> {
        if (patch == null) return comments
        val paths = patch.files.flatMap { listOfNotNull(it.newPath, it.oldPath) }.toSet()
        return comments.filter { it.path in paths }
    }

    class Parsed(
        val verdict: GitReviewEvent.Verdict,
        val summary: String,
        val comments: List<GitAgentReviewComment>,
    )

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.trim()?.toIntOrNull() }
}
