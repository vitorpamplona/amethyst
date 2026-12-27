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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Stdin
import java.io.File
import java.io.IOException

/**
 * The text a verb takes: an argument, `--file PATH`, or stdin for a `-` in either place. An argument
 * and a file are taken exactly as they are; stdin loses one line break at its end, the one `echo` adds.
 *
 * Build it with the other arguments and read it after [Args.rejectUnknown], so that a mistyped flag
 * fails before anything waits for stdin. [orStdin] is for a text the verb can't work without: only
 * then is stdin read without being asked for. A verb whose text is optional uses [orNull], since an
 * agent or a `while read` loop may hold a pipe that is not meant for it.
 */
class TextArg private constructor(
    private val word: String?,
    private val path: String?,
    private val fileFlag: String,
    private val dashIsStdin: Boolean,
) {
    /** Whether the arguments name a text at all; reads nothing. */
    val given: Boolean get() = word != null || path != null

    /** The text, or null when none was given. */
    fun orNull(): String? =
        when {
            path == STDIN || (dashIsStdin && word == STDIN) -> piped()
            path != null -> readFile(path)
            else -> word
        }

    /** The text, from stdin when none was given; on a terminal it fails with what is [missing]. */
    fun orStdin(missing: String): String {
        orNull()?.let { return it }
        Stdin.requirePiped(missing)
        return piped()
    }

    private fun piped(): String = Stdin.readText().let { if (it.endsWith("\r\n")) it.dropLast(2) else it.removeSuffix("\n") }

    private fun readFile(path: String): String =
        try {
            File(path).readText()
        } catch (e: IOException) {
            throw BadArgs("cannot read --$fileFlag $path: ${e.message}")
        }

    companion object {
        private const val STDIN = "-"

        /** The text at positional [index], or in the file `--file` names. Both at once is `bad_args`. */
        fun at(
            args: Args,
            index: Int,
        ): TextArg = of(args.positionalOrNull(index), args.flag("file"), "file")

        /** [at], with every word from [index] on joined by spaces, for a text that ends the line and needs no quotes. */
        fun words(
            args: Args,
            index: Int,
        ): TextArg =
            of(
                args.positional
                    .drop(index)
                    .ifEmpty { null }
                    ?.joinToString(" "),
                args.flag("file"),
                "file",
            )

        /** A text whose argument was read already, as [word] and [path]; [fileFlag] is the flag [path] came from. */
        fun of(
            word: String?,
            path: String?,
            fileFlag: String,
            /** False where a `-` was always the text itself, as in `event --content -`. */
            dashIsStdin: Boolean = true,
        ): TextArg {
            if (word != null && path != null) throw BadArgs("give the text once: as an argument or with --$fileFlag")
            return TextArg(word, path, fileFlag, dashIsStdin)
        }
    }
}
