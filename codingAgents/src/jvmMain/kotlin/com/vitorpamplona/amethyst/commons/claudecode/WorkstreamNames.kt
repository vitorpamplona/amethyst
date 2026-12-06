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

import com.vitorpamplona.agents.ImageInput
import java.io.File

/** What a new chat says first, typed before it existed: the text, and images read for sending with the files they came from. */
class FirstMessage(
    val text: String,
    val images: List<ImageInput> = emptyList(),
    val imageFiles: List<File?> = emptyList(),
)

/**
 * A workstream's name from the first message the user sends it: what names its folder and
 * branch (`agent/<name>`) when the user doesn't pick one. The agent is asked for it
 * ([namingPrompt], read back with [fromReply]); [fromPrompt] is the name without asking.
 */
object WorkstreamNames {
    /** Most words a name keeps: enough to say what it is for, short enough to read in a branch list. */
    private const val MAX_WORDS = 5

    /** Words that say nothing about the work: how people open a request, not what it is. */
    private val FILLER =
        setOf(
            "a",
            "an",
            "the",
            "and",
            "or",
            "of",
            "to",
            "in",
            "on",
            "for",
            "with",
            "from",
            "at",
            "by",
            "as",
            "into",
            "is",
            "are",
            "be",
            "it",
            "its",
            "this",
            "that",
            "these",
            "those",
            "there",
            "so",
            "i",
            "we",
            "you",
            "me",
            "us",
            "my",
            "our",
            "your",
            "can",
            "could",
            "would",
            "should",
            "will",
            "please",
            "pls",
            "let",
            "lets",
            "let's",
            "hey",
            "hi",
            "hello",
            "want",
            "need",
            "like",
            "try",
            "help",
            "make",
            "sure",
            "just",
            "also",
            "some",
            "any",
            "what",
            "if",
            "how",
            "why",
            "when",
            "where",
            "which",
            "do",
            "does",
            "did",
        )

    /** What the agent is asked; its reply goes through [fromReply]. */
    fun namingPrompt(prompt: String): String =
        "Name a git branch for the task below. Reply with only the name: 2 to 5 lowercase English words " +
            "joined by hyphens, saying what the work is (like fix-login-crash or relay-list-settings). " +
            "No prefix, no quotes, no other text. Don't do the task.\n\n" +
            "Task:\n" + prompt.trim().take(4_000)

    /**
     * The name in the agent's [reply], or null when it said something else: a sentence, or nothing
     * that makes a name. Quotes, backticks and a `branch:`-like prefix it added anyway are dropped.
     */
    fun fromReply(reply: String?): String? {
        val line =
            reply
                ?.lineSequence()
                ?.map { it.trim().trim('`', '"', '\'', '*', '.', ' ') }
                ?.firstOrNull { it.isNotEmpty() }
                ?: return null
        val bare = line.substringAfterLast('/').substringAfterLast(": ")
        // A sentence is not a name, even slugged.
        if (bare.split(Regex("\\s+")).size > MAX_WORDS) return null
        val slug = AgentWorkspaces.slug(bare)
        return slug.takeIf { it != "workstream" && it.any(Char::isLetter) }
    }

    /**
     * A name from [prompt] alone: the first words of its first line that say something, slugged.
     * Null when it has none (only a slash command, punctuation or filler).
     */
    fun fromPrompt(prompt: String): String? {
        val line = prompt.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("/") } ?: return null
        val words =
            line
                .lowercase()
                .split(Regex("[^a-z0-9']+"))
                .map { it.trim('\'') }
                .filter { it.isNotEmpty() && it !in FILLER }
                .take(MAX_WORDS)
        if (words.isEmpty()) return null
        val slug = AgentWorkspaces.slug(words.joinToString("-"))
        return slug.takeIf { it != "workstream" }
    }
}
