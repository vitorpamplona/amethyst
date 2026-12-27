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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible

/** Runs a blocking git command off the caller's thread; cancelling the caller stops the command. */
internal suspend fun <T> blockingGit(work: () -> T): T = runInterruptible(Dispatchers.IO) { work() }

/** What became of fetching from one server; [error] is null when it answered. */
class GitServerFetch(
    val remote: GitManagedRemote,
    val error: String?,
)

/**
 * Fetches this checkout from each of [servers]. Usually all at once; a repository with no commit yet
 * takes them in turn until one has answered, so the same history isn't downloaded from every one.
 */
suspend fun LocalGitRepository.fetchAll(
    servers: List<GitManagedRemote>,
    timeoutSeconds: Long? = null,
    showProgress: Boolean = true,
    authorization: (suspend (String) -> String?)? = null,
): List<GitServerFetch> {
    suspend fun one(server: GitManagedRemote): GitServerFetch {
        val output = fetch(server, timeoutSeconds, showProgress, authorization)
        return GitServerFetch(server, if (output.ok) null else output.reason())
    }

    val done = ArrayList<GitServerFetch>()
    var left = servers
    if (isEmpty()) {
        while (left.isNotEmpty() && done.none { it.error == null }) {
            done.add(one(left.first()))
            left = left.drop(1)
        }
    }
    return done + coroutineScope { left.map { async { one(it) } }.awaitAll() }
}
