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
package com.vitorpamplona.amethyst.cli.secrets

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Env
import com.vitorpamplona.amethyst.cli.RunOptions
import java.io.File
import java.io.IOException

/**
 * The password of a key that travels as an `ncryptsec` (NIP-49): from `--password`, `--password-file`,
 * `AMY_KEY_PASSWORD`, else a hidden prompt.
 *
 * It is never the passphrase amy encrypts its own key storage with ([PassphraseProvider]), and that one
 * never stands in for it: a key exported under a passphrase its owner did not choose is lost to them.
 */
class KeyPassword(
    typed: String?,
) {
    private val given: String? = typed ?: RunOptions.keyPasswordFile?.let(::readFile) ?: Env[Env.KEY_PASSWORD]

    /** The password for a key about to be encrypted, asked for twice when it is typed. */
    fun forNewKey(): String {
        given?.let { return it }
        val first = TerminalPrompt.secret("Password for the encrypted key: ") ?: throw BadArgs(MISSING)
        if (first.isEmpty()) throw BadArgs("the password is empty")
        if (TerminalPrompt.secret("Same password again: ") != first) throw BadArgs("the passwords do not match")
        return first
    }

    /**
     * What [open] makes of the right password, or null when it was wrong. Only a typed one is asked for
     * again, [ATTEMPTS] times in all.
     */
    fun <T : Any> unlock(open: (String) -> T?): T? {
        given?.let { return open(it) }
        repeat(ATTEMPTS) { attempt ->
            val typed = TerminalPrompt.secret(if (attempt == 0) "Password of the encrypted key: " else "Wrong password, try again: ") ?: throw BadArgs(MISSING)
            open(typed)?.let { return it }
        }
        return null
    }

    companion object {
        private const val ATTEMPTS = 3
        private const val MISSING = "this key needs its password: pass --password-file PATH, set AMY_KEY_PASSWORD, or run it at a terminal to type it (--password X also works, but shows in `ps`)"

        private fun readFile(path: String): String = readSecretFile(path, "--password-file")
    }
}

/** The one secret in the file at [path], without its line end. [option] names the file in errors: the path itself may be a secret typed in the wrong place. */
fun readSecretFile(
    path: String,
    option: String,
): String {
    val text =
        try {
            File(path).readText().trimEnd('\n', '\r')
        } catch (e: IOException) {
            throw BadArgs("can't read the $option (${e::class.simpleName})")
        }
    if (text.isBlank()) throw BadArgs("the $option is empty")
    return text
}
