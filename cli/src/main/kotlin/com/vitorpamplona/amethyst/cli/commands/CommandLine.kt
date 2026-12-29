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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.BadArgs

/** Reading a command a person wrote as one string (`$EDITOR`, `--player`) without giving it to a shell. */
internal object CommandLine {
    /**
     * The program and its arguments: split at spaces, except inside quotes or after a backslash.
     * Nothing is expanded, so `$(…)`, `;` and `*` are ordinary characters.
     */
    fun split(
        command: String,
        source: String,
    ): List<String> {
        val words = mutableListOf<String>()
        var word: StringBuilder? = null
        var quote: Char? = null
        var index = 0
        while (index < command.length) {
            val c = command[index++]
            when {
                quote == null && c.isWhitespace() -> {
                    word?.let { words += it.toString() }
                    word = null
                }

                quote == null && (c == '"' || c == '\'') -> {
                    quote = c
                    word = word ?: StringBuilder()
                }

                c == quote -> {
                    quote = null
                }

                // As a shell: a backslash is itself in single quotes, and Windows paths go in them.
                c == '\\' && quote != '\'' && index < command.length -> {
                    word = (word ?: StringBuilder()).append(command[index++])
                }

                else -> {
                    word = (word ?: StringBuilder()).append(c)
                }
            }
        }
        if (quote != null) throw BadArgs("$source has an unclosed $quote")
        word?.let { words += it.toString() }
        if (words.firstOrNull().isNullOrEmpty()) throw BadArgs("$source names no program")
        return words
    }
}
