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
package com.vitorpamplona.amethyst.commons.claudecode.containers

import com.vitorpamplona.amethyst.commons.claudecode.GitHubPullRequests
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The user's `gh` login on this computer, as the GitHub proxy uses it: asked again every few minutes. */
object GhLogin {
    private const val TTL_MS = 5 * 60_000L

    private class Cached(
        val value: String?,
        val at: Long,
    )

    @Volatile private var token: Cached? = null

    @Volatile private var login: Cached? = null

    fun token(): String? = cached({ token }, { token = it }) { gh("auth", "token") }

    fun login(): String? = cached({ login }, { login = it }) { gh("api", "user", "--jq", ".login") }

    private fun cached(
        get: () -> Cached?,
        set: (Cached) -> Unit,
        ask: () -> String?,
    ): String? {
        val now = System.currentTimeMillis()
        get()?.takeIf { now - it.at < TTL_MS }?.let { return it.value }
        return ask().also { set(Cached(it, now)) }
    }

    private fun gh(vararg args: String): String? {
        val gh = GitHubPullRequests.find() ?: return null
        return try {
            val p = ProcessBuilder(listOf(gh.path) + args).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val out =
                p.inputStream
                    .bufferedReader()
                    .readText()
                    .trim()
            if (!p.waitFor(30, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                null
            } else {
                out.takeIf { p.exitValue() == 0 && it.isNotEmpty() }
            }
        } catch (_: IOException) {
            null
        }
    }
}
