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
     * Opens [content] in the editor and returns what was saved; null when it was left as it was or
     * the editor failed. The file is readable by its owner only, and gone afterwards.
     */
    fun edit(
        content: String,
        command: List<String> = editor(),
    ): String? {
        val file = privateFile()
        val remove = Thread { delete(file) }
        Runtime.getRuntime().addShutdownHook(remove)
        try {
            file.writeText(content)
            // An argument list, never a shell: the file's name and the variable stay data.
            val exit =
                try {
                    ProcessBuilder(command + file.path).inheritIO().start().waitFor()
                } catch (e: IOException) {
                    throw BadArgs("could not start ${command.first()}: ${e.message}")
                }
            if (exit != 0) {
                System.err.println("[cli] ${command.first()} ended with code $exit")
                return null
            }
            return file.readText().takeIf { it != content }
        } finally {
            delete(file)
            val _ = runCatching { Runtime.getRuntime().removeShutdownHook(remove) }
        }
    }

    /** What a verb reports when [edit] gave it nothing. */
    fun aborted(): Int = Output.error("aborted", "nothing was written, so nothing was posted")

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
