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

import com.vitorpamplona.amethyst.commons.nip34Git.checkout.GitCheckoutCommands
import java.io.File
import java.net.URI
import java.net.URISyntaxException

/** What a git command left: its exit code, and its two streams apart, so a warning never ends up in a parsed id. */
class GitOutput(
    val code: Int,
    val stdout: String,
    val stderr: String = "",
) {
    val ok: Boolean get() = code == 0

    /** The last thing git said, for an error message. */
    fun reason(): String =
        (stderr.ifBlank { stdout })
            .lines()
            .map { it.substringAfterLast('\r').trim() }
            .filter { it.isNotEmpty() }
            .takeLast(REASON_LINES)
            .joinToString("; ")
            .ifEmpty { "git exited with $code" }

    private companion object {
        const val REASON_LINES = 4
    }
}

/**
 * Runs the user's `git` in a folder. [LocalGit] runs it on this computer; the desktop's coding
 * agents run it where a workstream's files are, which may be a container. Arguments are an array,
 * never a shell line.
 */
fun interface GitRunner {
    /**
     * Blocks until git ends. [args] are what follows `git`; [network] is set for a command that
     * fetches, and [input] is what git reads on its standard input.
     */
    fun run(
        dir: File,
        args: List<String>,
        network: GitNetwork?,
        input: String?,
    ): GitOutput

    fun run(
        dir: File,
        vararg args: String,
    ): GitOutput = run(dir, args.toList(), null, null)

    /** Git's output trimmed, or null when it failed or said nothing. */
    fun line(
        dir: File,
        vararg args: String,
    ): String? =
        run(dir, args.toList(), null, null)
            .takeIf { it.ok }
            ?.stdout
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}

/** How a command that reaches [url], a server an event names, may do it. */
class GitNetwork(
    val url: String,
    /** The `Authorization` header a private repository asks for; signed fresh for each command, since it expires. */
    val authorization: String? = null,
    /** Stops the command after this long. Without it only a stalled transfer stops. */
    val timeoutSeconds: Long? = null,
    /** Passes what git prints about the transfer on as it comes. */
    val showProgress: Boolean = false,
    /** Told when git starts and each time it prints something. */
    val activity: GitActivity? = null,
)

/** Whether a git that talks to a server has heard from it: `git fetch --progress` prints as soon as the server says anything. */
class GitActivity {
    @Volatile private var last: Long? = null

    /** Whether git printed anything since it started. */
    @Volatile var answered = false
        private set

    fun started() {
        last = System.nanoTime()
    }

    fun heard() {
        answered = true
        last = System.nanoTime()
    }

    /** How long nothing has come; 0 while git hasn't started (a signer may be asking its user). */
    fun quietMillis(): Long = last?.let { (System.nanoTime() - it) / 1_000_000 } ?: 0
}

/** What may be handed to git when it came from an event, which anyone can publish. */
object GitSafety {
    /**
     * A clone URL with a known transport (or the `host:path` form of ssh), nothing git would read
     * as an option (`-…`) or as a transport helper that runs a program (`ext::`), and no spaces or
     * control characters. It lets `file://` through: use [isHttpUrl] for a URL from an announcement.
     */
    fun isSafeRemoteUrl(url: String): Boolean {
        if (url.isEmpty() || url.startsWith("-") || TRANSPORT_HELPER.containsMatchIn(url)) return false
        if (url.any { it.isWhitespace() || it.isISOControl() }) return false
        val lower = url.lowercase()
        if (SAFE_SCHEMES.any { lower.startsWith(it) }) return true
        // scp-like ssh: [user@]host:path, where the host has no slash.
        val colon = url.indexOf(':')
        return colon > 0 && !url.substring(0, colon).contains('/') && "::" !in url
    }

    /** A plain `http(s)://host/…` URL: one that every parser reads the same host from, with no user in it. */
    fun isHttpUrl(url: String): Boolean {
        if (!isSafeRemoteUrl(url) || url.any { it in "\\\"'`$<>|" }) return false
        val uri =
            try {
                URI(url)
            } catch (_: URISyntaxException) {
                return false
            }
        return uri.scheme?.lowercase() in setOf("http", "https") &&
            !uri.host.isNullOrEmpty() &&
            uri.rawUserInfo == null &&
            uri.rawFragment == null &&
            uri.rawQuery == null
    }

    /** A full commit id, as events name commits: 40 (SHA-1) or 64 (SHA-256) hex digits. */
    fun isCommitId(value: String): Boolean = GitCheckoutCommands.isCommitId(value)

    /** A branch name that is safe in a refspec: no option, no `..`, no odd characters. */
    fun isSafeBranchName(value: String): Boolean = value.isNotEmpty() && !value.startsWith("-") && !value.contains("..") && BRANCH_NAME.matches(value)

    /** As git tells one: `<name>::` first. A `::` further on may be an IPv6 host. */
    private val TRANSPORT_HELPER = Regex("^[A-Za-z0-9+.-]*::")
    private val SAFE_SCHEMES = listOf("https://", "http://", "git://", "ssh://", "file://")
    private val BRANCH_NAME = Regex("^[A-Za-z0-9._/-]+$")
}

/**
 * Drops the variables that tell git which repository to use: `git rev-parse --local-env-vars`
 * less the config ones, which carry the user's own settings. A process started from a git hook,
 * or from a shell inside one, inherits GIT_DIR and GIT_INDEX_FILE, and those win over the
 * directory git runs in: a `git init` or `git commit` meant for that directory lands in the
 * other repository instead.
 */
fun MutableMap<String, String>.forgetInheritedGitRepository() {
    REPOSITORY_GIT_ENV.forEach { remove(it) }
}

private val REPOSITORY_GIT_ENV =
    listOf(
        "GIT_ALTERNATE_OBJECT_DIRECTORIES",
        "GIT_OBJECT_DIRECTORY",
        "GIT_DIR",
        "GIT_WORK_TREE",
        "GIT_IMPLICIT_WORK_TREE",
        "GIT_GRAFT_FILE",
        "GIT_INDEX_FILE",
        "GIT_NO_REPLACE_OBJECTS",
        "GIT_REPLACE_REF_BASE",
        "GIT_PREFIX",
        "GIT_SHALLOW_FILE",
        "GIT_COMMON_DIR",
    )
