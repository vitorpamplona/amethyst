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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import java.io.File

/** Git in a checkout on this computer, however its caller has to run it (plainly, or in the checkout's container). */
interface LocalGit {
    fun run(
        dir: File,
        command: List<String>,
        timeoutSeconds: Long = 60,
        noLoginWindow: Boolean = false,
        input: String? = null,
    ): LocalCommands.Result

    /** Runs git; its output, or null when it failed. */
    fun git(
        dir: File,
        vararg args: String,
    ): String? {
        val result = run(dir, listOf("git") + args)
        return if (result.code == 0) result.output else null
    }
}

/** The `git` on this computer's path. */
object SystemGit : LocalGit {
    override fun run(
        dir: File,
        command: List<String>,
        timeoutSeconds: Long,
        noLoginWindow: Boolean,
        input: String?,
    ): LocalCommands.Result = LocalCommands.run(dir, command, timeoutSeconds, noLoginWindow, input)
}

/** What a nostr event says (a URL, a commit, a branch), checked before git is given it. */
object GitInputs {
    /**
     * Whether a clone URL from a nostr event may be handed to git: a known transport (or the
     * `host:path` form of ssh), nothing git would read as an option (`-…`) or as a transport
     * helper that runs a program (`ext::`), no spaces or control characters.
     */
    fun isSafeRemoteUrl(url: String): Boolean {
        if (url.isEmpty() || url.startsWith("-") || url.contains("::")) return false
        if (url.any { it.isWhitespace() || it.isISOControl() }) return false
        val lower = url.lowercase()
        if (SAFE_SCHEMES.any { lower.startsWith(it) }) return true
        // scp-like ssh: [user@]host:path, where the host has no slash.
        val colon = url.indexOf(':')
        return colon > 0 && !url.substring(0, colon).contains('/')
    }

    /** A full commit id, as events name commits: 40 (SHA-1) or 64 (SHA-256) hex digits. */
    fun isCommitId(value: String): Boolean = COMMIT_ID.matches(value)

    /** A branch name from an event that is safe in a refspec: no option, no `..`, no odd characters. */
    fun isSafeBranchName(value: String): Boolean = value.isNotEmpty() && !value.startsWith("-") && !value.contains("..") && BRANCH_NAME.matches(value)

    private val SAFE_SCHEMES = listOf("https://", "http://", "git://", "ssh://", "file://")
    private val COMMIT_ID = Regex("^[0-9a-f]{40}([0-9a-f]{24})?$")
    private val BRANCH_NAME = Regex("^[A-Za-z0-9._/-]+$")
}
