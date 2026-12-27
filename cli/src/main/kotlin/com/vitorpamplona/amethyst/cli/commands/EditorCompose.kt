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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.quartz.utils.Log
import java.io.File
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * `--edit`: writes a text in the user's own editor, `$VISUAL` or else `$EDITOR`. What the file says
 * and how it is read back is commons' `EditorTemplate`. Never started unasked, for an agent or a
 * script would wait on it forever.
 */
internal object EditorCompose {
    private const val TAG = "EditorCompose"

    /** Checks, before anything else happens, that `--edit` can work here; [text] is what the verb was given besides. */
    fun check(text: TextArg) {
        if (text.given) throw BadArgs("give the text or --edit, not both")
        if (Output.mode != Output.Mode.TEXT) throw BadArgs("--edit is for a person at a terminal: drop --json")
        if (!Stdin.isTerminal()) throw BadArgs("--edit needs a terminal; pipe the text in, or use --file")
        val _ = editor()
    }

    private fun editor(env: (String) -> String? = System::getenv): List<String> {
        val variable = listOf("VISUAL", "EDITOR").firstOrNull { !env(it).isNullOrBlank() } ?: throw BadArgs("--edit needs an editor: set \$VISUAL or \$EDITOR")
        return CommandLine.split(env(variable).orEmpty(), "\$$variable")
    }

    /**
     * Opens [content] in the editor and hands what was written to [work], which posts it. Call it when
     * nothing else is left to go wrong, for a text can take an hour to write.
     *
     * [read] finds the text in the saved file; null is nothing, and ends in `aborted`. The file is
     * readable by its owner only and is deleted when [work] returns 0. After anything else (an error,
     * an exception, Ctrl-C, an editor that failed) or with [keep], it stays and its path is printed.
     * [draftOf] is the text alone, for a kept file that `--file` can post as it is.
     */
    suspend fun <T : Any> compose(
        content: String,
        read: (String) -> T?,
        keep: Boolean = false,
        draftOf: (T) -> String? = { it as? String },
        command: List<String> = editor(),
        work: suspend (T) -> Int,
    ): Int {
        val draft = Draft(privateFile(), content)
        Runtime.getRuntime().addShutdownHook(draft.onExit)
        var done = false
        try {
            draft.file.writeText(content)
            // An argument list, never a shell: the file's name and the variable stay data.
            val exit =
                try {
                    ProcessBuilder(command + draft.file.path).inheritIO().start().waitFor()
                } catch (e: IOException) {
                    throw BadArgs("could not start ${command.first()}: ${e.message}")
                }
            if (exit != 0) {
                Output.warn("${command.first()} ended with code $exit")
                return aborted()
            }
            val written =
                draft.file
                    .readText()
                    .takeIf { it != content }
                    ?.let(read)
            if (written == null) {
                done = true
                return aborted()
            }
            draftOf(written)?.let { draft.file.writeText(it.trimEnd() + "\n") }
            val code = work(written)
            done = code == 0 && !keep
            return code
        } finally {
            val _ = runCatching { Runtime.getRuntime().removeShutdownHook(draft.onExit) }
            if (done) delete(draft.file) else draft.keepIfWritten()
        }
    }

    private class Draft(
        val file: File,
        private val template: String,
    ) {
        val onExit = Thread { keepIfWritten() }

        /** Leaves the file and says where it is, unless there is nothing of the user's in it. */
        fun keepIfWritten() {
            val text = runCatching { file.readText() }.getOrNull()
            if (text.isNullOrBlank() || text == template) delete(file) else System.err.println("your text is kept in ${file.path}")
        }
    }

    /** What a verb reports when [compose] got nothing. */
    private fun aborted(): Int = Output.error("aborted", "nothing was written, so nothing was posted")

    private fun privateFile(): File {
        val path =
            if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) {
                Files.createTempFile("amy-", ".md", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            } else {
                // Windows: the user's own temp folder.
                Files.createTempFile("amy-", ".md")
            }
        return path.toFile()
    }

    private fun delete(file: File) {
        if (!file.delete() && file.exists()) Log.w(TAG) { "could not delete the draft $file" }
    }
}
