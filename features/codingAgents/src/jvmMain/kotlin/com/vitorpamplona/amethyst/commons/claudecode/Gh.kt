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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File

/** The user's own `gh`, signed in as them, for what the app does on GitHub once they approved it. */
internal object Gh {
    private const val TIMEOUT_SECONDS = 120L
    private const val REASON_CHARS = 1_000

    /** From the home folder, not the session's: that one may live in a container, which has no sign-in. */
    suspend fun run(
        program: File,
        vararg args: String,
    ): GitWorkspace.Result =
        withContext(Dispatchers.IO) {
            GitHubPullRequests.runGh(File(System.getProperty("user.home")), listOf(program.path) + args, TIMEOUT_SECONDS)
        }

    /** The JSON object [result] printed; null when the command failed or printed none. */
    fun objectIn(result: GitWorkspace.Result): JsonObject? {
        val start = result.output.indexOf('{')
        if (result.code != 0 || start < 0) return null
        return try {
            Json.parseToJsonElement(result.output.substring(start)) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun reason(result: GitWorkspace.Result) = result.output.trim().takeLast(REASON_CHARS)
}
