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

/**
 * A session's title from the first message the user sends it, the way the CLI's own interactive
 * sessions get one ("Release changelog preparation"). The CLI writes that `ai-title` only when it
 * runs in a terminal, never for the stream-json sessions the app starts, so the app asks the
 * agent itself ([namingPrompt], read back with [fromReply]) and names the session with it.
 */
object SessionTitles {
    /** Most words a title keeps: a phrase, not the message again. */
    private const val MAX_WORDS = 8

    /** Longest title kept, so it fits a row of the session list. */
    private const val MAX_CHARS = 60

    /** What the agent is asked; its reply goes through [fromReply]. */
    fun namingPrompt(prompt: String): String =
        "Write a title for the conversation that starts with the message below. Reply with only the title: " +
            "2 to 6 words in sentence case, in the language of the message, saying what the work is " +
            "(like Release changelog preparation or Fix login crash on Android). " +
            "No quotes, no ending period, no other text. Don't answer the message.\n\n" +
            "Message:\n" + prompt.trim().take(4_000)

    /**
     * The title in the agent's [reply], or null when it said something else: a sentence too long
     * for a title, or nothing. Quotes, markdown and a `Title:` prefix it added anyway are dropped.
     */
    fun fromReply(reply: String?): String? {
        val line =
            reply
                ?.lineSequence()
                ?.map { it.trim().trim('`', '"', '\'', '*', '#', ' ') }
                ?.firstOrNull { it.isNotEmpty() }
                ?: return null
        val bare =
            line
                .replace(Regex("^(session |conversation |chat )?title\\s*:\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
                .trim('`', '"', '\'', '*', ' ')
                .trimEnd('.')
                .replace(Regex("\\s+"), " ")
        if (bare.isEmpty() || bare.length > MAX_CHARS || !bare.any(Char::isLetter)) return null
        if (bare.split(' ').size > MAX_WORDS) return null
        return bare.replaceFirstChar { it.uppercaseChar() }
    }
}
